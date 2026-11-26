package ma.atlas.tv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.View;
import android.widget.*;
import java.util.function.Consumer;

final class AtlasHome extends FrameLayout {
  private final Ui ui;
  private final TextView playlistName;
  private final View playlistButton, addButton, demoButton;
  private final View live, shows, movies;
  private final Consumer<OnDemand.Section> catalogueFocus;
  private View lastSection;

  AtlasHome(
      Context context,
      Runnable browseLive,
      Runnable browseShows,
      Runnable browseMovies,
      Runnable choosePlaylist,
      Runnable addPlaylist,
      Runnable demo,
      Consumer<OnDemand.Section> catalogueFocus) {
    super(context);
    ui = new Ui(context);
    this.catalogueFocus = catalogueFocus;
    setBackgroundColor(Ui.BG);

    ImageView wallpaper = new ImageView(context);
    wallpaper.setScaleType(ImageView.ScaleType.CENTER_CROP);
    wallpaper.setImageResource(R.drawable.atlas_coast);
    wallpaper.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    addView(wallpaper, new LayoutParams(-1, -1));
    View shade = new View(context);
    shade.setBackground(
        new GradientDrawable(
            GradientDrawable.Orientation.TL_BR, new int[] {0x1100010b, 0x0700010b, 0x7600010b}));
    addView(shade, new LayoutParams(-1, -1));

    LinearLayout content = ui.column();
    content.setPadding(ui.dp(42), ui.dp(27), ui.dp(42), ui.dp(36));
    addView(content, new LayoutParams(-1, -1));
    LinearLayout header = ui.row();
    content.addView(header, new LinearLayout.LayoutParams(-1, -2));
    playlistName = ui.text("", 14, Ui.TEXT);
    playlistName.setSingleLine();
    playlistName.setEllipsize(TextUtils.TruncateAt.END);
    header.addView(playlistName, new LinearLayout.LayoutParams(0, -2, 1));
    playlistButton = pill("Playlists", "playlists", choosePlaylist);
    addButton = pill("Add playlist", "add", addPlaylist);
    demoButton = pill("Try demo", "play", demo);
    addHeader(header, demoButton, false);
    addHeader(header, playlistButton, false);
    addHeader(header, addButton, true);
    playlistButton.setNextFocusLeftId(demoButton.getId());
    playlistButton.setNextFocusRightId(addButton.getId());
    addButton.setNextFocusLeftId(playlistButton.getId());
    demoButton.setNextFocusRightId(playlistButton.getId());

    content.addView(new View(context), new LinearLayout.LayoutParams(1, 0, 1.25f));
    TextView title = ui.title("Atlas TV", 76);
    title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
    title.setLetterSpacing(-.04f);
    androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
    content.addView(title);
    content.addView(new View(context), new LinearLayout.LayoutParams(1, 0, .8f));

    LinearLayout sections = ui.row();
    sections.setClipChildren(false);
    sections.setClipToPadding(false);
    content.setClipChildren(false);
    content.setClipToPadding(false);
    content.addView(sections, new LinearLayout.LayoutParams(-1, -2));
    live = destination("Live TV", "tv", browseLive);
    shows = destination(OnDemand.Section.SHOWS.label, OnDemand.Section.SHOWS.icon, browseShows);
    movies = destination(OnDemand.Section.MOVIES.label, OnDemand.Section.MOVIES.icon, browseMovies);
    sections.addView(live, new LinearLayout.LayoutParams(0, -2, 1.08f));
    for (View section : new View[] {shows, movies}) {
      LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
      params.leftMargin = ui.dp(12);
      sections.addView(section, params);
    }
    live.setNextFocusRightId(shows.getId());
    shows.setNextFocusLeftId(live.getId());
    shows.setNextFocusRightId(movies.getId());
    movies.setNextFocusLeftId(shows.getId());
    for (View section : new View[] {live, shows, movies}) {
      section.setNextFocusUpId(playlistButton.getId());
      section.setNextFocusDownId(section.getId());
    }
    playlistButton.setNextFocusDownId(shows.getId());
    addButton.setNextFocusDownId(movies.getId());
    demoButton.setNextFocusDownId(live.getId());
    lastSection = live;
  }

  void setPlaylist(Repository.Source source) {
    playlistName.setText(source == null ? "No playlist selected" : source.label);
    playlistName.setContentDescription(
        source == null ? "No playlist selected" : "Current playlist: " + source.label);
    demoButton.setVisibility(source == null ? VISIBLE : GONE);
    playlistButton.setNextFocusLeftId(source == null ? demoButton.getId() : View.NO_ID);
  }

  void focusDefault(boolean hasPlaylist) {
    View preferred = hasPlaylist ? lastSection : addButton;
    for (View button : new View[] {live, shows, movies, addButton}) {
      button.setFocusedByDefault(button == preferred);
    }
    preferred.requestFocus();
  }

  private void addHeader(LinearLayout header, View button, boolean last) {
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
    if (!last) params.rightMargin = ui.dp(8);
    header.addView(button, params);
  }

  private View pill(String label, String kind, Runnable action) {
    LinearLayout button = ui.row();
    button.setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8));
    button.setMinimumHeight(ui.dp(48));
    Ui.Symbol icon = new Ui.Symbol(getContext(), kind);
    button.addView(icon, new LinearLayout.LayoutParams(ui.dp(16), ui.dp(16)));
    TextView text = ui.text(label, 13, Ui.TEXT);
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
    params.leftMargin = ui.dp(8);
    button.addView(text, params);
    configure(button, label, icon, text, 24, action);
    return button;
  }

  private View destination(String label, String kind, Runnable action) {
    LinearLayout button = ui.column();
    button.setMinimumHeight(ui.dp(118));
    button.setPadding(ui.dp(20), ui.dp(17), ui.dp(18), ui.dp(16));
    Ui.Symbol icon = new Ui.Symbol(getContext(), kind);
    button.addView(icon, new LinearLayout.LayoutParams(ui.dp(26), ui.dp(26)));
    TextView text = ui.title(label, 22);
    LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-1, -2);
    textParams.topMargin = ui.dp(10);
    button.addView(text, textParams);
    configure(
        button,
        label,
        icon,
        text,
        26,
        () -> {
          lastSection = button;
          action.run();
        });
    return button;
  }

  private void configure(
      View button, String label, Ui.Symbol icon, TextView text, int radius, Runnable action) {
    button.setId(View.generateViewId());
    button.setFocusable(true);
    button.setContentDescription(label);
    button.setOnClickListener(v -> action.run());
    button.setBackground(glass(radius, false));
    button.setOnFocusChangeListener(
        (v, focused) -> {
          button.setBackground(glass(radius, focused));
          int color = focused ? Color.WHITE : Ui.TEXT;
          text.setTextColor(color);
          icon.color = color;
          icon.invalidate();
          ui.animateFocus(button, focused);
          if (button == movies || button == shows) {
            OnDemand.Section section =
                button == movies ? OnDemand.Section.MOVIES : OnDemand.Section.SHOWS;
            catalogueFocus.accept(focused ? section : null);
          }
        });
  }

  private GradientDrawable glass(int radius, boolean focused) {
    GradientDrawable material =
        new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            focused
                ? new int[] {0xb36c849a, 0x99213850}
                : new int[] {0x4c94b5d0, 0x44395067, 0x44333a53});
    material.setCornerRadius(ui.dp(radius));
    material.setStroke(ui.dp(focused ? 2 : 1), focused ? 0xffe2f3ff : 0x557da4c2);
    return material;
  }
}
