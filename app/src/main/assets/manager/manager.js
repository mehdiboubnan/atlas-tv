'use strict';

(() => {
  const byId = (id) => document.getElementById(id);
  const ui = {
    paired: false, busy: false, loading: false, sourceBusy: false,
    activeId: '', playlists: [], playlist: null, draft: [], baseline: [],
    selected: new Set(), query: '', filter: 'all', rows: new Map(),
    sourceId: null, sourceType: 'm3u', pendingAction: null, loadSequence: 0,
    importJobs: [], seenImports: new Set(), importTimer: null, pollingImports: false, importRefreshPending: false, importNoticeJob: null
  };
  const number = new Intl.NumberFormat();
  const count = (value) => number.format(Math.max(0, Number(value) || 0));
  const channelCount = value => count(value) + (Number(value) === 1 ? ' channel' : ' channels');
  const copyGroups = (groups) => groups.map((group) => ({
    id: String(group.id), name: String(group.name), channels: Number(group.channels) || 0,
    visible: group.visible !== false
  }));
  const element = (tag, className, text) => {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
  };
  class ApiError extends Error {
    constructor(message, status) { super(message); this.status = status; }
  }

  async function api(path, body) {
    const options = { credentials: 'same-origin', cache: 'no-store' };
    if (body !== undefined) {
      options.method = 'POST';
      options.headers = { 'Content-Type': 'application/json', 'X-Atlas-Client': 'manager' };
      options.body = JSON.stringify(body);
    }
    let response;
    try { response = await fetch(path, options); }
    catch (_) { throw new ApiError('Couldn’t reach your TV. Keep Atlas TV open and check that both devices are on the same network.', 0); }
    let data;
    try { data = await response.json(); }
    catch (_) { throw new ApiError('The TV returned an unreadable response. Try again.', response.status); }
    if (!response.ok) {
      const message = typeof data.error === 'string' ? data.error : 'The TV couldn’t complete that request. Try again.';
      if (response.status === 401 && path !== '/api/pair') showPair(ui.paired ? 'Your connection has expired. Enter the code shown on your TV to reconnect.' : '');
      throw new ApiError(message, response.status);
    }
    return data;
  }

  function showNotice(message, error = false) {
    ui.importNoticeJob = null;
    byId('notice-text').textContent = message;
    byId('notice').classList.toggle('error', error);
    byId('notice').setAttribute('role', error ? 'alert' : 'status');
    byId('notice').hidden = false;
  }
  function showPair(message = '') {
    ui.loadSequence += 1;
    ui.paired = false;
    clearTimeout(ui.importTimer); ui.importTimer = null; ui.importRefreshPending = false;
    ui.playlist = null;
    ui.playlists = [];
    ui.draft = [];
    ui.baseline = [];
    ui.selected.clear();
    ui.pendingAction = null;
    for (const id of ['source-dialog', 'remove-dialog', 'draft-dialog']) {
      if (byId(id).open) byId(id).close();
    }
    byId('source-form').reset();
    byId('pair-code').value = '';
    byId('pair-error').textContent = message;
    byId('pair-error').hidden = !message;
    byId('boot').hidden = true;
    byId('app').hidden = true;
    byId('pair-view').hidden = false;
    byId('logout').hidden = true;
    byId('pair-code').focus();
  }
  function isDirty() {
    if (ui.draft.length !== ui.baseline.length) return true;
    return ui.draft.some((group, i) => {
      const original = ui.baseline[i];
      return group.id !== original.id || group.name.trim() !== original.name || group.visible !== original.visible;
    });
  }
  function invalidGroup() {
    return ui.draft.find((group) => !group.name.trim() || group.name.trim().length > 120);
  }
  function filteredGroups() {
    const query = ui.query.trim().toLocaleLowerCase();
    return ui.draft.filter((group) => {
      const match = !query || group.name.toLocaleLowerCase().includes(query) || group.id.toLocaleLowerCase().includes(query);
      return match && (ui.filter === 'all' || (ui.filter === 'shown' ? group.visible : !group.visible));
    });
  }
  function setBusy(value) {
    ui.busy = value;
    byId('main').setAttribute('aria-busy', String(value));
    updateControls();
  }
  function updateControls() {
    const busy = ui.busy;
    const dirty = isDirty();
    const invalid = invalidGroup();
    const hasPlaylist = Boolean(ui.playlist);
    for (const id of ['add-sidebar', 'add-mobile', 'add-empty', 'logout', 'playlist-picker', 'group-search', 'visibility-filter']) byId(id).disabled = busy;
    for (const button of byId('playlist-list').querySelectorAll('button')) button.disabled = busy;
    for (const id of ['edit-playlist', 'refresh-playlist', 'remove-playlist', 'reload-groups']) byId(id).disabled = busy || !hasPlaylist;
    const importing = hasPlaylist && ui.importJobs.some(job => job.playlistId === ui.playlist.id && (job.status === 'queued' || job.status === 'running'));
    for (const id of ['edit-playlist', 'refresh-playlist', 'remove-playlist']) byId(id).disabled ||= importing;
    byId('activate-playlist').disabled = busy || !hasPlaylist || ui.playlist.id === ui.activeId;
    byId('reset-groups').disabled = busy || !dirty;
    byId('save-groups').disabled = busy || !dirty || Boolean(invalid);
    byId('save-draft').disabled = busy || Boolean(invalid);
    byId('save-status').textContent = busy ? 'Updating your TV…' : dirty ? 'Unsaved changes' : 'All changes saved';
    byId('save-detail').textContent = invalid ? 'Every group needs a name of 1–120 characters.' : dirty ? 'Save to apply these group changes on your TV.' : 'Group names, order and visibility are saved on your TV.';
    const filtered = filteredGroups();
    const filteredSelected = filtered.filter((group) => ui.selected.has(group.id)).length;
    byId('select-filtered').checked = filtered.length > 0 && filteredSelected === filtered.length;
    byId('select-filtered').indeterminate = filteredSelected > 0 && filteredSelected < filtered.length;
    byId('select-filtered').disabled = busy || filtered.length === 0;
    byId('select-filtered-label').textContent = ui.query || ui.filter !== 'all' ? 'Select filtered (' + count(filtered.length) + ')' : 'Select all (' + count(filtered.length) + ')';
    const selected = ui.selected.size;
    const outside = selected - filteredSelected;
    byId('selected-count').textContent = selected ? count(selected) + ' selected' + (outside ? ' · ' + count(outside) + ' outside filter' : '') : 'None selected';
    byId('clear-selection').hidden = !selected;
    byId('clear-selection').disabled = busy;
    byId('selection-actions').hidden = !selected;
    const atTop = selected > 0 && ui.draft.slice(0, selected).every((group) => ui.selected.has(group.id));
    const atBottom = selected > 0 && ui.draft.slice(-selected).every((group) => ui.selected.has(group.id));
    for (const id of ['move-top', 'move-up']) byId(id).disabled = busy || !selected || atTop;
    for (const id of ['move-bottom', 'move-down']) byId(id).disabled = busy || !selected || atBottom;
    byId('move-target').disabled = busy || selected === ui.draft.length;
    byId('move-before').disabled = busy || !byId('move-target').value;
    byId('show-selected').disabled = busy || !ui.draft.some((group) => ui.selected.has(group.id) && !group.visible);
    byId('hide-selected').disabled = busy || !ui.draft.some((group) => ui.selected.has(group.id) && group.visible);
    for (const row of ui.rows.values()) {
      row.checkbox.disabled = busy;
      row.input.disabled = busy;
      row.visibility.disabled = busy;
    }
    const shown = ui.draft.filter((group) => group.visible).length;
    byId('group-summary').textContent = count(ui.draft.length) + (ui.draft.length === 1 ? ' group · ' : ' groups · ') + count(shown) + ' shown on TV · ' + count(ui.draft.length - shown) + ' hidden';
  }

  function renderNavigation() {
    const list = document.createDocumentFragment();
    const options = document.createDocumentFragment();
    ui.playlists.forEach((playlist) => {
      const button = element('button', 'playlist-item');
      button.type = 'button';
      if (ui.playlist && playlist.id === ui.playlist.id) button.setAttribute('aria-current', 'page');
      button.append(element('span', 'playlist-item-name', playlist.name));
      const meta = element('span', 'playlist-item-meta');
      meta.append(element('span', '', channelCount(playlist.channels)));
      if (playlist.id === ui.activeId) meta.append(element('span', 'playlist-on-tv', 'On TV'));
      button.append(meta);
      button.addEventListener('click', () => selectPlaylist(playlist.id));
      list.append(button);
      const option = element('option', '', playlist.name + (playlist.id === ui.activeId ? ' · On TV' : ''));
      option.value = playlist.id;
      options.append(option);
    });
    if (!ui.playlists.length) {
      const option = element('option', '', 'No saved playlists');
      option.value = '';
      options.append(option);
    }
    byId('playlist-list').replaceChildren(list);
    byId('playlist-picker').replaceChildren(options);
    byId('playlist-picker').value = ui.playlist ? ui.playlist.id : '';
    byId('playlist-count').textContent = count(ui.playlists.length);
  }
  function renderPanels() {
    if (!ui.paired) return;
    byId('boot').hidden = true;
    byId('pair-view').hidden = true;
    byId('app').hidden = false;
    byId('logout').hidden = false;
    byId('playlist-loading').hidden = !ui.loading;
    byId('playlist-view').hidden = ui.loading || !ui.playlist;
    byId('empty-library').hidden = ui.loading || Boolean(ui.playlist);
    updateControls();
  }
  function displayUpdated(value) {
    const timestamp = Number(value);
    if (!Number.isFinite(timestamp) || timestamp <= 0) return 'Not refreshed yet';
    const date = new Date(timestamp);
    if (Number.isNaN(date.getTime())) return 'Not refreshed yet';
    return 'Updated ' + date.toLocaleString(undefined, { year: 'numeric', month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' });
  }
  function renderPlaylist() {
    if (!ui.playlist) return;
    const playlist = ui.playlist;
    byId('playlist-name').textContent = playlist.name;
    byId('active-badge').hidden = playlist.id !== ui.activeId;
    byId('activate-playlist').hidden = playlist.id === ui.activeId;
    byId('edit-playlist').hidden = playlist.type === 'demo' || playlist.id === 'demo';
    const type = playlist.type === 'xtream' ? 'Xtream account' : playlist.type === 'demo' ? 'Demo playlist' : 'M3U playlist';
    byId('playlist-meta').textContent = [type, playlist.host, channelCount(playlist.channels)].filter(Boolean).join(' · ');
    byId('playlist-updated').textContent = displayUpdated(playlist.updated);
    renderRows();
  }
  function renderTargets() {
    const previous = byId('move-target').value;
    const options = document.createDocumentFragment();
    const placeholder = element('option', '', 'Choose a group');
    placeholder.value = '';
    options.append(placeholder);
    ui.draft.forEach((group, index) => {
      const selected = ui.selected.has(group.id);
      const option = element('option', '', count(index + 1) + '. ' + group.name + (selected ? ' (selected)' : ''));
      option.disabled = selected;
      option.value = group.id;
      options.append(option);
    });
    byId('move-target').replaceChildren(options);
    if ([...byId('move-target').options].some((option) => option.value === previous && !option.disabled)) byId('move-target').value = previous;
  }
  function renderRows(restoreFocus) {
    const rows = document.createDocumentFragment();
    ui.rows.clear();
    const positions = new Map(ui.draft.map((group, index) => [group.id, index + 1]));
    const filtered = filteredGroups();
    filtered.forEach((group) => {
      const row = element('tr');
      row.classList.toggle('is-selected', ui.selected.has(group.id));
      row.classList.toggle('is-hidden', !group.visible);
      const selectCell = element('td');
      const selectLabel = element('label', 'row-select');
      const checkbox = element('input');
      checkbox.type = 'checkbox';
      checkbox.checked = ui.selected.has(group.id);
      checkbox.setAttribute('aria-label', 'Select ' + group.name);
      checkbox.addEventListener('change', () => {
        if (checkbox.checked) ui.selected.add(group.id); else ui.selected.delete(group.id);
        row.classList.toggle('is-selected', checkbox.checked);
        renderTargets(); updateControls();
      });
      selectLabel.append(checkbox);
      selectCell.append(selectLabel);
      const positionCell = element('td', 'position-cell', count(positions.get(group.id)));
      const nameCell = element('td', 'name-cell');
      const input = element('input', 'group-name-input');
      input.type = 'text';
      input.value = group.name;
      input.maxLength = 120;
      input.setAttribute('aria-invalid', String(!group.name.trim() || group.name.trim().length > 120));
      input.setAttribute('aria-label', 'Rename ' + group.name);
      input.autocomplete = 'off';
      input.spellcheck = false;
      const original = element('p', 'row-original', 'Source: ' + group.id);
      original.hidden = group.name.trim() === group.id;
      input.addEventListener('input', () => {
        group.name = input.value;
        input.setAttribute('aria-invalid', String(!group.name.trim()));
        original.hidden = group.name.trim() === group.id;
        updateControls();
      });
      input.addEventListener('change', renderTargets);
      input.addEventListener('keydown', (event) => {
        if (event.key === 'Enter') { event.preventDefault(); input.blur(); }
        if (event.key === 'Escape') {
          const saved = ui.baseline.find((item) => item.id === group.id);
          if (saved) { group.name = saved.name; input.value = group.name; input.setAttribute('aria-invalid', 'false'); original.hidden = group.name === group.id; renderTargets(); updateControls(); }
          input.blur();
        }
      });
      nameCell.append(input, original, element('span', 'row-mobile-count', channelCount(group.channels)));
      const channelCell = element('td', 'channels-column', count(group.channels));
      const visibilityCell = element('td', 'visibility-column');
      const visibility = element('button', 'button row-visibility', group.visible ? 'Shown' : 'Hidden');
      visibility.type = 'button';
      visibility.setAttribute('aria-pressed', String(group.visible));
      visibility.setAttribute('aria-label', (group.visible ? 'Hide ' : 'Show ') + group.name + ' on TV');
      visibility.addEventListener('click', () => {
        group.visible = !group.visible;
        renderRows({ id: group.id, control: 'visibility' });
      });
      visibilityCell.append(visibility);
      row.append(selectCell, positionCell, nameCell, channelCell, visibilityCell);
      rows.append(row);
      ui.rows.set(group.id, { checkbox, input, visibility });
    });
    byId('group-rows').replaceChildren(rows);
    byId('no-groups').hidden = ui.draft.length !== 0;
    byId('no-matches').hidden = ui.draft.length === 0 || filtered.length !== 0;
    byId('group-rows').closest('table').hidden = filtered.length === 0;
    renderTargets();
    updateControls();
    if (restoreFocus) {
      const row = ui.rows.get(restoreFocus.id);
      if (row) row[restoreFocus.control].focus({ preventScroll: true });
      else byId('group-search').focus({ preventScroll: true });
    }
  }

  function applySnapshot(snapshot) {
    const previousId = ui.playlist && ui.playlist.id;
    ui.paired = true;
    ui.importRefreshPending = false;
    ui.activeId = String(snapshot.activeId || '');
    ui.playlists = Array.isArray(snapshot.playlists) ? snapshot.playlists : [];
    ui.playlist = snapshot.playlist || null;
    ui.baseline = ui.playlist ? copyGroups(ui.playlist.groups || []) : [];
    ui.draft = copyGroups(ui.baseline);
    ui.selected.clear();
    if (previousId !== (ui.playlist && ui.playlist.id)) {
      ui.query = ''; ui.filter = 'all';
      byId('group-search').value = '';
      byId('visibility-filter').value = 'all';
    }
    renderNavigation(); renderPlaylist(); renderPanels();
    document.title = ui.playlist ? ui.playlist.name + ' · Atlas TV' : 'Atlas TV · Library';
  }
  async function fetchSnapshot(id) {
    let snapshot;
    try { snapshot = await api('/api/state' + (id ? '?playlist=' + encodeURIComponent(id) : '')); }
    catch (error) {
      if (error.status !== 404 || !id) throw error;
      snapshot = await api('/api/state');
    }
    if (!snapshot.playlist && snapshot.playlists && snapshot.playlists.length) {
      snapshot = await api('/api/state?playlist=' + encodeURIComponent(snapshot.playlists[0].id));
    }
    return snapshot;
  }
  async function refreshSnapshot(id, showLoading = false) {
    const sequence = ++ui.loadSequence;
    ui.loading = showLoading;
    renderPanels();
    try {
      const snapshot = await fetchSnapshot(id);
      if (sequence !== ui.loadSequence) return false;
      applySnapshot(snapshot);
      return true;
    } finally {
      if (sequence === ui.loadSequence) { ui.loading = false; renderPanels(); }
    }
  }
  function handleError(error) {
    if (error.status !== 401) showNotice(error.message || 'Something went wrong. Try again.', true);
  }
  async function guarded(action) {
    if (ui.busy || ui.sourceBusy) return;
    if (!isDirty()) { await action(); return; }
    ui.pendingAction = action;
    updateControls();
    byId('draft-dialog').showModal();
    byId('cancel-draft').focus();
  }
  function discardChanges() {
    ui.draft = copyGroups(ui.baseline);
    renderRows();
  }
  async function loadPlaylist(id) {
    setBusy(true);
    try {
      await refreshSnapshot(id, true);
      byId('notice').hidden = true;
    } catch (error) {
      handleError(error);
      byId('playlist-picker').value = ui.playlist ? ui.playlist.id : '';
    } finally { setBusy(false); }
  }
  function selectPlaylist(id) {
    if (!id || (ui.playlist && id === ui.playlist.id)) return;
    guarded(() => loadPlaylist(id));
    byId('playlist-picker').value = ui.playlist ? ui.playlist.id : '';
  }
  function moveSelection(direction) {
    if (ui.busy || !ui.selected.size) return;
    const targetName = direction === 'before' ? ui.draft.find(group => group.id === byId('move-target').value)?.name : '';
    const selected = ui.draft.filter((group) => ui.selected.has(group.id));
    const rest = ui.draft.filter((group) => !ui.selected.has(group.id));
    const first = ui.draft.findIndex((group) => ui.selected.has(group.id));
    let last = first;
    ui.draft.forEach((group, index) => { if (ui.selected.has(group.id)) last = index; });
    let index = 0;
    if (direction === 'bottom') index = rest.length;
    if (direction === 'up') index = Math.max(0, ui.draft.slice(0, first).filter((group) => !ui.selected.has(group.id)).length - 1);
    if (direction === 'down') index = Math.min(rest.length, ui.draft.slice(0, last + 1).filter((group) => !ui.selected.has(group.id)).length + 1);
    if (direction === 'before') {
      const target = byId('move-target').value;
      index = rest.findIndex((group) => group.id === target);
      if (index < 0) return;
    }
    rest.splice(index, 0, ...selected);
    ui.draft = rest;
    byId('move-target').value = '';
    renderRows();
    showNotice(count(selected.length) + (selected.length === 1 ? ' group moved' : ' groups moved together') + (targetName ? ' before “' + targetName + '”' : '') + '. The order below is updated. Save changes to apply it on your TV.');
  }
  async function saveGroups() {
    if (ui.busy || !isDirty()) return !isDirty();
    const invalid = invalidGroup();
    if (invalid) {
      showNotice('Give every group a name of 1–120 characters before saving.', true);
      const row = ui.rows.get(invalid.id);
      if (row) row.input.focus();
      return false;
    }
    const id = ui.playlist.id;
    const aliases = Object.create(null);
    ui.draft.forEach((group) => { aliases[group.id] = group.name.trim(); });
    const payload = {
      revision: ui.playlist.revision,
      order: ui.draft.map((group) => group.id),
      hidden: ui.draft.filter((group) => !group.visible).map((group) => group.id),
      aliases
    };
    setBusy(true);
    let saved = false;
    try {
      await api('/api/playlists/' + encodeURIComponent(id) + '/groups', payload);
      saved = true;
      await refreshSnapshot(id);
      showNotice('Group changes saved on your TV.');
      return true;
    } catch (error) {
      if (error.status === 409) {
        try {
          await refreshSnapshot(id);
          showNotice('Groups changed on the TV. The latest version has been loaded. Review it before making and saving your changes again.', true);
        } catch (reloadError) {
          if (reloadError.status !== 401) showNotice('Groups changed on the TV, and the latest version couldn’t be loaded. Use Reload from TV before saving again.', true);
        }
      } else if (saved && error.status !== 401) {
        ui.baseline = copyGroups(ui.draft).map((group) => ({ ...group, name: group.name.trim() }));
        ui.draft = copyGroups(ui.baseline);
        renderRows();
        showNotice('Group changes were saved on your TV, but the latest library couldn’t be loaded. Use Reload from TV to check it.', true);
      } else handleError(error);
      return false;
    } finally { setBusy(false); }
  }
  async function playlistAction(action) {
    if (!ui.playlist) return;
    const id = ui.playlist.id, name = ui.playlist.name;
    setBusy(true);
    try {
      const result = await api('/api/playlists/' + encodeURIComponent(id) + '/' + action, {});
      if (action === 'refresh') {
        rememberImport(result.job);
        showNotice(name + ' is queued for refresh on your TV. You can keep managing your library.');
        ui.importNoticeJob = result.job.id;
      } else {
        await refreshSnapshot(id);
        showNotice(name + ' is now on your TV.');
      }
    } catch (error) { handleError(error); }
    finally { setBusy(false); ensureImportPolling(); }
  }

  function rememberImport(job) {
    if (!job) return;
    ui.importJobs = [job, ...ui.importJobs.filter(item => item.id !== job.id)];
    renderImports();
  }
  function renderImports() {
    const noticeJob = ui.importJobs.find(job => job.id === ui.importNoticeJob);
    if (noticeJob && noticeJob.status !== 'queued' && noticeJob.status !== 'running') {
      byId('notice').hidden = true; ui.importNoticeJob = null;
    }
    const pending = ui.importJobs.filter(job => job.status === 'queued' || job.status === 'running');
    const latest = new Map();
    ui.importJobs.forEach(job => { if (!latest.has(job.playlistId)) latest.set(job.playlistId, job.id); });
    const failed = ui.importJobs.filter(job => job.status === 'failed' && latest.get(job.playlistId) === job.id);
    const attention = new Set(failed.map(job => job.id));
    const recent = ui.importJobs.filter(job => job.status !== 'queued' && job.status !== 'running' && !attention.has(job.id));
    byId('imports-panel').hidden = !ui.importJobs.length;
    byId('imports-count').textContent = [pending.length ? count(pending.length) + ' in progress' : '', failed.length ? count(failed.length) + (failed.length === 1 ? ' needs attention' : ' need attention') : ''].filter(Boolean).join(' · ') || 'Up to date';
    byId('imports-history').hidden = !recent.length;
    for (const [id, jobs] of [['imports-pending', [...pending, ...failed]], ['imports-recent', recent]]) {
      const list = document.createDocumentFragment();
      for (const job of jobs) {
        const row = element('li', 'import-row');
        const description = element('div', 'import-description');
        description.append(element('p', 'import-name', job.name));
        const status = job.status === 'running' ? 'Importing on TV…' : job.status === 'queued' ? 'Waiting to import on TV' : job.status === 'succeeded' ? 'Ready · ' + channelCount(job.channels) : 'Couldn’t import · ' + job.error;
        description.append(element('p', 'caption ' + (job.status === 'failed' ? 'import-failed' : 'muted'), status));
        row.append(description);
        if (job.status === 'failed') {
          const actions = element('div', 'import-actions');
          const retry = element('button', 'button', 'Try again');
          retry.setAttribute('aria-label', 'Retry import ' + job.name);
          retry.addEventListener('click', async () => {
            retry.disabled = true;
            byId('imports-error').hidden = true;
            try { const result = await api('/api/imports/' + encodeURIComponent(job.id) + '/retry', {}); rememberImport(result.job); }
            catch (error) { byId('imports-error').textContent = error.message; byId('imports-error').hidden = false; }
            finally { retry.disabled = false; ensureImportPolling(); }
          });
          const dismiss = element('button', 'button text-button', 'Dismiss');
          dismiss.setAttribute('aria-label', 'Dismiss import ' + job.name);
          dismiss.addEventListener('click', async () => {
            dismiss.disabled = true;
            try { await api('/api/imports/' + encodeURIComponent(job.id) + '/dismiss', {}); ui.importJobs = ui.importJobs.filter(item => item.id !== job.id); renderImports(); }
            catch (error) { byId('imports-error').textContent = error.message; byId('imports-error').hidden = false; dismiss.disabled = false; }
          });
          actions.append(retry, dismiss);
          row.append(actions);
        }
        list.append(row);
      }
      byId(id).replaceChildren(list);
    }
    updateControls();
  }
  function ensureImportPolling() {
    if (ui.paired && !ui.importTimer && !ui.pollingImports) pollImports();
  }
  async function pollImports() {
    if (!ui.paired || ui.pollingImports) return;
    clearTimeout(ui.importTimer); ui.importTimer = null;
    ui.pollingImports = true;
    try {
      const result = await api('/api/imports');
      if (!ui.paired) return;
      ui.importJobs = result.jobs || [];
      renderImports();
      const completed = ui.importJobs.filter(job => (job.status === 'succeeded' || job.status === 'failed') && !ui.seenImports.has(job.id));
      const editingGroups = () => isDirty() || ui.selected.size > 0 || byId('group-rows').contains(document.activeElement) || ['source-dialog', 'remove-dialog', 'draft-dialog'].some(id => byId(id).open);
      if ((completed.length || (ui.importRefreshPending && !editingGroups())) && !ui.busy && !ui.sourceBusy && !ui.loading) {
        const selectedId = ui.playlist && ui.playlist.id;
        const sequence = ui.loadSequence;
        const snapshot = await fetchSnapshot(selectedId);
        if (!ui.paired || ui.busy || ui.sourceBusy || ui.loading || sequence !== ui.loadSequence || selectedId !== (ui.playlist && ui.playlist.id)) return;
        const editing = editingGroups();
        if (editing) {
          // A completed import can refresh navigation without replacing an in-progress group draft.
          ui.importRefreshPending = true;
          ui.activeId = snapshot.activeId || ''; ui.playlists = snapshot.playlists || [];
          renderNavigation();
          if (ui.playlist) {
            byId('active-badge').hidden = ui.playlist.id !== ui.activeId;
            byId('activate-playlist').hidden = ui.playlist.id === ui.activeId;
          }
          updateControls();
        } else applySnapshot(snapshot);
        completed.forEach(job => ui.seenImports.add(job.id));
      }
      byId('imports-error').hidden = true;
    } catch (error) {
      if (error.status !== 401) {
        byId('imports-error').textContent = 'Import status is unavailable. Check that Atlas TV is still open; downloads may still be running.';
        byId('imports-error').hidden = false;
      }
    } finally {
      ui.pollingImports = false;
      if (ui.paired) ui.importTimer = setTimeout(pollImports, 2500);
    }
  }

  function sourceType() {
    return byId('source-form').querySelector('input[name="source-type"]:checked').value;
  }
  function updateSourceForm() {
    const type = sourceType();
    const editing = Boolean(ui.sourceId);
    const changedType = editing && type !== ui.sourceType;
    const needsCredentials = !editing || changedType;
    byId('xtream-fields').hidden = type !== 'xtream';
    byId('endpoint-label').textContent = type === 'xtream' ? 'Server URL' : 'Playlist URL';
    byId('source-endpoint').required = needsCredentials;
    byId('source-endpoint').placeholder = editing && !changedType ? 'Leave blank to keep saved URL' : type === 'xtream' ? 'https://provider.example:8080' : 'https://provider.example/playlist.m3u';
    byId('endpoint-help').textContent = editing && !changedType ? 'Saved URLs and logins stay private. Leave fields blank to keep the saved values.' : type === 'xtream' ? 'Enter the server address and login from your provider.' : 'Enter the playlist link from your provider.';
    byId('source-username').required = type === 'xtream' && needsCredentials;
    byId('source-password').required = type === 'xtream' && needsCredentials;
    byId('source-username').placeholder = editing && !changedType ? 'Keep saved username' : '';
    byId('source-password').placeholder = editing && !changedType ? 'Keep saved password' : '';
    byId('keep-guide-option').hidden = !editing || changedType;
    if (changedType && byId('guide-mode').value === 'keep') byId('guide-mode').value = 'auto';
    const manual = byId('guide-mode').value === 'manual';
    byId('guide-url-field').hidden = !manual;
    byId('source-epg').required = manual;
    byId('activate-source-label').hidden = editing;
  }
  function openSource(editing = false) {
    byId('source-form').reset();
    ui.sourceId = editing && ui.playlist ? ui.playlist.id : null;
    ui.sourceType = editing ? ui.playlist.type : 'm3u';
    byId('source-fields').disabled = false;
    byId('source-submit').disabled = false;
    byId('close-source').disabled = false;
    byId('source-password').type = 'password';
    byId('source-title').textContent = editing ? 'Edit playlist source' : 'Add playlist';
    byId('source-submit').textContent = editing ? 'Save source' : 'Add playlist';
    byId('source-intro').textContent = editing ? 'Update this source. It will be imported again with your saved group preferences.' : 'Connect your own source. Atlas TV saves it on this TV.';
    byId('source-name').value = editing ? ui.playlist.name : '';
    for (const radio of byId('source-form').querySelectorAll('input[name="source-type"]')) radio.checked = radio.value === ui.sourceType;
    byId('guide-mode').value = editing ? 'keep' : 'auto';
    byId('activate-source').checked = !ui.playlists.length;
    byId('source-error').hidden = true;
    byId('source-progress').hidden = true;
    updateSourceForm();
    byId('source-dialog').showModal();
    byId('source-name').focus();
  }
  async function submitSource(event) {
    event.preventDefault();
    if (ui.sourceBusy || !byId('source-form').reportValidity()) return;
    const editing = Boolean(ui.sourceId);
    const type = sourceType();
    const payload = {
      name: byId('source-name').value.trim(), type,
      endpoint: byId('source-endpoint').value.trim(),
      username: type === 'xtream' ? byId('source-username').value.trim() : '',
      password: type === 'xtream' ? byId('source-password').value : '',
      epg: byId('guide-mode').value === 'manual' ? byId('source-epg').value.trim() : '',
      automaticGuide: byId('guide-mode').value === 'auto',
      activate: !editing && byId('activate-source').checked
    };
    if (!payload.name) {
      byId('source-error').textContent = 'Enter a playlist name.';
      byId('source-error').hidden = false;
      byId('source-name').focus();
      return;
    }
    ui.sourceBusy = true;
    byId('source-fields').disabled = true;
    byId('source-submit').disabled = true;
    byId('close-source').disabled = true;
    byId('source-error').hidden = true;
    byId('source-progress').textContent = 'Sending this playlist to your TV…';
    byId('source-progress').hidden = false;
    byId('source-submit').textContent = 'Sending…';
    setBusy(true);
    try {
      const result = await api('/api/playlists' + (editing ? '/' + encodeURIComponent(ui.sourceId) : ''), payload);
      rememberImport(result.job);
      byId('source-dialog').close();
      byId('source-form').reset();
      showNotice(payload.name + ' is queued on your TV. You can add another playlist or keep browsing while it imports.');
      ui.importNoticeJob = result.job.id;
      byId('main').focus({ preventScroll: true });
    } catch (error) {
      if (error.status !== 401) {
        byId('source-error').textContent = error.message;
        byId('source-error').hidden = false;
      }
    } finally {
      ui.sourceBusy = false;
      byId('source-fields').disabled = false;
      byId('source-submit').disabled = false;
      byId('close-source').disabled = false;
      byId('source-progress').hidden = true;
      byId('source-submit').textContent = editing ? 'Save source' : 'Add playlist';
      setBusy(false);
      ensureImportPolling();
    }
  }
  function openRemove() {
    byId('remove-description').textContent = 'Remove “' + ui.playlist.name + '” from your TV?' + (ui.playlist.id === ui.activeId ? ' Your TV will switch to the next saved playlist, if available.' : '');
    byId('remove-error').hidden = true;
    byId('confirm-remove').disabled = false;
    byId('cancel-remove').disabled = false;
    byId('confirm-remove').textContent = 'Remove playlist';
    byId('remove-dialog').showModal();
    byId('cancel-remove').focus();
  }
  async function removePlaylist() {
    if (ui.busy || !ui.playlist) return;
    const id = ui.playlist.id;
    setBusy(true);
    byId('confirm-remove').disabled = true;
    byId('cancel-remove').disabled = true;
    byId('confirm-remove').textContent = 'Removing…';
    let removed = false;
    try {
      await api('/api/playlists/' + encodeURIComponent(id) + '/remove', {});
      removed = true;
      await refreshSnapshot(null);
      byId('remove-dialog').close();
      showNotice('Playlist and its local group preferences removed from this TV.');
      byId('main').focus({ preventScroll: true });
    } catch (error) {
      if (removed && error.status !== 401) {
        byId('remove-dialog').close();
        showNotice('The playlist was removed from your TV, but the latest library couldn’t be loaded. Reload this page to see it.', true);
      } else if (error.status !== 401) { byId('remove-error').textContent = error.message; byId('remove-error').hidden = false; }
    } finally {
      byId('confirm-remove').disabled = false;
      byId('cancel-remove').disabled = false;
      byId('confirm-remove').textContent = 'Remove playlist';
      setBusy(false);
    }
  }
  async function boot() {
    byId('boot').hidden = false;
    byId('retry-boot').hidden = true;
    byId('boot').querySelector('p').textContent = 'Opening your library…';
    try { await refreshSnapshot(null); ensureImportPolling(); }
    catch (error) {
      if (error.status !== 401) {
        byId('boot').querySelector('p').textContent = error.message;
        byId('retry-boot').hidden = false;
      }
    }
  }

  byId('pair-code').addEventListener('input', (event) => { event.target.value = event.target.value.replace(/\D/g, '').slice(0, 6); });
  byId('pair-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    if (!byId('pair-form').reportValidity()) return;
    byId('pair-submit').disabled = true;
    byId('pair-code').disabled = true;
    byId('pair-submit').textContent = 'Connecting…';
    byId('pair-error').hidden = true;
    try {
      await api('/api/pair', { code: byId('pair-code').value });
      await refreshSnapshot(null);
      byId('pair-code').value = '';
      byId('main').focus({ preventScroll: true });
    } catch (error) {
      byId('pair-error').textContent = error.message;
      byId('pair-error').hidden = false;
    } finally {
      byId('pair-submit').disabled = false;
      byId('pair-code').disabled = false;
      byId('pair-submit').textContent = 'Connect';
      if (!ui.paired) { byId('pair-code').focus(); byId('pair-code').select(); } else ensureImportPolling();
    }
  });
  byId('retry-boot').addEventListener('click', boot);
  byId('logout').addEventListener('click', () => guarded(async () => {
    setBusy(true);
    try { await api('/api/logout', {}); showPair('Disconnected. Enter the code on your TV to connect again.'); }
    catch (error) { handleError(error); }
    finally { setBusy(false); }
  }));
  document.querySelector('.brand').addEventListener('click', (event) => {
    if (!ui.paired) return;
    event.preventDefault();
    guarded(() => loadPlaylist(ui.playlist ? ui.playlist.id : null));
  });
  byId('dismiss-notice').addEventListener('click', () => { byId('notice').hidden = true; });
  for (const id of ['add-sidebar', 'add-mobile', 'add-empty']) byId(id).addEventListener('click', () => guarded(() => openSource(false)));
  byId('playlist-picker').addEventListener('change', (event) => selectPlaylist(event.target.value));
  byId('edit-playlist').addEventListener('click', () => guarded(() => openSource(true)));
  byId('activate-playlist').addEventListener('click', () => guarded(() => playlistAction('activate')));
  byId('refresh-playlist').addEventListener('click', () => guarded(() => playlistAction('refresh')));
  byId('remove-playlist').addEventListener('click', () => guarded(openRemove));
  byId('reload-groups').addEventListener('click', () => guarded(async () => {
    setBusy(true);
    try { await refreshSnapshot(ui.playlist.id); showNotice('Latest group settings loaded from your TV.'); }
    catch (error) { handleError(error); }
    finally { setBusy(false); }
  }));
  byId('group-search').addEventListener('input', (event) => { ui.query = event.target.value; renderRows(); });
  byId('visibility-filter').addEventListener('change', (event) => { ui.filter = event.target.value; renderRows(); });
  byId('clear-filters').addEventListener('click', () => {
    ui.query = ''; ui.filter = 'all';
    byId('group-search').value = ''; byId('visibility-filter').value = 'all';
    renderRows(); byId('group-search').focus();
  });
  byId('select-filtered').addEventListener('change', (event) => {
    const checked = event.target.checked;
    filteredGroups().forEach((group) => { if (checked) ui.selected.add(group.id); else ui.selected.delete(group.id); });
    renderRows();
  });
  byId('clear-selection').addEventListener('click', () => { ui.selected.clear(); renderRows(); });
  for (const direction of ['top', 'up', 'down', 'bottom', 'before']) byId('move-' + direction).addEventListener('click', () => moveSelection(direction));
  byId('move-target').addEventListener('change', updateControls);
  for (const visibility of ['show', 'hide']) byId(visibility + '-selected').addEventListener('click', () => {
    ui.draft.forEach((group) => { if (ui.selected.has(group.id)) group.visible = visibility === 'show'; });
    renderRows();
  });
  byId('reset-groups').addEventListener('click', () => { discardChanges(); showNotice('Unsaved group changes undone.'); });
  byId('save-groups').addEventListener('click', saveGroups);
  byId('source-form').addEventListener('submit', submitSource);
  for (const radio of byId('source-form').querySelectorAll('input[name="source-type"]')) radio.addEventListener('change', updateSourceForm);
  byId('guide-mode').addEventListener('change', updateSourceForm);
  byId('show-password').addEventListener('change', (event) => { byId('source-password').type = event.target.checked ? 'text' : 'password'; });
  byId('close-source').addEventListener('click', () => { if (!ui.sourceBusy) byId('source-dialog').close(); });
  byId('source-dialog').addEventListener('cancel', (event) => { if (ui.sourceBusy) event.preventDefault(); });
  byId('source-dialog').addEventListener('close', () => { if (!ui.sourceBusy) byId('source-form').reset(); });
  byId('cancel-remove').addEventListener('click', () => byId('remove-dialog').close());
  byId('confirm-remove').addEventListener('click', removePlaylist);
  byId('remove-dialog').addEventListener('cancel', (event) => { if (ui.busy) event.preventDefault(); });
  byId('cancel-draft').addEventListener('click', () => { ui.pendingAction = null; byId('draft-dialog').close(); });
  byId('draft-dialog').addEventListener('cancel', () => { ui.pendingAction = null; });
  byId('discard-draft').addEventListener('click', async () => {
    const action = ui.pendingAction; ui.pendingAction = null;
    byId('draft-dialog').close(); discardChanges();
    if (action) await action();
  });
  byId('save-draft').addEventListener('click', async () => {
    const action = ui.pendingAction; ui.pendingAction = null;
    byId('draft-dialog').close();
    if (await saveGroups()) { if (action) await action(); }
  });
  window.addEventListener('beforeunload', (event) => {
    if (isDirty() || ui.sourceBusy) { event.preventDefault(); event.returnValue = ''; }
  });
  boot();
})();
