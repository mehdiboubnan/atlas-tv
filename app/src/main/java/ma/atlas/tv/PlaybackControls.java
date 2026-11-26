package ma.atlas.tv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/** A remote- and touch-accessible transport bar, sharing the browser's focus treatment. */
final class PlaybackControls extends FrameLayout {
  interface Actions {
    void back();

    void step(int direction);

    void favourite();

    void playPause();

    void audio();

    void subtitles();

    void retry();

    void interacted();
  }

  private final Ui ui;
  private final TextView channel, programme, streamInfo;
  private final ProgressBar progress;
  private final Control previous, next, rewind, forward, play, favourite, audio, subtitles, retry;
  private boolean failed;

  PlaybackControls(Context context, Actions actions) {
    super(context);
    ui = new Ui(context);
    setContentDescription("Playback controls");
    LinearLayout panel = ui.column();
    panel.setPadding(ui.dp(32), ui.dp(52), ui.dp(32), ui.dp(24));
    panel.setBackground(
        new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] {Color.TRANSPARENT, 0xdc0d0e12, 0xf50d0e12, 0xfc0d0e12}));
    addView(panel, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
    channel = ui.title("", 25);
    channel.setSingleLine();
    channel.setEllipsize(TextUtils.TruncateAt.END);
    panel.addView(channel, new LinearLayout.LayoutParams(-1, -2));
    programme = ui.text("", 13, Ui.TEXT);
    programme.setSingleLine();
    programme.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams meta = new LinearLayout.LayoutParams(-1, -2);
    meta.topMargin = ui.dp(7);
    panel.addView(programme, meta);
    streamInfo = ui.text("", 11, Ui.MUTED);
    streamInfo.setContentDescription("Stream details");
    streamInfo.setMaxLines(2);
    LinearLayout.LayoutParams detail = new LinearLayout.LayoutParams(-1, -2);
    detail.topMargin = ui.dp(7);
    panel.addView(streamInfo, detail);
    progress = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
    progress.setMax(1000);
    progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
    progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.LINE));
    LinearLayout.LayoutParams meter = new LinearLayout.LayoutParams(-1, ui.dp(3));
    meter.setMargins(0, ui.dp(16), 0, ui.dp(18));
    panel.addView(progress, meter);
    LinearLayout row = ui.row();
    panel.addView(row, new LinearLayout.LayoutParams(-1, ui.dp(48)));
    add(row, new Control("back", "Channels", "Back to channel list", actions::back, actions));
    previous = new Control("up", "", "Previous channel", () -> actions.step(-1), actions);
    add(row, previous);
    next = new Control("down", "", "Next channel", () -> actions.step(1), actions);
    add(row, next);
    rewind = new Control("back", "30s", "Back 30 seconds", () -> actions.step(-1), actions);
    add(row, rewind);
    forward = new Control("forward", "30s", "Forward 30 seconds", () -> actions.step(1), actions);
    add(row, forward);
    play = new Control("pause", "", "Pause", actions::playPause, actions);
    add(row, play);
    favourite = new Control("heart", "", "Add to Favourites", actions::favourite, actions);
    add(row, favourite);
    row.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
    audio = new Control("audio", "Audio", "Audio language", actions::audio, actions);
    add(row, audio);
    subtitles = new Control("captions", "Subtitles", "Subtitles", actions::subtitles, actions);
    add(row, subtitles);
    retry = new Control("retry", "", "Retry channel", actions::retry, actions);
    add(row, retry);
    setVisibility(GONE);
  }

  private void add(LinearLayout row, Control button) {
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -1);
    params.rightMargin = ui.dp(10);
    row.addView(button, params);
  }

  void bind(
      Channel selected,
      Programme now,
      boolean isFavourite,
      boolean playing,
      int index,
      int count,
      boolean hasAudio,
      boolean hasSubtitles,
      boolean error,
      boolean demo,
      String onDemand,
      boolean seekable,
      String details) {
    if (selected == null) return;
    failed = error;
    streamInfo.setText(details);
    streamInfo.setVisibility(details.isEmpty() ? GONE : VISIBLE);
    channel.setText(selected.name);
    programme.setText(
        onDemand != null
            ? onDemand
            : now == null
                ? (demo ? "Demo video" : "Programme guide unavailable")
                : new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                        .format(new java.util.Date(now.start))
                    + " – "
                    + new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                        .format(new java.util.Date(now.end))
                    + "   "
                    + now.title);
    if (onDemand == null && demo && now != null) programme.setText("Demo · " + programme.getText());
    progress.setVisibility(now == null ? INVISIBLE : VISIBLE);
    if (now != null)
      progress.setProgress(
          (int)
              Math.max(
                  0,
                  Math.min(
                      1000,
                      (System.currentTimeMillis() - now.start)
                          * 1000
                          / Math.max(1, now.end - now.start))));
    previous.setVisibility(onDemand == null ? VISIBLE : GONE);
    next.setVisibility(onDemand == null ? VISIBLE : GONE);
    favourite.setVisibility(onDemand == null ? VISIBLE : GONE);
    rewind.setVisibility(onDemand == null ? GONE : VISIBLE);
    forward.setVisibility(onDemand == null ? GONE : VISIBLE);
    previous.available(index > 0);
    next.available(index + 1 < count);
    rewind.available(seekable);
    forward.available(seekable);
    play.icon.kind = playing ? "pause" : "play";
    play.setContentDescription(playing ? "Pause" : "Play");
    play.icon.invalidate();
    favourite.icon.kind = isFavourite ? "heart-filled" : "heart";
    favourite.icon.invalidate();
    favourite.setContentDescription(isFavourite ? "Remove from Favourites" : "Add to Favourites");
    favourite.setSelected(isFavourite);
    audio.available(hasAudio);
    audio.setContentDescription(hasAudio ? "Audio language" : "No audio tracks available");
    subtitles.available(hasSubtitles);
    subtitles.setContentDescription(hasSubtitles ? "Subtitles" : "No subtitles available");
  }

  void focusPrimary() {
    (failed ? retry : play).requestFocus();
  }

  private final class Control extends LinearLayout {
    final Ui.Symbol icon;
    final TextView label;

    Control(String kind, String title, String description, Runnable action, Actions actions) {
      super(PlaybackControls.this.getContext());
      setOrientation(HORIZONTAL);
      setGravity(Gravity.CENTER);
      setMinimumWidth(ui.dp(48));
      setPadding(ui.dp(title.isEmpty() ? 12 : 14), 0, ui.dp(title.isEmpty() ? 12 : 14), 0);
      setFocusable(true);
      setClickable(true);
      setContentDescription(description);
      icon = new Ui.Symbol(getContext(), kind);
      addView(icon, new LinearLayout.LayoutParams(ui.dp(21), ui.dp(21)));
      label = ui.text(title, 13, Ui.TEXT);
      if (!title.isEmpty()) {
        LinearLayout.LayoutParams text = new LinearLayout.LayoutParams(-2, -2);
        text.leftMargin = ui.dp(8);
        addView(label, text);
      }
      style(false);
      setOnFocusChangeListener(
          (v, focus) -> {
            style(focus);
            ui.animateFocus(v, focus);
            if (focus) actions.interacted();
          });
      setOnClickListener(
          v -> {
            action.run();
            actions.interacted();
          });
    }

    void available(boolean available) {
      setEnabled(available);
      setFocusable(available);
      setAlpha(available ? 1f : .4f);
    }

    void style(boolean focus) {
      setBackground(ui.background(focus ? Ui.TEXT : 0xcc22232a, 12));
      icon.color = focus ? Ui.BG : Ui.TEXT;
      icon.invalidate();
      label.setTextColor(focus ? Ui.BG : Ui.TEXT);
    }
  }
}
