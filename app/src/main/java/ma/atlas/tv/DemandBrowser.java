package ma.atlas.tv;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

final class DemandBrowser extends FrameLayout {
  record Video(String title, String subtitle, String url) {}

  private final Ui ui;
  private final DemandCatalogueCache catalogues;
  private final Runnable home, addPlaylist;
  private final Consumer<Video> play;
  private final ExecutorService network = Executors.newFixedThreadPool(2);
  private Future<?> request;
  private int requestId;
  private Repository.Source source;
  private OnDemand.Section section;
  private OnDemand.Title show;
  private List<OnDemand.Title> titles = Collections.emptyList();
  private List<OnDemand.Episode> episodes = Collections.emptyList();
  private String query = "", category, season;
  private List<OnDemand.Episode> rows = Collections.emptyList();
  private OnDemand.Title previouslyFocused;
  private final TextView heading, filter, search, stateText;
  private final View back;
  private final TextView stateAction;
  private final ProgressBar spinner;
  private final DemandBackdrop backdrop;
  private final RecyclerView list;
  private final DemandShelves shelves;
  private final View spotlight, episodePanel;
  private final TextView heroTitle, heroMeta, heroSummary, heroAction;
  private OnDemand.Episode focusedEpisode;
  private final RowAdapter adapter = new RowAdapter();

  DemandBrowser(
      Context context,
      LogoLoader artwork,
      Runnable home,
      Runnable addPlaylist,
      Consumer<Video> play) {
    super(context);
    ui = new Ui(context);
    catalogues = DemandCatalogueCache.shared(context);
    this.home = home;
    this.addPlaylist = addPlaylist;
    this.play = play;
    setBackgroundColor(DemandBackdrop.CANVAS);
    int screenHeight = context.getResources().getConfiguration().screenHeightDp;
    backdrop = new DemandBackdrop(context, artwork);
    addView(
        backdrop, new LayoutParams(-1, ui.dp(Math.min(500, Math.max(320, screenHeight * .76f)))));

    LinearLayout layout = ui.column();
    layout.setPadding(ui.dp(32), ui.dp(10), ui.dp(32), 0);
    addView(layout, new LayoutParams(-1, -1));
    LinearLayout header = ui.row();
    layout.addView(header, new LinearLayout.LayoutParams(-1, ui.dp(56)));
    back = ui.iconButton("back", "Back", this::goBack, (v, focused) -> {});
    header.addView(back, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
    heading = ui.title("", 22);
    heading.setSingleLine(true);
    heading.setEllipsize(TextUtils.TruncateAt.END);
    androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
    LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(0, -2, 1);
    headingParams.leftMargin = ui.dp(9);
    header.addView(heading, headingParams);
    filter = pill("All categories", false, this::chooseFilter);
    filter.setSingleLine(true);
    filter.setMinHeight(ui.dp(48));
    search = pill("Search", false, this::search);
    header.addView(filter, new LinearLayout.LayoutParams(-2, -2));
    LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-2, -2);
    searchParams.leftMargin = ui.dp(8);
    header.addView(search, searchParams);

    FrameLayout body = new FrameLayout(context);
    layout.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout library = ui.column();
    body.addView(library, new LayoutParams(-1, -1));
    LinearLayout hero = ui.column();
    hero.setGravity(Gravity.CENTER_VERTICAL);
    hero.setMinimumHeight(ui.dp(Math.min(225, Math.max(174, screenHeight * .365f))));
    hero.setPadding(0, ui.dp(9), 0, ui.dp(13));
    int textWidth =
        Math.min(510, Math.round(context.getResources().getConfiguration().screenWidthDp * .52f));
    library.addView(hero, new LinearLayout.LayoutParams(ui.dp(textWidth), -2));
    spotlight = hero;
    heroTitle = ui.title("", 42);
    heroTitle.setMaxLines(2);
    heroTitle.setEllipsize(TextUtils.TruncateAt.END);
    hero.addView(heroTitle, new LinearLayout.LayoutParams(-1, -2));
    heroMeta = ui.text("", 14, Ui.ACCENT);
    heroMeta.setSingleLine(true);
    heroMeta.setEllipsize(TextUtils.TruncateAt.END);
    addDetail(hero, heroMeta, 7);
    heroSummary = ui.text("", 15, DemandBackdrop.SECONDARY_TEXT);
    heroSummary.setEllipsize(TextUtils.TruncateAt.END);
    heroSummary.setMaxLines(2);
    heroSummary.setLineSpacing(ui.dp(2), 1);
    addDetail(hero, heroSummary, 8);
    heroAction =
        pill(
            "Play",
            true,
            () -> {
              if (previouslyFocused != null) selectTitle(previouslyFocused);
            });
    addDetail(hero, heroAction, 13);

    shelves = new DemandShelves(context, artwork, this::spotlight, this::selectTitle);
    library.addView(shelves, new LinearLayout.LayoutParams(-1, 0, 1));

    LinearLayout episodeColumn = ui.column();
    episodePanel = episodeColumn;
    library.addView(episodeColumn, new LinearLayout.LayoutParams(-1, 0, 1));
    TextView episodeHeading = ui.title("Episodes", 20);
    androidx.core.view.ViewCompat.setAccessibilityHeading(episodeHeading, true);
    episodeColumn.addView(episodeHeading, new LinearLayout.LayoutParams(-1, -2));
    list = new RecyclerView(context);
    list.setLayoutManager(new LinearLayoutManager(context));
    list.setItemAnimator(null);
    list.setAdapter(adapter);
    list.setClipToPadding(false);
    list.setPadding(0, ui.dp(9), 0, ui.dp(17));
    LinearLayout.LayoutParams episodeSize =
        new LinearLayout.LayoutParams(
            ui.dp(
                Math.min(
                    570,
                    Math.round(context.getResources().getConfiguration().screenWidthDp * .68f))),
            0,
            1);
    episodeColumn.addView(list, episodeSize);

    LinearLayout state = ui.column();
    state.setGravity(Gravity.CENTER);
    body.addView(state, new LayoutParams(-1, -1));
    spinner = new ProgressBar(context);
    state.addView(spinner, new LinearLayout.LayoutParams(ui.dp(26), ui.dp(26)));
    stateText = ui.title("", 19);
    stateText.setGravity(Gravity.CENTER);
    stateText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    addDetail(state, stateText, 14);
    stateAction = ui.button("", () -> {});
    addDetail(state, stateAction, 15);
  }

  void open(Repository.Source source, OnDemand.Section section) {
    cancelRequest();
    this.source = source;
    this.section = section;
    previouslyFocused = null;
    focusedEpisode = null;
    show = null;
    query = "";
    category = null;
    season = null;
    titles = Collections.emptyList();
    episodes = Collections.emptyList();
    heading.setText(section.label);
    setVisibility(VISIBLE);
    if (source == null) {
      state(
          "Add a playlist to browse " + section.label.toLowerCase(Locale.ROOT) + ".",
          false,
          "Add playlist",
          addPlaylist);
    } else if (!OnDemand.supported(source)) {
      state(
          "This section requires an Xtream playlist with on-demand content.",
          false,
          "Add playlist",
          addPlaylist);
    } else {
      loadTitles();
    }
  }

  void clear() {
    cancelRequest();
    backdrop.show(null);
    rows = Collections.emptyList();
    titles = Collections.emptyList();
    episodes = Collections.emptyList();
    previouslyFocused = null;
    focusedEpisode = null;
    show = null;
    source = null;
    setVisibility(GONE);
    shelves.showTitles(Collections.emptyList(), null);
    adapter.notifyDataSetChanged();
  }

  void close() {
    clear();
    network.shutdownNow();
  }

  void goBack() {
    if (show == null) {
      home.run();
    } else {
      cancelRequest();
      show = null;
      focusedEpisode = null;
      episodes = Collections.emptyList();
      render(0);
    }
  }

  private void addDetail(LinearLayout column, View view, int top) {
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
    params.topMargin = ui.dp(top);
    column.addView(view, params);
  }

  private void loadTitles() {
    Repository.Source current = source;
    OnDemand.Section target = section;
    load(
        "Loading " + target.label.toLowerCase(Locale.ROOT) + "…",
        () -> catalogues.load(current, target),
        result -> {
          titles = result;
          render(0);
        },
        this::loadTitles);
  }

  private void loadEpisodes() {
    Repository.Source current = source;
    OnDemand.Title title = show;
    heading.setText(title.name());
    load(
        "Loading episodes…",
        () -> OnDemand.episodes(current, title),
        result -> {
          episodes = result;
          season = episodes.isEmpty() ? null : episodes.get(0).season();
          render(0);
        },
        this::loadEpisodes);
  }

  private <T> void load(String message, Callable<T> work, Consumer<T> done, Runnable retry) {
    cancelRequest();
    int id = requestId;
    state(message, true, null, null);
    request =
        network.submit(
            () -> {
              try {
                T result = work.call();
                post(
                    () -> {
                      if (requestId == id) done.accept(result);
                    });
              } catch (Exception error) {
                String failure =
                    error instanceof OnDemand.CatalogueTooLargeException
                        ? "The provider’s catalogue exceeds Atlas TV’s size limit."
                        : "Couldn’t load this catalogue. Check your connection or playlist.";
                post(
                    () -> {
                      if (requestId == id) state(failure, false, "Try again", retry);
                    });
              }
            });
  }

  private void cancelRequest() {
    requestId++;
    if (request != null) {
      request.cancel(true);
      request = null;
    }
  }

  private void state(String message, boolean loading, String action, Runnable click) {
    rows = Collections.emptyList();
    adapter.notifyDataSetChanged();
    shelves.setVisibility(GONE);
    spotlight.setVisibility(GONE);
    episodePanel.setVisibility(GONE);
    backdrop.show(null);
    filter.setVisibility(GONE);
    search.setVisibility(GONE);
    showState(message, loading, action, click);
  }

  private void showState(String message, boolean loading, String action, Runnable click) {
    spinner.setVisibility(loading ? VISIBLE : GONE);
    stateText.setText(message);
    stateText.setVisibility(VISIBLE);
    stateAction.setVisibility(action == null ? GONE : VISIBLE);
    if (action == null) {
      back.requestFocus();
    } else {
      stateAction.setText(action);
      stateAction.setOnClickListener(v -> click.run());
      stateAction.requestFocus();
    }
  }

  private void render(int position) {
    heading.setText(section.label);
    boolean hasData = !(show == null ? titles : episodes).isEmpty();
    filter.setVisibility(hasData ? VISIBLE : GONE);
    search.setVisibility(show == null && hasData ? VISIBLE : GONE);
    filter.setText(
        show == null
            ? (category == null ? "All categories" : category)
            : (season == null ? "All seasons" : OnDemand.seasonLabel(season)));
    filter.setMaxWidth(ui.dp(200));
    filter.setEllipsize(TextUtils.TruncateAt.END);
    search.setText(query.isEmpty() ? "Search" : "Edit search");
    List<OnDemand.Title> visibleTitles = show == null ? matchingTitles() : Collections.emptyList();
    if (show == null) {
      rows = Collections.emptyList();
    } else if (season == null) {
      rows = episodes;
    } else {
      rows = new ArrayList<>();
      for (OnDemand.Episode episode : episodes)
        if (season.equals(episode.season())) rows.add(episode);
    }
    adapter.notifyDataSetChanged();
    boolean empty = show == null ? visibleTitles.isEmpty() : rows.isEmpty();
    boolean episodeList = !empty && show != null;
    episodePanel.setVisibility(episodeList ? VISIBLE : GONE);
    shelves.setVisibility(!empty && show == null ? VISIBLE : GONE);
    spotlight.setVisibility(empty ? GONE : VISIBLE);
    heroAction.setVisibility(show == null ? VISIBLE : GONE);
    heroAction.setText(section == OnDemand.Section.MOVIES ? "Play" : "View episodes");
    spinner.setVisibility(GONE);
    stateAction.setVisibility(GONE);
    stateText.setVisibility(GONE);
    if (empty) {
      backdrop.show(null);
      if (hasData) {
        showState(
            "No matching titles.",
            false,
            "Clear filters",
            () -> {
              category = null;
              query = "";
              render(0);
            });
      } else {
        showState(
            show == null
                ? "This playlist has no " + section.label.toLowerCase(Locale.ROOT) + "."
                : "No episodes are available.",
            false,
            null,
            null);
      }
    } else if (show == null) {
      shelves.showTitles(visibleTitles, previouslyFocused);
    } else {
      int index = Math.min(position, rows.size() - 1);
      list.scrollToPosition(index);
      bindHero(show);
      androidx.core.view.OneShotPreDrawListener.add(
          list,
          () -> {
            if (!isShown() || index >= rows.size()) return;
            RecyclerView.ViewHolder row = list.findViewHolderForAdapterPosition(index);
            if (row != null) row.itemView.requestFocus();
          });
    }
  }

  private List<OnDemand.Title> matchingTitles() {
    if (category == null && query.isEmpty()) return titles;
    String term = query.toLowerCase(Locale.ROOT);
    List<OnDemand.Title> matching = new ArrayList<>();
    for (OnDemand.Title title : titles)
      if ((category == null || category.equals(title.category()))
          && (term.isEmpty() || title.name().toLowerCase(Locale.ROOT).contains(term)))
        matching.add(title);
    return matching;
  }

  private void chooseFilter() {
    List<String> values = new ArrayList<>();
    if (show == null) {
      Set<String> names = new LinkedHashSet<>();
      for (OnDemand.Title title : titles)
        if (!title.category().isEmpty()) names.add(title.category());
      values.addAll(names);
    } else {
      Set<String> seasons = new LinkedHashSet<>();
      for (OnDemand.Episode episode : episodes) seasons.add(episode.season());
      values.addAll(seasons);
    }
    String[] labels = new String[values.size() + 1];
    labels[0] = show == null ? "All categories" : "All seasons";
    for (int i = 0; i < values.size(); i++)
      labels[i + 1] = show == null ? values.get(i) : OnDemand.seasonLabel(values.get(i));
    TvDialog dialog = new TvDialog(ui, show == null ? "Categories" : "Seasons", 470);
    dialog.choices(
        TvDialog.plainChoices(labels),
        values.indexOf(show == null ? category : season) + 1,
        item -> {
          String selected = item == 0 ? null : values.get(item - 1);
          if (show == null) category = selected;
          else {
            season = selected;
            focusedEpisode = null;
          }
          render(0);
        });
    dialog.action("Cancel", false, null);
    dialog.show();
  }

  private void search() {
    EditText field = TvKeyboard.field(ui, "Title", query, 0);
    TvDialog dialog = new TvDialog(ui, "Search " + section.label, 470);
    dialog.body(field);
    dialog.action("Cancel", false, null);
    dialog.action(
        "Clear",
        false,
        () -> {
          query = "";
          render(0);
        });
    dialog.action(
        "Search",
        true,
        () -> {
          query = field.getText().toString().trim();
          render(0);
        });
    dialog.show(field);
  }

  private void bindHero(OnDemand.Title title) {
    heroTitle.setText(title.name());
    String metadata = title.metadata();
    heroMeta.setText(metadata);
    heroMeta.setVisibility(metadata.isEmpty() ? GONE : VISIBLE);
    heroSummary.setText(title.summary());
    heroSummary.setVisibility(title.summary().isEmpty() ? GONE : VISIBLE);
    backdrop.show(title);
  }

  private void spotlight(OnDemand.Title title) {
    previouslyFocused = title;
    bindHero(title);
  }

  private TextView pill(String label, boolean primary, Runnable click) {
    TextView view = ui.title(label, primary ? 15 : 14);
    view.setMinHeight(ui.dp(48));
    view.setGravity(Gravity.CENTER);
    view.setPadding(ui.dp(primary ? 22 : 16), ui.dp(4), ui.dp(primary ? 22 : 16), ui.dp(4));
    view.setTextColor(primary ? Ui.BG : Ui.TEXT);
    view.setFocusable(true);
    view.setOnClickListener(v -> click.run());
    view.setBackground(
        TvDialog.states(
            ui,
            primary ? Ui.TEXT : 0xc5283136,
            primary ? Ui.ACCENT : 0xff354855,
            primary ? 0xffbbcbe7 : 0xff435566,
            Ui.TEXT,
            26));
    return view;
  }

  private void selectTitle(OnDemand.Title title) {
    previouslyFocused = title;
    if (section == OnDemand.Section.MOVIES) {
      play.accept(new Video(title.name(), title.category(), OnDemand.movieUrl(source, title)));
    } else {
      show = title;
      focusedEpisode = null;
      loadEpisodes();
    }
  }

  private void selectEpisode(OnDemand.Episode episode) {
    focusedEpisode = episode;
    String context = show.name() + "  ·  " + OnDemand.seasonLabel(episode.season());
    play.accept(new Video(episode.name(), context, OnDemand.episodeUrl(source, episode)));
  }

  void restoreFocus() {
    if (show == null) shelves.restoreFocus(previouslyFocused);
    else if (!rows.isEmpty()) {
      render(Math.max(0, rows.indexOf(focusedEpisode)));
    }
  }

  private final class RowAdapter extends RecyclerView.Adapter<TitleRow> {
    @Override
    public TitleRow onCreateViewHolder(ViewGroup parent, int type) {
      TextView button = ui.button("", () -> {});
      button.setGravity(Gravity.CENTER_VERTICAL);
      button.setTextSize(16);
      button.setMaxLines(2);
      button.setEllipsize(TextUtils.TruncateAt.END);
      button.setMinHeight(ui.dp(54));
      RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(-1, -2);
      params.bottomMargin = ui.dp(7);
      button.setBackground(TvDialog.states(ui, 0xdf1c292d, 0xff354855, 0xff435566, Ui.TEXT, 11));
      button.setLayoutParams(params);
      TitleRow holder = new TitleRow(button);
      button.setOnClickListener(
          v -> {
            int position = holder.getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION) selectEpisode(rows.get(position));
          });
      button.setOnFocusChangeListener(
          (v, focused) -> {
            int position = holder.getBindingAdapterPosition();
            if (focused && position != RecyclerView.NO_POSITION)
              focusedEpisode = rows.get(position);
          });
      return holder;
    }

    @Override
    public void onBindViewHolder(TitleRow holder, int position) {
      holder.text.setText(rows.get(position).label());
    }

    @Override
    public int getItemCount() {
      return show == null ? 0 : rows.size();
    }
  }

  private static final class TitleRow extends RecyclerView.ViewHolder {
    final TextView text;

    TitleRow(TextView text) {
      super(text);
      this.text = text;
    }
  }
}
