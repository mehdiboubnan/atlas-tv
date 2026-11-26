package ma.atlas.tv;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.DefaultTrackNameProvider;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/** One TV-first browsing surface, one decoder, and an explicit D-pad focus graph. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class MainActivity extends Activity {
  private Ui ui;
  private LogoLoader logos;
  private Repository repo;
  private LibraryState library;
  private Repository.Catalogue catalogue;
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final ExecutorService guideIo = Executors.newSingleThreadExecutor();
  private final Handler main = new Handler(Looper.getMainLooper());
  private Map<String, List<Programme>> guide = new HashMap<>();
  private List<Channel> visible = Collections.emptyList();
  private final List<String> groups = new ArrayList<>();
  private String activeGroup = LibraryState.ALL, query = "", playingId = "", movingGroup = null;
  private List<String> orderBeforeMove;
  private final Set<String> movingGroups = new LinkedHashSet<>();
  private String activePlaylistId = "";
  private ManagerServer managerServer;
  private ManagerLibrary managerLibrary;
  private PlaylistImports imports;
  private boolean reconcilingImport, importsNeedReconcile;
  private final Runnable importsChanged =
      () ->
          main.post(
              () -> {
                importsNeedReconcile = true;
                reconcileImports();
              });
  private Channel selected, detailsChannel;
  private String pendingGroup;
  private long groupShownAt;
  private final Runnable showPendingGroup =
      () -> {
        if (pendingGroup != null) showGroup(pendingGroup);
      };
  private boolean fullscreen = false, stopped = false;
  private ExoPlayer player;
  private Runnable pendingReconnect;
  private float estimatedFrameRate;
  private PlayerView video;
  private PlaybackControls playbackControls;
  private int revealKey = -1;
  private final Runnable hidePlaybackControls =
      () -> {
        if (fullscreen) {
          playbackControls.setVisibility(View.GONE);
          positionStreamNotice(false);
          video.setFocusableInTouchMode(true);
          video.requestFocus();
        }
      };
  private FrameLayout root, preview, playerHome;
  private LinearLayout shell, right, programmeArea;
  private View openingLibrary;
  private AtlasHome home;
  private DemandBrowser demand;
  private Runnable catalogueWarmup;
  private DemandBrowser.Video onDemandVideo;
  private long onDemandPosition;
  private RecyclerView groupList, channelList;
  private GroupAdapter groupAdapter;
  private ChannelAdapter channelAdapter;
  private View searchButton;
  private TextView sourceLabel,
      sectionTitle,
      countLabel,
      playerStatus,
      channelLabel,
      programmeTitle,
      programmeMeta,
      programmeDescription,
      nextProgramme,
      footer,
      clock,
      empty;
  private ProgressBar progress, streamSpinner;
  private LinearLayout streamNotice;
  private TextView streamMessage;
  private TextView favoriteButton;
  private long generation = 0, readySince = 0;
  private boolean busy = false;
  private final Runnable clockTick =
      new Runnable() {
        public void run() {
          if (clock != null)
            clock.setText(
                new SimpleDateFormat("EEE  d MMM   HH:mm", Locale.getDefault()).format(new Date()));
          updateProgramme();
          if (fullscreen) refreshPlaybackControls();
          main.postDelayed(this, 30000);
        }
      };
  private Runnable pendingHistory;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    ui = new Ui(this);
    logos = new LogoLoader();
    repo = new Repository(this);
    library = new LibraryState();
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().getDecorView().setSystemUiVisibility(5894);
    build();
    main.post(clockTick);
    boolean demo = getIntent().getBooleanExtra("demo", false);
    io.execute(
        () -> {
          PlaylistImports queue = PlaylistImports.get(this);
          try {
            Repository.Catalogue cached = demo ? repo.importSource(demoSource()) : repo.cached();
            LibraryState saved = cached == null ? null : repo.state(cached.source.id);
            main.post(() -> finishOpening(queue, cached, saved, false));
          } catch (Exception e) {
            main.post(() -> finishOpening(queue, null, null, true));
          }
        });
  }

  private void finishOpening(
      PlaylistImports queue, Repository.Catalogue cached, LibraryState saved, boolean failed) {
    if (isFinishing() || isDestroyed()) return;
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) home.setRenderEffect(null);
    home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
    home.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
    root.removeView(openingLibrary);
    openingLibrary = null;
    imports = queue;
    if (cached != null) useCatalogue(cached, saved);
    else if (failed) toast("Saved source unavailable. Please reconnect it.");
    showHome();
    if (!stopped) {
      imports.listen(importsChanged);
      reconcileImports();
    }
    root.post(this::reportFullyDrawn);
  }

  private Repository.Source demoSource() {
    Repository.Source s = new Repository.Source();
    s.type = "demo";
    return s;
  }

  private void build() {
    root = new FrameLayout(this);
    root.setBackgroundColor(Ui.BG);
    setContentView(root);
    shell = ui.column();
    ui.pad(shell, 28, 12);
    root.addView(shell, new FrameLayout.LayoutParams(-1, -1));
    LinearLayout header = ui.row();
    shell.addView(header, new LinearLayout.LayoutParams(-1, ui.dp(58)));
    TextView brand = ui.title("atlas", 29);
    brand.setLetterSpacing(-.055f);
    header.addView(brand);
    TextView tv = ui.text(" TV", 13, Ui.MUTED);
    tv.setLetterSpacing(.15f);
    header.addView(tv);
    header.setContentDescription("Channel browser");
    sourceLabel = ui.title("Your playlists", 17);
    sourceLabel.setSingleLine(true);
    sourceLabel.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams sourceP = new LinearLayout.LayoutParams(0, -2, 1);
    sourceP.setMargins(ui.dp(24), 0, ui.dp(24), 0);
    header.addView(sourceLabel, sourceP);
    clock = ui.text("", 12, Ui.MUTED);
    header.addView(clock);
    space(header, 16);
    searchButton = browseAction("search", "Search", this::search);
    View playlistsButton = browseAction("playlists", "Playlists", this::playlistPicker);
    View settingsButton = browseAction("settings", "Settings", this::settings);
    header.addView(searchButton, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
    space(header, 8);
    header.addView(playlistsButton, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
    space(header, 8);
    header.addView(settingsButton, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
    LinearLayout body = ui.row();
    body.setGravity(Gravity.TOP);
    shell.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout sidebar = ui.column();
    body.addView(sidebar, new LinearLayout.LayoutParams(ui.dp(185), -1));
    groupList = list();
    groupAdapter = new GroupAdapter();
    groupList.setAdapter(groupAdapter);
    sidebar.addView(groupList, new LinearLayout.LayoutParams(-1, 0, 1));
    View border = new View(this);
    border.setBackgroundColor(Ui.LINE);
    LinearLayout.LayoutParams borderP = new LinearLayout.LayoutParams(ui.dp(1), -1);
    borderP.setMargins(ui.dp(12), ui.dp(12), ui.dp(20), ui.dp(12));
    body.addView(border, borderP);
    LinearLayout channels = ui.column();
    body.addView(channels, new LinearLayout.LayoutParams(ui.dp(253), -1));
    LinearLayout channelHeading = ui.row();
    channelHeading.setPadding(0, ui.dp(6), ui.dp(8), ui.dp(8));
    channels.addView(channelHeading);
    sectionTitle = ui.title("All channels", 19);
    sectionTitle.setSingleLine(true);
    sectionTitle.setEllipsize(TextUtils.TruncateAt.END);
    channelHeading.addView(sectionTitle, new LinearLayout.LayoutParams(0, -2, 1));
    countLabel = ui.text("", 11, Ui.MUTED);
    channelHeading.addView(countLabel);
    FrameLayout channelFrame = new FrameLayout(this);
    channels.addView(channelFrame, new LinearLayout.LayoutParams(-1, 0, 1));
    channelList = list();
    channelAdapter = new ChannelAdapter();
    channelList.setAdapter(channelAdapter);
    channelFrame.addView(channelList, new FrameLayout.LayoutParams(-1, -1));
    empty = ui.text("", 14, Ui.MUTED);
    empty.setGravity(Gravity.CENTER);
    empty.setPadding(ui.dp(20), 0, ui.dp(20), 0);
    channelFrame.addView(empty, new FrameLayout.LayoutParams(-1, -1));
    right = ui.column();
    LinearLayout.LayoutParams rightP = new LinearLayout.LayoutParams(0, -1, 1);
    rightP.leftMargin = ui.dp(22);
    body.addView(right, rightP);
    preview = new FrameLayout(this);
    preview.setId(View.generateViewId());
    preview.setBackground(ui.background(Ui.SURFACE, 14));
    preview.setClipToOutline(true);
    right.addView(preview, new LinearLayout.LayoutParams(-1, ui.dp(205)));
    playerHome = new FrameLayout(this);
    preview.addView(playerHome, new FrameLayout.LayoutParams(-1, -1));
    preview.setOnClickListener(
        v -> {
          if (selected != null) enterFullscreen();
        });
    preview.setOnFocusChangeListener(
        (v, f) -> {
          preview.setForeground(f ? outline() : null);
        });
    preview.setOnKeyListener(
        (v, key, event) -> {
          if (key == KeyEvent.KEYCODE_DPAD_LEFT && event.getAction() == KeyEvent.ACTION_DOWN) {
            focusChannel();
            return true;
          }
          return false;
        });
    programmeArea = ui.column();
    programmeArea.setPadding(0, ui.dp(16), 0, 0);
    right.addView(programmeArea, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout channelLine = ui.row();
    programmeArea.addView(channelLine);
    channelLabel = ui.text("", 10, Ui.MUTED);
    channelLabel.setVisibility(View.GONE);
    channelLabel.setLetterSpacing(.09f);
    channelLabel.setSingleLine();
    channelLabel.setEllipsize(TextUtils.TruncateAt.END);
    channelLine.addView(channelLabel, new LinearLayout.LayoutParams(0, -2, 1));
    favoriteButton =
        ui.button(
            "Add favourite",
            () -> {
              if (detailsChannel != null) toggleFavourite(detailsChannel);
            });
    favoriteButton.setTextSize(10);
    favoriteButton.setPadding(ui.dp(10), ui.dp(7), ui.dp(10), ui.dp(7));
    channelLine.addView(favoriteButton);
    favoriteButton.setVisibility(View.GONE);
    favoriteButton.setOnKeyListener(
        (v, key, event) -> {
          if (key != KeyEvent.KEYCODE_DPAD_LEFT || event.getAction() != KeyEvent.ACTION_DOWN)
            return false;
          focusChannel();
          return true;
        });
    programmeTitle = ui.title("Choose a channel", 23);
    programmeTitle.setMaxLines(2);
    LinearLayout.LayoutParams titleP = new LinearLayout.LayoutParams(-1, -2);
    titleP.topMargin = ui.dp(10);
    programmeArea.addView(programmeTitle, titleP);
    programmeMeta = ui.text("", 11, Ui.MUTED);
    LinearLayout.LayoutParams metaP = new LinearLayout.LayoutParams(-1, -2);
    metaP.topMargin = ui.dp(8);
    programmeMeta.setVisibility(View.GONE);
    programmeArea.addView(programmeMeta, metaP);
    progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    progress.setMax(1000);
    progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
    progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.RAISED));
    LinearLayout.LayoutParams progressP = new LinearLayout.LayoutParams(-1, ui.dp(3));
    progressP.setMargins(0, ui.dp(13), 0, ui.dp(11));
    programmeArea.addView(progress, progressP);
    progress.setVisibility(View.GONE);
    programmeDescription =
        ui.text("Press OK to preview, then press OK again for full screen.", 12, Ui.MUTED);
    programmeDescription.setLineSpacing(ui.dp(3), 1);
    programmeDescription.setMaxLines(2);
    programmeDescription.setEllipsize(TextUtils.TruncateAt.END);
    programmeArea.addView(programmeDescription, new LinearLayout.LayoutParams(-1, -2));
    nextProgramme = ui.text("", 11, Ui.TEXT);
    nextProgramme.setSingleLine();
    nextProgramme.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams nextP = new LinearLayout.LayoutParams(-1, -2);
    nextP.topMargin = ui.dp(8);
    programmeArea.addView(nextProgramme, nextP);
    footer = ui.text("", 10, Ui.MUTED);
    footer.setSingleLine(true);
    footer.setEllipsize(TextUtils.TruncateAt.END);
    footer.setPadding(0, ui.dp(6), 0, 0);
    LinearLayout.LayoutParams footerP = new LinearLayout.LayoutParams(-2, -2);
    footerP.gravity = Gravity.END;
    right.addView(footer, footerP);
    right.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) -> {
          int programmeReserve =
              Math.round(ui.dp(210) * getResources().getConfiguration().fontScale);
          int available = b - t - footer.getHeight() - programmeReserve;
          int height = Math.min((r - l) * 9 / 16, Math.max(0, available));
          if (preview.getLayoutParams().height != height) {
            preview.getLayoutParams().height = height;
            preview.requestLayout();
          }
        });
    updatePreview();
    shell.setVisibility(View.GONE);
    home =
        new AtlasHome(
            this,
            this::openLive,
            () -> openDemand(OnDemand.Section.SHOWS),
            () -> openDemand(OnDemand.Section.MOVIES),
            this::playlistPicker,
            this::addPlaylist,
            () -> loadSource(demoSource()),
            this::scheduleCatalogueWarmup);
    home.setPlaylist(null);
    root.addView(home, new FrameLayout.LayoutParams(-1, -1));
    showOpeningOverlay();
  }

  private void showOpeningOverlay() {
    RelativeLayout overlay = new RelativeLayout(this);
    overlay.setBackgroundColor(0x990D0E12);
    overlay.setClickable(true);
    overlay.setFocusableInTouchMode(true);
    overlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

    ProgressBar spinner = new ProgressBar(this);
    spinner.setId(View.generateViewId());
    spinner.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    RelativeLayout.LayoutParams spinnerParams =
        new RelativeLayout.LayoutParams(ui.dp(32), ui.dp(32));
    spinnerParams.addRule(RelativeLayout.CENTER_IN_PARENT);
    overlay.addView(spinner, spinnerParams);

    TextView label = ui.text("Opening saved playlist…", 14, Ui.TEXT);
    label.setGravity(Gravity.CENTER);
    RelativeLayout.LayoutParams labelParams = new RelativeLayout.LayoutParams(-2, -2);
    labelParams.addRule(RelativeLayout.BELOW, spinner.getId());
    labelParams.addRule(RelativeLayout.CENTER_HORIZONTAL);
    labelParams.topMargin = ui.dp(14);
    overlay.addView(label, labelParams);

    home.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      int radius = ui.dp(6);
      home.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
    }
    openingLibrary = overlay;
    root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
    overlay.requestFocus();
  }

  private void buildPlaybackView() {
    video = new PlayerView(this);
    video.setUseController(false);
    video.setShutterBackgroundColor(Ui.SURFACE);
    video.setFocusable(false);
    playerHome.addView(video, new FrameLayout.LayoutParams(-1, -1));
    playerStatus = ui.text("Select a channel to begin", 13, Ui.MUTED);
    playerStatus.setGravity(Gravity.CENTER);
    playerStatus.setBackgroundColor(Ui.SURFACE);
    playerHome.addView(playerStatus, new FrameLayout.LayoutParams(-1, -1));

    streamNotice = ui.row();
    streamNotice.setBackground(ui.background(0xd90d0e12, 12));
    streamNotice.setPadding(ui.dp(10), ui.dp(7), ui.dp(10), ui.dp(7));
    streamSpinner = new ProgressBar(this);
    streamSpinner.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams spinnerParams = new LinearLayout.LayoutParams(ui.dp(15), ui.dp(15));
    spinnerParams.rightMargin = ui.dp(7);
    streamNotice.addView(streamSpinner, spinnerParams);
    streamMessage = ui.text("", 12, Ui.TEXT);
    streamMessage.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    streamNotice.addView(streamMessage);
    streamNotice.setVisibility(View.GONE);
    FrameLayout.LayoutParams noticeParams =
        new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
    noticeParams.setMargins(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
    playerHome.addView(streamNotice, noticeParams);

    playbackControls =
        new PlaybackControls(
            this,
            new PlaybackControls.Actions() {
              public void back() {
                exitFullscreen();
              }

              public void step(int direction) {
                stepChannel(direction);
              }

              public void favourite() {
                toggleSelectedFavourite();
              }

              public void playPause() {
                if (player != null) {
                  player.setPlayWhenReady(!player.getPlayWhenReady());
                  refreshPlaybackControls();
                }
              }

              public void audio() {
                chooseTrack(C.TRACK_TYPE_AUDIO);
              }

              public void subtitles() {
                chooseTrack(C.TRACK_TYPE_TEXT);
              }

              public void retry() {
                if (selected == null) return;
                if (onDemandVideo != null && player != null)
                  onDemandPosition = player.getCurrentPosition();
                startChannel(selected);
              }

              public void interacted() {
                scheduleControlsHide();
              }
            });
    playerHome.addView(playbackControls, new FrameLayout.LayoutParams(-1, -1));
    video.setOnTouchListener(
        (v, event) -> {
          if (!fullscreen) return false;
          if (event.getAction() == MotionEvent.ACTION_UP) {
            v.performClick();
            showPlaybackControls(true);
          }
          return true;
        });
  }

  private void positionStreamNotice(boolean controlsVisible) {
    FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) streamNotice.getLayoutParams();
    int gravity = Gravity.END | (controlsVisible ? Gravity.TOP : Gravity.BOTTOM);
    if (params.gravity != gravity) {
      params.gravity = gravity;
      streamNotice.setLayoutParams(params);
    }
  }

  private void showStreamStatus(boolean hasFrame, String message, boolean loading) {
    if (hasFrame) {
      playerStatus.setVisibility(View.GONE);
      streamMessage.setText(message);
      streamSpinner.setVisibility(loading ? View.VISIBLE : View.GONE);
      streamNotice.setVisibility(View.VISIBLE);
    } else {
      streamNotice.setVisibility(View.GONE);
      playerStatus.setText(message);
      playerStatus.setVisibility(View.VISIBLE);
    }
  }

  private void playlistTitle(String label) {
    sourceLabel.setText(label);
    sourceLabel.setContentDescription("Current playlist: " + label);
  }

  private View browseAction(String symbol, String label, Runnable action) {
    View button =
        ui.iconButton(
            symbol,
            label,
            action,
            (v, focused) -> {
              if (focused && footer != null && !busy)
                footer.setText("OK  " + label + "  ·  Down  Groups");
            });
    button.setOnKeyListener(
        (v, key, event) -> {
          if (key == KeyEvent.KEYCODE_DPAD_DOWN && event.getAction() == KeyEvent.ACTION_DOWN) {
            focusGroup();
            return true;
          }
          return false;
        });
    return button;
  }

  private GradientDrawable outline() {
    GradientDrawable d = new GradientDrawable();
    d.setColor(Color.TRANSPARENT);
    d.setCornerRadius(ui.dp(14));
    d.setStroke(ui.dp(2), Ui.TEXT);
    return d;
  }

  private RecyclerView list() {
    RecyclerView v = new RecyclerView(this);
    v.setLayoutManager(new LinearLayoutManager(this));
    v.setItemAnimator(null);
    v.setClipToPadding(false);
    v.setPadding(ui.dp(2), ui.dp(2), ui.dp(8), ui.dp(4));
    v.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
    return v;
  }

  private void space(LinearLayout parent, int size) {
    View v = new View(this);
    parent.addView(v, new LinearLayout.LayoutParams(ui.dp(size), 1));
  }

  private void showHome() {
    if (demand != null) demand.clear();
    if (selected != null) clearPlaybackSelection();
    shell.setVisibility(View.GONE);
    home.setPlaylist(catalogue == null ? null : catalogue.source);
    home.setVisibility(View.VISIBLE);
    home.focusDefault(catalogue != null);
  }

  private void openLive() {
    if (catalogue == null) {
      addPlaylist();
      return;
    }
    if (catalogue.channels.isEmpty()) {
      toast("This playlist has no live channels.");
      return;
    }
    home.setVisibility(View.GONE);
    shell.setVisibility(View.VISIBLE);
    focusGroup();
  }

  private void scheduleCatalogueWarmup(OnDemand.Section section) {
    if (catalogueWarmup != null) main.removeCallbacks(catalogueWarmup);
    catalogueWarmup = null;
    if (section == null || catalogue == null || stopped) return;
    Repository.Source source = catalogue.source;
    if (!"xtream".equals(source.type)) return;
    catalogueWarmup = () -> {
      catalogueWarmup = null;
      if (!stopped && home.isShown() && catalogue != null && catalogue.source == source)
        DemandCatalogueCache.shared(this).prefetch(source, section);
    };
    main.postDelayed(catalogueWarmup, 450);
  }

  private void openDemand(OnDemand.Section section) {
    scheduleCatalogueWarmup(null);
    if (demand == null) {
      demand =
          new DemandBrowser(this, logos, this::showHome, this::addPlaylist, this::playOnDemand);
      root.addView(demand, new FrameLayout.LayoutParams(-1, -1));
    }
    home.setVisibility(View.GONE);
    demand.open(catalogue == null ? null : catalogue.source, section);
  }

  private void playOnDemand(DemandBrowser.Video item) {
    onDemandVideo = item;
    onDemandPosition = 0;
    selected =
        new Channel("on-demand", item.title(), "", item.url(), "", "", Collections.emptyMap());
    startChannel(selected);
    enterFullscreen();
  }

  private void useCatalogue(Repository.Catalogue c, LibraryState saved) {
    catalogue = c;
    activePlaylistId = c.source.id;
    library = saved;
    playlistTitle(c.source.label);
    home.setPlaylist(c.source);
    guide.clear();
    rebuildGroups();
    showGroup(groups.contains(activeGroup) ? activeGroup : LibraryState.ALL);
    footer.setText("Up / Down  Browse");
    long token = ++generation;
    if (c.channels.isEmpty()) return;
    guideIo.execute(
        () -> {
          try {
            Map<String, List<Programme>> g = repo.guide(c);
            main.post(
                () -> {
                  if (token != generation || isFinishing()) return;
                  guide = g;
                  channelAdapter.notifyDataSetChanged();
                  updateProgramme();
                  if (fullscreen) refreshPlaybackControls();
                });
          } catch (Exception e) {
            main.post(
                () -> {
                  if (token == generation) toast("Guide unavailable. Channels can still play.");
                });
          }
        });
  }

  private void rebuildGroups() {
    main.removeCallbacks(showPendingGroup);
    pendingGroup = null;
    groups.clear();
    groups.add(LibraryState.ALL);
    groups.add(LibraryState.FAVOURITES);
    groups.add(LibraryState.RECENT);
    if (catalogue != null)
      for (String g : library.groups(catalogue.channelsByGroup.keySet()))
        if (!library.hidden.contains(g)) groups.add(g);
    groupAdapter.notifyDataSetChanged();
  }

  private String groupLabel(String g) {
    return LibraryState.ALL.equals(g)
        ? "All channels"
        : LibraryState.FAVOURITES.equals(g)
            ? "Favourites"
            : LibraryState.RECENT.equals(g) ? "Recently watched" : library.label(g);
  }

  private void queueGroup(String group) {
    if (pendingGroup == null) {
      if (group.equals(activeGroup)) return;
      // Refresh the channel column at most once per 90 ms while remote repeat moves focus.
      main.postDelayed(
          showPendingGroup, Math.max(0, 90 - (SystemClock.uptimeMillis() - groupShownAt)));
    }
    pendingGroup = group;
  }

  private void showGroup(String group) {
    main.removeCallbacks(showPendingGroup);
    pendingGroup = null;
    groupShownAt = SystemClock.uptimeMillis();
    activeGroup = group;
    sectionTitle.setText(groupLabel(group));
    if (catalogue == null) visible = Collections.emptyList();
    else if (LibraryState.ALL.equals(group) && query.isEmpty()) visible = catalogue.channels;
    else if (LibraryState.ALL.equals(group)
        || LibraryState.FAVOURITES.equals(group)
        || LibraryState.RECENT.equals(group)) {
      visible = library.filter(catalogue.channels, group, query);
    } else {
      List<Channel> channels =
          catalogue.channelsByGroup.getOrDefault(group, Collections.emptyList());
      visible = query.isEmpty() ? channels : library.filter(channels, group, query);
    }
    countLabel.setText(String.valueOf(visible.size()));
    channelAdapter.notifyDataSetChanged();
    // Restyle in place: rebinding this RecyclerView while a group gains focus can steal that focus.
    for (int i = 0; i < groupList.getChildCount(); i++) {
      RowHolder holder = (RowHolder) groupList.getChildViewHolder(groupList.getChildAt(i));
      int at = holder.getBindingAdapterPosition();
      if (at >= 0 && at < groups.size())
        holder.style(
            movingGroup == null
                ? groups.get(at).equals(activeGroup)
                : movingGroups.contains(groups.get(at)));
    }
    channelList.scrollToPosition(0);
    if (visible.isEmpty())
      empty.setText(
          LibraryState.FAVOURITES.equals(group)
              ? "Your favourites live here.\nHold OK on a channel to add one."
              : LibraryState.RECENT.equals(group)
                  ? "Channels appear here after you watch them."
                  : "No matching channels.");
    empty.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
  }

  private void focusChannel() {
    if (visible.isEmpty()) return;
    int found = visible.indexOf(detailsChannel == null ? selected : detailsChannel);
    final int at = Math.max(0, found);
    channelList.scrollToPosition(at);
    channelList.post(
        () -> {
          RecyclerView.ViewHolder h = channelList.findViewHolderForAdapterPosition(at);
          if (h != null) h.itemView.requestFocus();
        });
  }

  private void focusGroup() {
    focusGroup(activeGroup);
  }

  private void focusGroup(String id) {
    int at = Math.max(0, groups.indexOf(id));
    groupList.scrollToPosition(at);
    groupList.post(
        () -> {
          RecyclerView.ViewHolder h = groupList.findViewHolderForAdapterPosition(at);
          if (h != null) h.itemView.requestFocus();
        });
  }

  /** Page by the rows that fit in this list, keeping remote focus in the same column. */
  private void pageList(RecyclerView list, int direction) {
    LinearLayoutManager layout = (LinearLayoutManager) list.getLayoutManager();
    int count = list.getAdapter().getItemCount();
    if (count == 0 || list.getChildCount() == 0) return;
    View focused = list.findFocus();
    View row = focused == null ? null : list.findContainingItemView(focused);
    int current = row == null ? RecyclerView.NO_POSITION : list.getChildAdapterPosition(row);
    if (current == RecyclerView.NO_POSITION) current = layout.findFirstVisibleItemPosition();
    if (current == RecyclerView.NO_POSITION) return;
    if (row == null) row = list.getChildAt(0);
    RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) row.getLayoutParams();
    int rowHeight = layout.getDecoratedMeasuredHeight(row) + params.topMargin + params.bottomMargin;
    int viewport = list.getHeight() - list.getPaddingTop() - list.getPaddingBottom();
    int rowsPerPage = Math.max(1, viewport / Math.max(1, rowHeight));
    int target = Math.max(0, Math.min(count - 1, current + direction * rowsPerPage));
    if (target == current) return;
    list.stopScroll();
    // scrollBy lays out the newly visible rows synchronously, so focus moves with the page.
    list.scrollBy(0, (target - current) * rowHeight);
    View next = layout.findViewByPosition(target);
    if (next != null) next.requestFocus();
  }

  private void moveListFocus(RecyclerView list, int direction, boolean repeated) {
    if (list.getScrollState() != RecyclerView.SCROLL_STATE_IDLE) list.stopScroll();
    View row = list.findContainingItemView(list.findFocus());
    if (row == null) return;
    int current = list.getChildAdapterPosition(row);
    if (current == RecyclerView.NO_POSITION) return;
    int target = current + direction;
    if (target < 0 && list == groupList && !repeated) {
      searchButton.requestFocus();
      return;
    }
    if (target < 0 || target >= list.getAdapter().getItemCount()) return;

    RecyclerView.LayoutManager layout = list.getLayoutManager();
    View next = layout.findViewByPosition(target);
    if (next == null) {
      RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) row.getLayoutParams();
      list.scrollBy(0, direction * (row.getHeight() + params.topMargin + params.bottomMargin));
      next = layout.findViewByPosition(target);
    }
    if (next == null) return;

    // Keep one focused row per key event. Expose it before requesting focus so RecyclerView
    // doesn't start a competing scroll that the next repeat would interrupt.
    RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) next.getLayoutParams();
    int top = layout.getDecoratedTop(next) - params.topMargin - list.getPaddingTop();
    int bottom =
        layout.getDecoratedBottom(next)
            + params.bottomMargin
            - (list.getHeight() - list.getPaddingBottom());
    int delta = top < 0 ? top : Math.max(0, bottom);
    if (delta != 0) list.scrollBy(0, delta);
    next.requestFocus();
  }

  private void beginReorder(String group) {
    beginReorder(Collections.singleton(group));
  }

  private void beginReorder(Set<String> selectedGroups) {
    orderBeforeMove = new ArrayList<>(library.groupOrder);
    movingGroups.clear();
    for (String group : library.groups(catalogue.channels))
      if (selectedGroups.contains(group)) movingGroups.add(group);
    if (movingGroups.isEmpty()) return;
    movingGroup = movingGroups.iterator().next();
    library.collectGroups(movingGroups, catalogue.channels);
    footer.setText("Opening group organiser…");
    if (hasWindowFocus()) showReorderHint();
    rebuildGroups();
    focusGroup(movingGroup);
  }

  private void selectGroupsToMove(String initial) {
    List<String> options = new ArrayList<>();
    for (String group : library.groups(catalogue.channels))
      if (!library.hidden.contains(group)) options.add(group);
    boolean[] checked = new boolean[options.size()];
    Set<String> selection = new LinkedHashSet<>();
    selection.add(initial);
    String[] labels = new String[options.size()];
    for (int i = 0; i < options.size(); i++) {
      checked[i] = options.get(i).equals(initial);
      labels[i] = library.label(options.get(i));
    }
    TvDialog dialog = new TvDialog(ui, "Select groups to move", 496);
    dialog.action("Cancel", false, null);
    Button move = dialog.action("Move selected (1)", true, () -> beginReorder(selection));
    dialog.multiple(
        labels,
        checked,
        which -> {
          if (checked[which]) selection.add(options.get(which));
          else selection.remove(options.get(which));
          move.setText("Move selected (" + selection.size() + ")");
          move.setEnabled(!selection.isEmpty());
        });
    dialog.show();
  }

  private void showReorderHint() {
    footer.setText(
        "ORGANISING GROUPS  ·  " + movingGroups.size() + " selected  ·  OK  Save  ·  Back  Cancel");
    focusGroup(movingGroup);
  }

  @Override
  public void onWindowFocusChanged(boolean hasFocus) {
    super.onWindowFocusChanged(hasFocus);
    if (hasFocus && movingGroup != null) showReorderHint();
    if (fullscreen) {
      if (hasFocus) scheduleControlsHide();
      else main.removeCallbacks(hidePlaybackControls);
    }
  }

  private void endReorder(boolean save) {
    String group = movingGroup;
    if (!save) {
      library.groupOrder.clear();
      library.groupOrder.addAll(orderBeforeMove);
    }
    movingGroup = null;
    movingGroups.clear();
    if (save) persist();
    rebuildGroups();
    focusGroup(group);
    footer.setText("OK  Channels  ·  Hold OK  Options  ·  Info  Name");
  }

  private boolean isSelected(Channel c) {
    return selected != null && selected.id.equals(c.id);
  }

  private void showChannelHint(Channel c) {
    if (!busy && movingGroup == null)
      footer.setText((isSelected(c) ? "OK  Full screen" : "OK  Preview") + "  ·  Hold OK  Options");
  }

  private void inspectChannel(Channel c) {
    if (detailsChannel == c) return;
    detailsChannel = c;
    updateProgramme();
  }

  private void updatePreview() {
    boolean show = selected != null;
    playerHome.setVisibility(show ? View.VISIBLE : View.INVISIBLE);
    preview.setContentDescription(show ? "Channel preview. Press OK for full screen." : null);
    preview.setClickable(show);
    preview.setFocusable(show);
    if (player != null) player.setVolume(show ? 1f : 0f);
  }

  private void playChannel(Channel c) {
    selected = c;
    inspectChannel(c);
    updatePreview();
    for (int i = 0; i < channelList.getChildCount(); i++) {
      RowHolder holder = (RowHolder) channelList.getChildViewHolder(channelList.getChildAt(i));
      int position = holder.getBindingAdapterPosition();
      if (position >= 0 && position < visible.size())
        holder.style(isSelected(visible.get(position)));
    }
    startChannel(c);
  }

  private void startChannel(Channel c) {
    if (stopped || selected == null || !selected.id.equals(c.id)) return;
    if (video == null) buildPlaybackView();
    if (pendingHistory != null) main.removeCallbacks(pendingHistory);
    readySince = 0;
    playingId = c.id;
    estimatedFrameRate = 0;
    video.setKeepContentOnPlayerReset(false);
    releasePlayer();
    showStreamStatus(false, "Connecting…", true);
    DefaultHttpDataSource.Factory http =
        new DefaultHttpDataSource.Factory()
            .setUserAgent("AtlasTV/0.1")
            .setDefaultRequestProperties(c.headers)
            .setConnectTimeoutMs(12000)
            .setReadTimeoutMs(15000)
            .setAllowCrossProtocolRedirects(true);
    player =
        new ExoPlayer.Builder(this)
            .setLoadControl(
                new DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                        DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                        DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                        4000)
                    .build())
            .setMediaSourceFactory(
                new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this, http)))
            .build();
    updatePreview();
    player.setAudioAttributes(
        new AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build(),
        true);
    video.setPlayer(player);
    ExoPlayer session = player;
    FrameRateTracker cadence = new FrameRateTracker();
    player.setVideoFrameMetadataListener(
        (presentationTimeUs, releaseTimeNs, format, mediaFormat) -> {
          if (format.frameRate > 0) return;
          float fps = cadence.sample(presentationTimeUs);
          if (fps > 0)
            main.post(
                () -> {
                  if (player == session) {
                    estimatedFrameRate = fps;
                    refreshPlaybackControls();
                  }
                });
        });
    player.addAnalyticsListener(
        new AnalyticsListener() {
          @Override
          public void onEvents(Player source, AnalyticsListener.Events events) {
            if (player == session
                && (events.contains(AnalyticsListener.EVENT_VIDEO_INPUT_FORMAT_CHANGED)
                    || events.contains(AnalyticsListener.EVENT_AUDIO_INPUT_FORMAT_CHANGED)))
              refreshPlaybackControls();
          }
        });
    session.addListener(new StreamListener(session, c));
    MediaItem.Builder media = new MediaItem.Builder().setUri(c.url);
    String lower = c.url.toLowerCase(Locale.ROOT);
    if (lower.contains(".m3u8")) media.setMimeType(MimeTypes.APPLICATION_M3U8);
    else if (lower.contains(".mpd")) media.setMimeType(MimeTypes.APPLICATION_MPD);
    player.setMediaItem(media.build(), onDemandVideo == null ? C.TIME_UNSET : onDemandPosition);
    player.setRepeatMode(
        onDemandVideo == null && "demo".equals(catalogue.source.type)
            ? Player.REPEAT_MODE_ONE
            : Player.REPEAT_MODE_OFF);
    player.prepare();
    player.play();
  }

  private void releasePlayer() {
    if (pendingReconnect != null) {
      main.removeCallbacks(pendingReconnect);
      pendingReconnect = null;
    }
    ExoPlayer previous = player;
    if (previous == null) return;
    player = null;
    video.setPlayer(null);
    previous.release();
  }

  private static boolean canReconnect(PlaybackException error) {
    switch (error.errorCode) {
      case PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW:
      case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED:
      case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT:
        return true;
      case PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS:
        if (error.getCause() instanceof HttpDataSource.InvalidResponseCodeException response)
          return response.responseCode == 408
              || (response.responseCode >= 500 && response.responseCode < 600);
        return false;
      default:
        return false;
    }
  }

  private final class StreamListener implements Player.Listener {
    private final ExoPlayer session;
    private final Channel channel;
    private boolean hasFrame;
    private int reconnectAttempts;
    private long playingSince;

    StreamListener(ExoPlayer session, Channel channel) {
      this.session = session;
      this.channel = channel;
    }

    @Override
    public void onRenderedFirstFrame() {
      if (player != session) return;
      hasFrame = true;
      video.setKeepContentOnPlayerReset(true);
    }

    @Override
    public void onTracksChanged(Tracks tracks) {
      if (player == session) refreshPlaybackControls();
    }

    @Override
    public void onIsPlayingChanged(boolean isPlaying) {
      if (player != session) return;
      refreshPlaybackControls();
      scheduleControlsHide();
      if (isPlaying) {
        playingSince = SystemClock.elapsedRealtime();
        recordAfterViewing(channel);
      } else {
        notePlaybackStopped();
        readySince = 0;
        if (pendingHistory != null) main.removeCallbacks(pendingHistory);
      }
    }

    @Override
    public void onPlaybackStateChanged(int state) {
      if (player != session) return;
      refreshPlaybackControls();
      if (state == Player.STATE_BUFFERING) {
        showStreamStatus(hasFrame, hasFrame ? "Buffering…" : "Loading picture…", true);
      } else if (state == Player.STATE_READY) {
        playerStatus.setVisibility(View.GONE);
        streamNotice.setVisibility(View.GONE);
        recordAfterViewing(channel);
      } else if (state == Player.STATE_ENDED && onDemandVideo != null) {
        main.post(
            () -> {
              if (player == session) exitFullscreen();
            });
      } else if (state == Player.STATE_ENDED && !"demo".equals(catalogue.source.type)) {
        showStreamStatus(
            hasFrame, hasFrame ? "Stream ended" : "Stream ended. Press OK to retry.", false);
        if (fullscreen) showPlaybackControls(true);
      }
    }

    @Override
    public void onPlayerError(PlaybackException error) {
      if (player != session) return;
      notePlaybackStopped();
      readySince = 0;
      if (canReconnect(error) && session.getPlayWhenReady() && reconnectAttempts < 2) {
        long delay = reconnectAttempts++ == 0 ? 1000 : 3000;
        showStreamStatus(hasFrame, "Reconnecting…", true);
        pendingReconnect =
            () -> {
              pendingReconnect = null;
              if (player != session || stopped) return;
              if (onDemandVideo == null) session.seekToDefaultPosition();
              session.prepare();
            };
        main.postDelayed(pendingReconnect, delay);
        return;
      }
      showStreamStatus(
          hasFrame,
          hasFrame
              ? "Stream interrupted"
              : "Channel unavailable\n\nPress OK to retry, or choose another channel."
                  + "\nCheck your playlist and VPN connection.",
          false);
      refreshPlaybackControls();
      if (fullscreen) showPlaybackControls(true);
    }

    private void notePlaybackStopped() {
      // A brief reconnect followed by another failure still uses the same retry budget.
      if (playingSince != 0 && SystemClock.elapsedRealtime() - playingSince >= 30_000)
        reconnectAttempts = 0;
      playingSince = 0;
    }
  }

  private void recordAfterViewing(Channel c) {
    if (onDemandVideo != null || readySince != 0) return;
    readySince = System.currentTimeMillis();
    pendingHistory =
        () -> {
          if (selected != null
              && selected.id.equals(c.id)
              && player != null
              && player.isPlaying()) {
            library.watched(c.id);
            persist();
          }
        };
    main.postDelayed(pendingHistory, 5000);
  }

  private List<Programme> channelGuide(Channel c) {
    return guide.getOrDefault(c.epgId, Collections.emptyList());
  }

  private Programme current(Channel c) {
    long now = System.currentTimeMillis();
    for (Programme p : channelGuide(c)) if (p.start <= now && p.end > now) return p;
    return null;
  }

  private String time(long t) {
    return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(t));
  }

  private void updateProgramme() {
    Channel channel = detailsChannel;
    if (channel == null) return;
    channelLabel.setVisibility(View.VISIBLE);
    programmeMeta.setVisibility(View.VISIBLE);
    channelLabel.setText(channel.name.toUpperCase(Locale.getDefault()));
    favoriteButton.setVisibility(View.VISIBLE);
    favoriteButton.setText(
        library.favourites.contains(channel.id) ? "Remove favourite" : "Add favourite");
    Programme p = current(channel);
    if (p == null) {
      programmeTitle.setText(channel.name);
      programmeMeta.setText("Programme guide unavailable");
      nextProgramme.setText("");
      programmeDescription.setText(
          catalogue.source.epg.isEmpty()
              ? "Add an XMLTV guide in Playlist options to see what’s on now and coming next."
              : "No programme information matched this channel. Playback is still available.");
      progress.setVisibility(View.GONE);
      return;
    }
    programmeTitle.setText(p.title);
    long now = System.currentTimeMillis();
    programmeMeta.setText(
        time(p.start)
            + " – "
            + time(p.end)
            + "   ·   "
            + Math.max(1, (p.end - now) / 60000)
            + " min left");
    progress.setVisibility(View.VISIBLE);
    progress.setProgress(
        (int) Math.min(1000, Math.max(0, (now - p.start) * 1000 / Math.max(1, p.end - p.start))));
    Programme next = null;
    for (Programme item : channelGuide(channel))
      if (item.start >= p.end) {
        next = item;
        break;
      }
    programmeDescription.setText(
        p.description.isEmpty() ? "No programme description available." : p.description);
    nextProgramme.setText(next == null ? "" : "Next  " + time(next.start) + "   " + next.title);
  }

  private void refreshPlaybackControls() {
    if (playbackControls == null || selected == null) return;
    playbackControls.bind(
        selected,
        onDemandVideo == null ? current(selected) : null,
        library.favourites.contains(selected.id),
        player != null && player.getPlayWhenReady(),
        visible.indexOf(selected),
        visible.size(),
        player != null && player.getCurrentTracks().isTypeSupported(C.TRACK_TYPE_AUDIO),
        player != null && player.getCurrentTracks().isTypeSupported(C.TRACK_TYPE_TEXT),
        playerNeedsRetry(),
        catalogue != null && "demo".equals(catalogue.source.type),
        onDemandVideo == null ? null : onDemandVideo.subtitle(),
        player != null && player.isCurrentMediaItemSeekable(),
        player != null && playingId.equals(selected.id)
            ? StreamInfo.describe(
                player.getVideoFormat(), player.getAudioFormat(), estimatedFrameRate)
            : "");
  }

  private boolean playerNeedsRetry() {
    return player != null
        && pendingReconnect == null
        && (player.getPlayerError() != null || player.getPlaybackState() == Player.STATE_ENDED);
  }

  private void showPlaybackControls(boolean focus) {
    if (!fullscreen) return;
    refreshPlaybackControls();
    boolean wasHidden = playbackControls.getVisibility() != View.VISIBLE;
    playbackControls.setVisibility(View.VISIBLE);
    positionStreamNotice(true);
    video.setFocusable(false);
    if (focus && (wasHidden || !playbackControls.hasFocus())) playbackControls.focusPrimary();
    scheduleControlsHide();
  }

  private void scheduleControlsHide() {
    main.removeCallbacks(hidePlaybackControls);
    if (fullscreen
        && hasWindowFocus()
        && player != null
        && player.getPlayWhenReady()
        && !playerNeedsRetry()) main.postDelayed(hidePlaybackControls, 5000);
  }

  private void stepChannel(int direction) {
    if (onDemandVideo != null) {
      if (player != null && player.isCurrentMediaItemSeekable()) {
        long position = player.getCurrentPosition() + direction * 30_000L;
        player.seekTo(Math.max(0, Math.min(player.getDuration(), position)));
        showPlaybackControls(false);
      }
      return;
    }
    int next = visible.indexOf(selected) + direction;
    if (next < 0 || next >= visible.size()) return;
    playChannel(visible.get(next));
    showPlaybackControls(false);
  }

  private void chooseTrack(int type) {
    if (player == null) return;
    main.removeCallbacks(hidePlaybackControls);
    ExoPlayer current = player;
    boolean subtitles = type == C.TRACK_TYPE_TEXT;
    if (!current.getCurrentTracks().isTypeSupported(type)) {
      toast(
          subtitles ? "No subtitles available for this channel." : "No audio tracks available yet.");
      scheduleControlsHide();
      return;
    }
    List<String> names = new ArrayList<>();
    List<TrackSelectionOverride> choices = new ArrayList<>();
    names.add("Auto");
    choices.add(null);
    if (subtitles) {
      names.add("None");
      choices.add(null);
    }
    TrackSelectionParameters configured = current.getTrackSelectionParameters();
    int checked = subtitles && configured.disabledTrackTypes.contains(type) ? 1 : 0;
    DefaultTrackNameProvider namer = new DefaultTrackNameProvider(getResources());
    for (Tracks.Group group : current.getCurrentTracks().getGroups()) {
      if (group.getType() != type) continue;
      TrackGroup mediaGroup = group.getMediaTrackGroup();
      TrackSelectionOverride override = configured.overrides.get(mediaGroup);
      for (int i = 0; i < group.length; i++) {
        if (!group.isTrackSupported(i)) continue;
        if (checked == 0 && override != null && override.trackIndices.contains(i))
          checked = names.size();
        names.add(namer.getTrackName(group.getTrackFormat(i)));
        choices.add(new TrackSelectionOverride(mediaGroup, i));
      }
    }
    TvDialog dialog = new TvDialog(ui, subtitles ? "Subtitles" : "Audio language", 440);
    int[] selectedTrack = {checked};
    dialog.single(names.toArray(new String[0]), checked, index -> selectedTrack[0] = index);
    dialog.action("Cancel", false, null);
    dialog.action(
        "OK",
        true,
        () -> {
          if (player != current) return;
          int index = selectedTrack[0];
          TrackSelectionParameters.Builder parameters =
              current.getTrackSelectionParameters().buildUpon()
                  .setTrackTypeDisabled(type, subtitles && index == 1)
                  .clearOverridesOfType(type);
          TrackSelectionOverride override = choices.get(index);
          if (override != null) parameters.addOverride(override);
          current.setTrackSelectionParameters(parameters.build());
        });
    dialog.window.setOnDismissListener(
        d -> {
          refreshPlaybackControls();
          scheduleControlsHide();
        });
    dialog.show();
  }

  private void enterFullscreen() {
    if (selected == null) return;
    if (player == null || !playingId.equals(selected.id) || playerNeedsRetry())
      startChannel(selected);
    if (fullscreen) return;
    fullscreen = true;
    if (onDemandVideo == null) inspectChannel(selected);
    else demand.setVisibility(View.GONE);
    updatePreview();
    preview.removeView(playerHome);
    shell.setVisibility(View.GONE);
    root.addView(playerHome, new FrameLayout.LayoutParams(-1, -1));
    video.setFocusable(true);
    video.setContentDescription("Full screen video");
    showPlaybackControls(true);
  }

  private void exitFullscreen() {
    if (!fullscreen) return;
    fullscreen = false;
    revealKey = -1;
    main.removeCallbacks(hidePlaybackControls);
    playbackControls.setVisibility(View.GONE);
    positionStreamNotice(false);
    video.hideController();
    video.setUseController(false);
    video.setFocusableInTouchMode(false);
    video.setFocusable(false);
    root.removeView(playerHome);
    preview.addView(playerHome, 0, new FrameLayout.LayoutParams(-1, -1));
    if (onDemandVideo != null) {
      clearPlaybackSelection();
      demand.setVisibility(View.VISIBLE);
      demand.restoreFocus();
    } else {
      shell.setVisibility(View.VISIBLE);
      focusChannel();
    }
  }

  @Override
  public void onBackPressed() {
    if (movingGroup != null) {
      endReorder(false);
      return;
    }
    if (fullscreen) {
      exitFullscreen();
      return;
    }
    if (demand != null && demand.getVisibility() == View.VISIBLE) {
      demand.goBack();
      return;
    }
    if (!query.isEmpty()) {
      query = "";
      showGroup(activeGroup);
      return;
    }
    if (favoriteButton.hasFocus()) {
      focusChannel();
      return;
    }
    if (channelList.hasFocus() || preview.hasFocus()) {
      focusGroup();
      return;
    }
    if (home.getVisibility() == View.VISIBLE) finish();
    else showHome();
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent event) {
    if (movingGroup != null) {
      int key = event.getKeyCode();
      if (key == KeyEvent.KEYCODE_DPAD_UP
          || key == KeyEvent.KEYCODE_DPAD_DOWN
          || key == KeyEvent.KEYCODE_DPAD_CENTER
          || key == KeyEvent.KEYCODE_ENTER
          || key == KeyEvent.KEYCODE_BACK) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
          if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
            String group = movingGroup;
            library.moveGroups(
                movingGroups, key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1, catalogue.channels);
            rebuildGroups();
            focusGroup(group);
          } else if (key == KeyEvent.KEYCODE_BACK) endReorder(false);
          else endReorder(true);
        }
        return true;
      }
      return true;
    }
    int key = event.getKeyCode();
    if (fullscreen) {
      if (key == revealKey) {
        if (event.getAction() == KeyEvent.ACTION_UP) revealKey = -1;
        return true;
      }
      if (key == KeyEvent.KEYCODE_CHANNEL_UP || key == KeyEvent.KEYCODE_CHANNEL_DOWN) {
        if (event.getAction() == KeyEvent.ACTION_DOWN)
          stepChannel(key == KeyEvent.KEYCODE_CHANNEL_UP ? -1 : 1);
        return true;
      }
      if (key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
          || key == KeyEvent.KEYCODE_MEDIA_PLAY
          || key == KeyEvent.KEYCODE_MEDIA_PAUSE) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && player != null) {
          player.setPlayWhenReady(
              key == KeyEvent.KEYCODE_MEDIA_PLAY
                  || key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && !player.getPlayWhenReady());
          showPlaybackControls(false);
        }
        return true;
      }
      boolean navigation =
          key == KeyEvent.KEYCODE_DPAD_UP
              || key == KeyEvent.KEYCODE_DPAD_DOWN
              || key == KeyEvent.KEYCODE_DPAD_LEFT
              || key == KeyEvent.KEYCODE_DPAD_RIGHT
              || key == KeyEvent.KEYCODE_DPAD_CENTER
              || key == KeyEvent.KEYCODE_ENTER;
      if (navigation && playbackControls.getVisibility() != View.VISIBLE) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) revealKey = key;
        // Android can consume the first key-down when switching out of touch mode.
        // Its key-up must still reveal the bar, without activating its focused button.
        if (event.getAction() == KeyEvent.ACTION_DOWN || event.getAction() == KeyEvent.ACTION_UP)
          showPlaybackControls(true);
        return true;
      }
      if (key == KeyEvent.KEYCODE_MENU || key == KeyEvent.KEYCODE_INFO) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) showPlaybackControls(true);
        return true;
      }
      if (event.getAction() == KeyEvent.ACTION_DOWN) scheduleControlsHide();
    }
    if (!fullscreen) {
      RecyclerView list =
          channelList.hasFocus() ? channelList : groupList.hasFocus() ? groupList : null;
      if (list != null) {
        if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
          if (event.getAction() == KeyEvent.ACTION_DOWN)
            moveListFocus(
                list, key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1, event.getRepeatCount() > 0);
          return true;
        }
        if (key == KeyEvent.KEYCODE_CHANNEL_UP || key == KeyEvent.KEYCODE_CHANNEL_DOWN) {
          if (event.getAction() == KeyEvent.ACTION_DOWN)
            pageList(list, key == KeyEvent.KEYCODE_CHANNEL_UP ? -1 : 1);
          return true;
        }
      }
    }
    return super.dispatchKeyEvent(event);
  }

  @Override
  public boolean onKeyDown(int key, KeyEvent e) {
    if (openingLibrary != null) return super.onKeyDown(key, e);
    if (!fullscreen && key == KeyEvent.KEYCODE_INFO && groupList.hasFocus()) {
      TvDialog dialog = new TvDialog(ui, "Group name", 490);
      dialog.message(groupLabel(pendingGroup == null ? activeGroup : pendingGroup));
      dialog.action("Close", true, null);
      dialog.show();
      return true;
    }
    if (key == KeyEvent.KEYCODE_MENU && shell.getVisibility() == View.VISIBLE) {
      View row = channelList.findFocus();
      int position =
          row == null ? RecyclerView.NO_POSITION : channelList.getChildAdapterPosition(row);
      if (position >= 0 && position < visible.size()) channelOptions(visible.get(position));
      else if (selected != null) channelOptions(selected);
      else settings();
      return true;
    }
    if (key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && player != null) {
      player.setPlayWhenReady(!player.getPlayWhenReady());
      return true;
    }
    return super.onKeyDown(key, e);
  }

  @Override
  protected void onStop() {
    super.onStop();
    stopped = true;
    scheduleCatalogueWarmup(null);
    if (imports != null) imports.unlisten(importsChanged);
    if (managerServer != null) {
      managerServer.stop();
      managerServer = null;
    }
    main.removeCallbacks(hidePlaybackControls);
    if (pendingHistory != null) main.removeCallbacks(pendingHistory);
    if (onDemandVideo != null && player != null) onDemandPosition = player.getCurrentPosition();
    releasePlayer();
    readySince = 0;
  }

  @Override
  protected void onStart() {
    super.onStart();
    stopped = false;
    if (imports != null) {
      imports.listen(importsChanged);
      reconcileImports();
    }
    if (selected != null && player == null) startChannel(selected);
  }

  @Override
  protected void onDestroy() {
    main.removeCallbacksAndMessages(null);
    releasePlayer();
    io.shutdownNow();
    guideIo.shutdownNow();
    if (demand != null) demand.close();
    logos.close();
    super.onDestroy();
  }

  private void persist() {
    try {
      repo.saveState(activePlaylistId, library);
    } catch (Exception e) {
      toast("Changes could not be saved. Please check available storage.");
    }
  }

  private void toggleSelectedFavourite() {
    if (selected == null) return;
    toggleFavourite(selected);
  }

  private void toggleFavourite(Channel c) {
    boolean on = library.toggleFavourite(c.id);
    persist();
    updateProgramme();
    if (fullscreen) refreshPlaybackControls();
    channelAdapter.notifyDataSetChanged();
    groupAdapter.notifyDataSetChanged();
    if (!fullscreen) toast(on ? "Added to Favourites" : "Removed from Favourites");
    if (LibraryState.FAVOURITES.equals(activeGroup)) showGroup(activeGroup);
  }

  private void channelOptions(Channel c) {
    String favourite =
        library.favourites.contains(c.id) ? "Remove from Favourites" : "Add to Favourites";
    TvDialog dialog = new TvDialog(ui, c.name, 440);
    dialog.choices(
        new TvDialog.Choice[] {
          new TvDialog.Choice(favourite, null, "heart"),
          new TvDialog.Choice("Watch full screen", null, "play"),
          new TvDialog.Choice("Retry channel", null, "retry")
        },
        -1,
        which -> {
          if (which == 0) toggleFavourite(c);
          else if (which == 1) {
            if (!isSelected(c)) playChannel(c);
            enterFullscreen();
          } else {
            playChannel(c);
            showChannelHint(c);
          }
        });
    dialog.show();
  }

  private void groupOptions(String group) {
    if (LibraryState.ALL.equals(group) || LibraryState.FAVOURITES.equals(group)) return;
    if (LibraryState.RECENT.equals(group)) {
      TvDialog recent = new TvDialog(ui, "Recently watched", 440);
      recent.menu(
          new String[] {"Clear viewing history"},
          which -> {
            library.recent.clear();
            persist();
            showGroup(activeGroup);
          });
      recent.show();
      return;
    }
    TvDialog dialog = new TvDialog(ui, groupLabel(group), 470);
    dialog.menu(
        new String[] {
          "Reorder groups", "Move multiple groups…", "Rename group", "Hide group",
          "Restore provider order"
        },
        which -> {
          if (which == 0) {
            beginReorder(group);
          } else if (which == 1) {
            selectGroupsToMove(group);
          } else if (which == 2) {
            renameGroup(group);
          } else if (which == 3) {
            library.hidden.add(group);
            persist();
            rebuildGroups();
            showGroup(LibraryState.ALL);
            focusGroup();
            toast("Group hidden. Restore it from Settings.");
          } else {
            library.groupOrder.clear();
            persist();
            rebuildGroups();
            focusGroup();
          }
        });
    dialog.show();
  }

  private void renameGroup(String group) {
    EditText field = TvKeyboard.field(ui, "Group name", groupLabel(group), 0);
    TvDialog dialog = new TvDialog(ui, "Rename group", 440);
    dialog.body(field);
    dialog.action("Cancel", false, null);
    dialog.action(
        "Save",
        true,
        () -> {
          String name = field.getText().toString().trim();
          if (name.isEmpty()) return;
          library.aliases.put(group, name);
          persist();
          rebuildGroups();
          sectionTitle.setText(groupLabel(activeGroup));
        });
    dialog.show(field);
  }

  private void search() {
    EditText input = TvKeyboard.field(ui, "Find a channel", query, 0);
    showPendingGroup.run();
    TvDialog dialog = new TvDialog(ui, "Search " + groupLabel(activeGroup), 470);
    dialog.body(input);
    dialog.action("Cancel", false, null);
    dialog.action("Clear", false, () -> applySearch(""));
    dialog.action("Search", true, () -> applySearch(input.getText().toString()));
    dialog.show(input);
  }

  private void applySearch(String text) {
    query = text;
    showGroup(activeGroup);
    focusChannel();
  }

  private void reconcileImports() {
    if (stopped || isFinishing() || reconcilingImport) return;
    if (busy || movingGroup != null) {
      main.postDelayed(this::reconcileImports, 1000);
      return;
    }
    reconcilingImport = true;
    importsNeedReconcile = false;
    io.execute(
        () -> {
          try {
            Repository.Catalogue latest = repo.cached();
            main.post(
                () -> {
                  reconcilingImport = false;
                  if (stopped || isFinishing()) return;
                  if (busy || movingGroup != null) {
                    main.postDelayed(this::reconcileImports, 1000);
                    return;
                  }
                  try {
                    if (latest != null && !latest.source.id.equals(repo.activeId())) {
                      reconcileImports();
                      return;
                    }
                  } catch (Exception ignored) {
                    return;
                  }
                  if (latest != null
                      && (catalogue == null
                          || !latest.source.id.equals(activePlaylistId)
                          || latest.updated != catalogue.updated)) displayPlaylist(latest);
                  if (importsNeedReconcile) reconcileImports();
                });
          } catch (Exception ignored) {
            main.post(() -> reconcilingImport = false);
          }
        });
  }

  private void showManager() {
    if (imports == null) return;
    try {
      if (managerLibrary == null)
        managerLibrary =
            new ManagerLibrary(
                repo,
                main,
                io,
                new ManagerLibrary.Host() {
                  public String currentId() {
                    return activePlaylistId;
                  }

                  public LibraryState currentState() {
                    return library;
                  }

                  public boolean isBusy() {
                    return busy || movingGroup != null || stopped || isFinishing();
                  }

                  public void busy(boolean value) {
                    busy = value;
                  }

                  public void display(Repository.Catalogue c) {
                    displayPlaylist(c);
                  }

                  public void groupsChanged() {
                    rebuildGroups();
                    showGroup(groups.contains(activeGroup) ? activeGroup : LibraryState.ALL);
                    updateProgramme();
                  }
                },
                imports);
      if (managerServer == null) {
        managerServer = new ManagerServer(getApplicationContext(), managerLibrary, 8097);
        managerServer.start(8000, true);
      }
      LinearLayout panel = ui.column();
      ui.pad(panel, 4, 3);
      TextView intro = ui.text("Open this address on a computer on the same network.", 15, Ui.TEXT);
      panel.addView(intro);
      TextView address = ui.title(managerServer.address(), 22);
      address.setContentDescription("Manager address");
      address.setTextIsSelectable(true);
      address.setPadding(0, ui.dp(18), 0, ui.dp(22));
      panel.addView(address);
      TextView caption = ui.text("Pairing code", 13, Ui.MUTED);
      panel.addView(caption);
      TextView code = ui.title(managerServer.pairingCode(), 38);
      code.setContentDescription("Pairing code");
      code.setLetterSpacing(.18f);
      code.setPadding(0, ui.dp(8), 0, ui.dp(20));
      panel.addView(code);
      panel.addView(
          ui.text(
              "Keep Atlas TV open while managing playlists. Stop sharing when you’re finished.",
              12,
              Ui.MUTED));
      TvDialog dialog = new TvDialog(ui, "Manage from computer", 494);
      dialog.scrollBody(panel);
      dialog.button(
          "Stop sharing",
          false,
          v -> {
            if (managerServer != null) managerServer.stop();
            managerServer = null;
            dialog.window.dismiss();
            toast("Computer access stopped.");
          });
      dialog.show(dialog.action("Keep sharing", true, null));
    } catch (Exception error) {
      if (managerServer != null) {
        managerServer.stop();
        managerServer = null;
      }
      toast("Couldn’t start the manager. Check the TV’s network connection.");
    }
  }

  private void addPlaylist() {
    TvDialog dialog = new TvDialog(ui, "Add playlist", 460);
    dialog.choices(
        new TvDialog.Choice[] {
          new TvDialog.Choice("Enter on TV", "Type an M3U URL or Xtream login.", "keyboard"),
          new TvDialog.Choice(
              "Add from computer", "Enter your playlist in the browser manager.", "tv")
        },
        -1,
        which -> {
          if (which == 0) setup(null);
          else showManager();
        });
    dialog.action("Cancel", false, null);
    dialog.show();
  }

  private void playlistPicker() {
    if (imports == null) return;
    try {
      List<Repository.Playlist> playlists = repo.playlists();
      String[] labels = new String[playlists.size()];
      int checked = -1;
      for (int i = 0; i < playlists.size(); i++) {
        Repository.Playlist p = playlists.get(i);
        labels[i] = p.source.label + "  ·  " + p.count + " channels";
        if (p.source.id.equals(activePlaylistId)) checked = i;
      }
      TvDialog dialog = new TvDialog(ui, "Your playlists", 530);
      if (labels.length == 0) {
        dialog.message("Add a playlist to start watching.");
      } else {
        dialog.choices(
            TvDialog.plainChoices(labels), checked, which -> switchPlaylist(playlists.get(which).source.id));
      }
      dialog.action("Close", false, null);
      dialog.action("Playlist options", false, this::playlistOptions);
      Button add = dialog.action("Add playlist", true, this::addPlaylist);
      dialog.show(labels.length == 0 ? add : null);
    } catch (Exception e) {
      toast("Couldn’t read saved playlists.");
    }
  }

  private void switchPlaylist(String id) {
    if (busy) {
      toast("Wait for the current playlist update to finish.");
      return;
    }
    busy = true;
    footer.setText("Opening playlist…");
    io.execute(
        () -> {
          try {
            Repository.Catalogue c = repo.cached(id);
            main.post(
                () -> {
                  try {
                    repo.activate(id);
                    displayPlaylist(c);
                    busy = false;
                  } catch (Exception error) {
                    busy = false;
                    toast("Couldn’t open this playlist.");
                  }
                });
          } catch (Exception error) {
            main.post(
                () -> {
                  busy = false;
                  toast("Couldn’t open this playlist. Try refreshing it.");
                });
          }
        });
  }

  private void playlistOptions() {
    TvDialog options = new TvDialog(ui, "Playlist options", 458);
    if (catalogue == null) {
      options.choices(
          new TvDialog.Choice[] {
            new TvDialog.Choice("Add playlist", null, "add"),
            new TvDialog.Choice("Manage from computer", null, "tv")
          },
          -1,
          which -> {
            if (which == 0) addPlaylist();
            else showManager();
          });
    } else {
      options.choices(
          new TvDialog.Choice[] {
            new TvDialog.Choice("Edit current playlist", null, "keyboard"),
            new TvDialog.Choice("Refresh channels and guide", null, "retry"),
            new TvDialog.Choice("Manage from computer", null, "tv")
          },
          -1,
          which -> {
            if (which == 2) showManager();
            else if (catalogue != null) {
              if (which == 0) setup(catalogue.source);
              else loadSource(catalogue.source);
            }
          });
    }
    options.show();
  }

  private void settings() {
    TvDialog dialog = new TvDialog(ui, "Settings", 458);
    dialog.menu(
        new String[] {
          "Show hidden groups", "Playback tracks and subtitles",
          "Clear viewing history", "Explore demo library"
        },
        which -> {
          switch (which) {
            case 0 -> {
              library.hidden.clear();
              persist();
              rebuildGroups();
              toast("All groups are visible.");
            }
            case 1 -> tracks();
            case 2 -> {
              library.recent.clear();
              persist();
              if (LibraryState.RECENT.equals(activeGroup)) showGroup(activeGroup);
              toast("Viewing history cleared.");
            }
            case 3 -> loadSource(demoSource());
          }
        });
    dialog.show();
  }

  private void tracks() {
    if (player == null) {
      toast("Start a channel first.");
      return;
    }
    TvDialog dialog = new TvDialog(ui, "Playback tracks", 440);
    dialog.choices(
        new TvDialog.Choice[] {
          new TvDialog.Choice("Audio language", null, "audio"),
          new TvDialog.Choice("Subtitles", null, "captions")
        },
        -1,
        which -> chooseTrack(which == 0 ? C.TRACK_TYPE_AUDIO : C.TRACK_TYPE_TEXT));
    dialog.show();
  }

  private RadioButton sourceMode(String title) {
    RadioButton option = new RadioButton(this);
    option.setId(View.generateViewId());
    option.setText(title);
    option.setTextSize(15);
    option.setButtonDrawable((android.graphics.drawable.Drawable) null);
    option.setBackgroundTintList(null);
    option.setGravity(Gravity.CENTER);
    option.setMinHeight(ui.dp(48));
    ui.pad(option, 10, 6);
    android.graphics.drawable.StateListDrawable states =
        new android.graphics.drawable.StateListDrawable();
    states.addState(
        new int[] {android.R.attr.state_pressed}, TvDialog.outlined(ui, 0xff414e65, Ui.ACCENT, 11));
    states.addState(
        new int[] {android.R.attr.state_focused, android.R.attr.state_checked},
        TvDialog.outlined(ui, 0xff39465c, Ui.ACCENT, 11));
    states.addState(
        new int[] {android.R.attr.state_focused}, TvDialog.outlined(ui, Ui.RAISED, Ui.ACCENT, 11));
    states.addState(new int[] {android.R.attr.state_checked}, ui.background(0xff39465c, 11));
    states.addState(new int[0], ui.background(0xff151820, 11));
    option.setBackground(states);
    option.setTextColor(Ui.TEXT);
    return option;
  }

  private TextView sourceField(LinearLayout form, String name, EditText field) {
    LinearLayout block = ui.column();
    TextView label = ui.text(name, 13, Ui.ACCENT);
    label.setLabelFor(field.getId());
    label.setPadding(ui.dp(2), 0, 0, ui.dp(3));
    block.addView(label);
    block.addView(field, new LinearLayout.LayoutParams(-1, -2));
    LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
    size.topMargin = ui.dp(8);
    if (form.getOrientation() == LinearLayout.HORIZONTAL) {
      size.width = 0;
      size.weight = 1;
      if (form.getChildCount() != 0) size.setMarginStart(ui.dp(8));
    }
    form.addView(block, size);
    return label;
  }

  private void setup(Repository.Source existing) {
    Repository.Source src =
        existing == null || "demo".equals(existing.type) ? new Repository.Source() : existing;
    TvDialog dialog = new TvDialog(ui, "Connect your television", 548);
    LinearLayout form = ui.column();
    ui.pad(form, 4, 2);
    RadioGroup mode = new RadioGroup(this);
    mode.setOrientation(LinearLayout.HORIZONTAL);
    RadioButton m3u = sourceMode("M3U playlist");
    RadioButton xc = sourceMode("Xtream login");
    mode.addView(m3u, new RadioGroup.LayoutParams(0, -2, 1));
    RadioGroup.LayoutParams xtreamSize = new RadioGroup.LayoutParams(0, -2, 1);
    xtreamSize.setMarginStart(ui.dp(8));
    mode.addView(xc, xtreamSize);
    form.addView(mode, new LinearLayout.LayoutParams(-1, -2));
    mode.check("xtream".equals(src.type) ? xc.getId() : m3u.getId());
    EditText label = TvKeyboard.field(ui, "Playlist name", src.label, 0);
    EditText endpoint =
        TvKeyboard.field(ui, "M3U playlist URL", src.endpoint, InputType.TYPE_TEXT_VARIATION_URI);
    EditText user = TvKeyboard.field(ui, "Username", src.username, 0);
    EditText password =
        TvKeyboard.field(ui, "Password", src.password, InputType.TYPE_TEXT_VARIATION_PASSWORD);
    EditText epg =
        TvKeyboard.field(ui, "XMLTV guide URL", src.epg, InputType.TYPE_TEXT_VARIATION_URI);
    label.setHint("My television");
    user.setHint("Provider username");
    password.setHint("Provider password");
    epg.setHint("https://");
    sourceField(form, "Playlist name", label);
    TextView sourceLabel = sourceField(form, "M3U playlist URL", endpoint);
    LinearLayout credentials = ui.row();
    credentials.setGravity(Gravity.TOP);
    credentials.setBaselineAligned(false);
    sourceField(credentials, "Username", user);
    sourceField(credentials, "Password", password);
    form.addView(credentials, new LinearLayout.LayoutParams(-1, -2));
    sourceField(form, "XMLTV guide URL (optional)", epg);
    TextView error = ui.text("", 13, 0xffffb4ac);
    error.setPadding(ui.dp(2), ui.dp(6), 0, 0);
    error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    Runnable update =
        () -> {
          boolean isXc = mode.getCheckedRadioButtonId() == xc.getId();
          credentials.setVisibility(isXc ? View.VISIBLE : View.GONE);
          String name = isXc ? "Server URL" : "M3U playlist URL";
          sourceLabel.setText(name);
          endpoint.setTag(name);
          endpoint.setHint(isXc ? "https://your-provider:port" : "https://");
          error.setVisibility(View.GONE);
        };
    mode.setOnCheckedChangeListener((group, id) -> update.run());
    update.run();
    TextView note =
        ui.text("Atlas TV encrypts your credentials and keeps them on this device.", 13, Ui.MUTED);
    note.setPadding(0, ui.dp(8), 0, 0);
    form.addView(note);
    dialog.scrollBody(form);
    dialog.action("Cancel", false, null);
    dialog.button(
        "Connect",
        true,
        v -> {
          Repository.Source next = new Repository.Source();
          next.type = mode.getCheckedRadioButtonId() == xc.getId() ? "xtream" : "m3u";
          if (existing != null && !"demo".equals(existing.type)) next.id = existing.id;
          next.label = label.getText().toString().trim();
          next.endpoint = endpoint.getText().toString().trim();
          next.username = user.getText().toString().trim();
          next.password = password.getText().toString();
          next.epg = epg.getText().toString().trim();
          if (!PlaylistParser.isHttp(next.endpoint)) {
            sourceError(error, endpoint, "Enter a source URL starting with http:// or https://.");
            return;
          }
          if (!next.epg.isEmpty() && !PlaylistParser.isHttp(next.epg)) {
            sourceError(error, epg, "Enter a guide URL starting with http:// or https://.");
            return;
          }
          if ("xtream".equals(next.type) && (next.username.isEmpty() || next.password.isEmpty())) {
            sourceError(error, next.username.isEmpty() ? user : password,
                "Enter the provider username and password.");
            return;
          }
          if (next.label.isEmpty()) next.label = "My television";
          dialog.window.dismiss();
          loadSource(next);
        });
    dialog.show("xtream".equals(src.type) ? xc : m3u);
  }

  private void sourceError(TextView error, EditText field, String message) {
    if (error.getParent() instanceof ViewGroup parent) parent.removeView(error);
    ((ViewGroup) field.getParent()).addView(error);
    error.setText(message);
    error.setVisibility(View.VISIBLE);
    field.requestFocus();
  }

  private void clearPlaybackSelection() {
    releasePlayer();
    if (pendingHistory != null) main.removeCallbacks(pendingHistory);
    selected = null;
    detailsChannel = null;
    onDemandVideo = null;
    onDemandPosition = 0;
    playingId = "";
    readySince = 0;
    updatePreview();
    channelLabel.setVisibility(View.GONE);
    programmeMeta.setVisibility(View.GONE);
    programmeTitle.setText("Choose a channel");
    programmeDescription.setText("Press OK to preview, then press OK again for full screen.");
    nextProgramme.setText("");
    progress.setVisibility(View.GONE);
    favoriteButton.setVisibility(View.GONE);
  }

  private void displayPlaylist(Repository.Catalogue c) {
    if (fullscreen) exitFullscreen();
    if (movingGroup != null) endReorder(false);
    clearPlaybackSelection();
    boolean wasBrowsingOnDemand = demand != null && demand.getVisibility() == View.VISIBLE;
    query = "";
    activeGroup = LibraryState.ALL;

    if (c != null) {
      useCatalogue(c, repo.state(c.source.id));
    } else {
      catalogue = null;
      activePlaylistId = "";
      library = new LibraryState();
      guide.clear();
      generation++;
      playlistTitle("Add a playlist");
      rebuildGroups();
      showGroup(LibraryState.ALL);
      footer.setText("Add a playlist from Playlists or your computer.");
      home.setPlaylist(null);
    }
    if (wasBrowsingOnDemand || (c == null && !busy && shell.getVisibility() == View.VISIBLE))
      showHome();
    else if (home.getVisibility() == View.VISIBLE) home.focusDefault(c != null);
  }

  private void loadSource(Repository.Source s) {
    if (imports == null) return;
    if (imports.pending(s.type.equals("demo") ? "demo" : s.id)) {
      toast("This playlist is importing from your computer. You can keep browsing.");
      return;
    }
    if (busy) {
      toast("A library update is already running.");
      return;
    }
    busy = true;
    footer.setText("Refreshing playlist…");
    io.execute(
        () -> {
          try {
            Repository.Catalogue c = repo.importSource(s);
            main.post(
                () -> {
                  busy = false;
                  if (isFinishing()) return;
                  displayPlaylist(c);
                  toast("Library ready: " + c.channels.size() + " channels.");
                });
          } catch (Exception e) {
            main.post(
                () -> {
                  busy = false;
                  if (isFinishing()) return;
                  footer.setText("Update failed. Previous playlist kept.");
                  TvDialog dialog = new TvDialog(ui, "Couldn’t load this source", 490);
                  dialog.message(safeError(e));
                  dialog.action("Close", false, null);
                  dialog.show(dialog.action("Edit source", true, () -> setup(s)));
                });
          }
        });
  }

  private String safeError(Exception e) {
    if (e instanceof java.net.UnknownHostException)
      return "The provider address could not be resolved. Check the address, DNS and VPN.";
    if (e instanceof java.net.SocketTimeoutException)
      return "The provider took too long to respond. Check your connection and try again.";
    if (e instanceof javax.net.ssl.SSLException)
      return "The provider’s secure connection could not be verified.";
    String m = e.getMessage();
    if (e instanceof java.io.IOException
        && m != null
        && !m.contains("://")
        && !m.contains("username=")
        && !m.contains("password=")) return m;
    return "Check the source address, login details, internet connection and VPN, then try again.";
  }

  private void toast(String s) {
    Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
  }

  private final class RowHolder extends RecyclerView.ViewHolder {
    final LinearLayout row, labels;
    final GradientDrawable background = ui.background(Color.TRANSPARENT, 10);
    final TextView name, detail, badge;
    final Ui.Symbol symbol;
    final ImageView logo;

    RowHolder(boolean channel) {
      super(ui.row());
      row = (LinearLayout) itemView;
      row.setFocusable(true);
      row.setClickable(true);
      row.setBackground(background);
      row.setId(View.generateViewId());
      row.setPadding(ui.dp(12), ui.dp(10), ui.dp(10), ui.dp(10));
      RecyclerView.LayoutParams p = new RecyclerView.LayoutParams(-1, ui.dp(channel ? 58 : 43));
      p.bottomMargin = ui.dp(channel ? 5 : 3);
      row.setLayoutParams(p);
      symbol = new Ui.Symbol(MainActivity.this, "tv");
      FrameLayout mark = new FrameLayout(MainActivity.this);
      row.addView(
          mark, new LinearLayout.LayoutParams(ui.dp(channel ? 28 : 17), ui.dp(channel ? 28 : 17)));
      FrameLayout.LayoutParams sp =
          new FrameLayout.LayoutParams(ui.dp(17), ui.dp(17), Gravity.CENTER);
      mark.addView(symbol, sp);
      logo = new ImageView(MainActivity.this);
      logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
      mark.addView(logo, new FrameLayout.LayoutParams(-1, -1));
      labels = ui.column();
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
      lp.leftMargin = ui.dp(11);
      row.addView(labels, lp);
      name = ui.text("", channel ? 13 : 12, Ui.TEXT);
      name.setSingleLine();
      name.setEllipsize(TextUtils.TruncateAt.END);
      labels.addView(name);
      detail = ui.text("", 10, Ui.MUTED);
      detail.setSingleLine();
      detail.setEllipsize(TextUtils.TruncateAt.END);
      if (channel) {
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(-1, -2);
        dp.topMargin = ui.dp(4);
        labels.addView(detail, dp);
      }
      badge = ui.text("", 10, Ui.MUTED);
      row.addView(badge);
    }

    void style(boolean selected) {
      boolean focus = row.hasFocus();
      background.setColor(focus ? Ui.TEXT : selected ? Ui.RAISED : Color.TRANSPARENT);
      name.setTextColor(focus ? Ui.BG : Ui.TEXT);
      detail.setTextColor(focus ? Color.rgb(86, 88, 100) : Ui.MUTED);
      badge.setTextColor(focus ? Ui.BG : Ui.MUTED);
      symbol.color = focus ? Ui.BG : selected ? Ui.ACCENT : Ui.MUTED;
      symbol.invalidate();
      row.setActivated(selected);
    }
  }

  private static long rowId(String key) {
    // Stable IDs only identify recycled rows. FNV-1a avoids hashing and formatting on every bind.
    long hash = 0xcbf29ce484222325L;
    for (int i = 0; i < key.length(); i++) hash = (hash ^ key.charAt(i)) * 0x100000001b3L;
    return hash;
  }

  private final class GroupAdapter extends RecyclerView.Adapter<RowHolder> {
    GroupAdapter() {
      setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
      return rowId(groups.get(position));
    }

    @Override
    public RowHolder onCreateViewHolder(ViewGroup p, int type) {
      return new RowHolder(false);
    }

    @Override
    public void onBindViewHolder(RowHolder h, int position) {
      String g = groups.get(position);
      h.name.setText(groupLabel(g));
      h.row.setContentDescription(groupLabel(g) + " group");
      h.symbol.kind =
          LibraryState.FAVOURITES.equals(g)
              ? "star"
              : LibraryState.RECENT.equals(g)
                  ? "clock"
                  : LibraryState.ALL.equals(g) ? "tv" : "group";
      if (movingGroup != null && movingGroups.contains(g)) h.symbol.kind = "check";
      h.badge.setText("");
      h.style(movingGroup == null ? g.equals(activeGroup) : movingGroups.contains(g));
      h.row.setOnFocusChangeListener(
          (v, f) -> {
            h.style(movingGroup == null ? g.equals(activeGroup) : movingGroups.contains(g));
            if (f) {
              if (!busy && movingGroup == null)
                footer.setText("OK  Channels  ·  Hold OK  Options  ·  Info  Name");
              if (movingGroup == null) {
                queueGroup(g);
                if (selected != null) inspectChannel(selected);
              }
            }
          });
      h.row.setOnClickListener(
          v -> {
            if (movingGroup != null) {
              endReorder(true);
              return;
            }
            showGroup(g);
            focusChannel();
          });
      h.row.setOnLongClickListener(
          v -> {
            groupOptions(g);
            return true;
          });
      h.row.setOnKeyListener(
          (v, key, e) -> {
            if (key == KeyEvent.KEYCODE_DPAD_RIGHT && e.getAction() == KeyEvent.ACTION_DOWN) {
              showGroup(g);
              focusChannel();
              return true;
            }
            return false;
          });
    }

    @Override
    public int getItemCount() {
      return groups.size();
    }
  }

  private final class ChannelAdapter extends RecyclerView.Adapter<RowHolder> {
    ChannelAdapter() {
      setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
      return rowId(visible.get(position).id);
    }

    @Override
    public RowHolder onCreateViewHolder(ViewGroup p, int type) {
      return new RowHolder(true);
    }

    @Override
    public void onBindViewHolder(RowHolder h, int position) {
      Channel c = visible.get(position);
      h.name.setText(c.name);
      logos.bind(h.logo, c.logo);
      Programme p = current(c);
      h.detail.setText(p == null ? library.label(c.group) : p.title);
      h.badge.setText(library.favourites.contains(c.id) ? "★" : "");
      h.symbol.kind = "tv";
      h.row.setContentDescription(
          c.name + (library.favourites.contains(c.id) ? ", favourite" : ""));
      h.style(selected != null && selected.id.equals(c.id));
      h.row.setOnFocusChangeListener(
          (v, f) -> {
            h.style(selected != null && selected.id.equals(c.id));
            if (f) {
              inspectChannel(c);
              showChannelHint(c);
            }
          });
      h.row.setOnClickListener(
          v -> {
            if (isSelected(c)) enterFullscreen();
            else {
              playChannel(c);
              showChannelHint(c);
            }
          });
      h.row.setOnLongClickListener(
          v -> {
            channelOptions(c);
            return true;
          });
      h.row.setOnKeyListener(
          (v, key, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (key == KeyEvent.KEYCODE_DPAD_LEFT) {
              focusGroup();
              return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_RIGHT) {
              if (preview.isFocusable()) preview.requestFocus();
              else favoriteButton.requestFocus();
              return true;
            }
            return false;
          });
    }

    @Override
    public int getItemCount() {
      return visible.size();
    }
  }
}
