package ma.atlas.tv;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.function.IntConsumer;

/** Shared TV dialog chrome. The dialog window retains Android focus, Back and IME handling. */
final class TvDialog {
  record Choice(String title, String detail, String symbol) {}

  final Dialog window;
  private final Ui ui;
  private final LinearLayout panel, actions;
  private final int width;
  private View firstFocus;

  TvDialog(Ui ui, String title, int width) {
    this.ui = ui;
    this.width = width;
    window = new Dialog(ui.context);
    window.requestWindowFeature(Window.FEATURE_NO_TITLE);
    window.setCanceledOnTouchOutside(false);
    panel =
        new LinearLayout(ui.context) {
          @Override
          protected void onMeasure(int widthSpec, int heightSpec) {
            int mode = MeasureSpec.getMode(heightSpec);
            int height = MeasureSpec.getSize(heightSpec);
            if (mode == MeasureSpec.AT_MOST && height > ui.dp(48)) {
              heightSpec = MeasureSpec.makeMeasureSpec(height - ui.dp(28), mode);
            }
            super.onMeasure(widthSpec, heightSpec);
          }
        };
    panel.setOrientation(LinearLayout.VERTICAL);
    panel.setPadding(ui.dp(22), ui.dp(22), ui.dp(22), ui.dp(18));
    GradientDrawable material =
        new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xff232731, Ui.SURFACE});
    material.setCornerRadius(ui.dp(22));
    material.setStroke(ui.dp(1), 0xff3a3f4d);
    panel.setBackground(material);

    TextView heading = ui.title(title, 26);
    heading.setMaxLines(2);
    heading.setEllipsize(TextUtils.TruncateAt.END);
    heading.setPadding(ui.dp(4), 0, ui.dp(4), ui.dp(16));
    if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
    panel.addView(heading);

    actions = ui.row();
    actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    actions.setPadding(0, ui.dp(14), 0, 0);
    actions.setVisibility(View.GONE);
    panel.addView(actions, new LinearLayout.LayoutParams(-1, -2));
    window.setContentView(panel);
    Window frame = window.getWindow();
    frame.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    frame.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    frame.setDimAmount(.62f);
    frame.setSoftInputMode(
        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
  }

  void body(View view) {
    panel.addView(view, panel.indexOfChild(actions), new LinearLayout.LayoutParams(-1, -2, 1));
  }

  void scrollBody(View view) {
    ScrollView scroll = new ScrollView(ui.context);
    scroll.setClipToPadding(false);
    scroll.setFocusable(false);
    scroll.addView(view, new ScrollView.LayoutParams(-1, -2));
    body(scroll);
  }

  void message(String message) {
    TextView text = ui.text(message, 16, Ui.TEXT);
    text.setPadding(ui.dp(4), 0, ui.dp(4), ui.dp(4));
    text.setLineSpacing(ui.dp(3), 1);
    scrollBody(text);
  }

  Button action(String label, boolean primary, Runnable afterDismiss) {
    return button(
        label,
        primary,
        v -> {
          window.dismiss();
          if (afterDismiss != null) afterDismiss.run();
        });
  }

  Button button(String label, boolean primary, View.OnClickListener click) {
    Button button = control(ui, label, primary);
    LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, -2);
    if (actions.getChildCount() != 0) size.setMarginStart(ui.dp(8));
    actions.addView(button, size);
    actions.setVisibility(View.VISIBLE);
    button.setOnClickListener(click);
    return button;
  }

  void show(View focus) {
    window.show();
    int available = ui.context.getResources().getDisplayMetrics().widthPixels - ui.dp(40);
    window.getWindow().setLayout(Math.min(ui.dp(width), available), -2);
    View target = focus != null ? focus : firstFocus;
    if (target != null) target.requestFocus();
  }

  void show() {
    show(null);
  }

  void menu(String[] labels, IntConsumer choose) {
    choices(plainChoices(labels), -1, choose);
  }

  void choices(Choice[] options, int active, IntConsumer choose) {
    choiceList(
        options,
        active,
        null,
        false,
        index -> {
          window.dismiss();
          choose.accept(index);
        });
  }

  void multiple(String[] labels, boolean[] checked, IntConsumer toggle) {
    int firstChecked = -1;
    for (int i = 0; i < checked.length; i++) {
      if (checked[i]) {
        firstChecked = i;
        break;
      }
    }
    choiceList(plainChoices(labels), firstChecked, checked, false, toggle);
  }

  void single(String[] labels, int active, IntConsumer select) {
    boolean[] checked = new boolean[labels.length];
    checked[active] = true;
    choiceList(plainChoices(labels), active, checked, true, select);
  }

  static Choice[] plainChoices(String[] labels) {
    Choice[] choices = new Choice[labels.length];
    for (int i = 0; i < labels.length; i++) choices[i] = new Choice(labels[i], null, null);
    return choices;
  }

  private void choiceList(
      Choice[] options, int active, boolean[] checked, boolean exclusive, IntConsumer choose) {
    if (options.length == 0) return;
    ListView list = new ListView(ui.context);
    list.setDivider(new ColorDrawable(Color.TRANSPARENT));
    list.setDividerHeight(ui.dp(4));
    list.setDrawSelectorOnTop(true);
    list.setSelector(states(ui, Color.TRANSPARENT, 0x15d5e0f8, 0x29d5e0f8, Ui.ACCENT, 12));
    list.setAdapter(
        new BaseAdapter() {
          public int getCount() {
            return options.length;
          }

          public Choice getItem(int position) {
            return options[position];
          }

          public long getItemId(int position) {
            return position;
          }

          public View getView(int position, View convert, ViewGroup parent) {
            OptionRow row = convert instanceof OptionRow item ? item : new OptionRow();
            row.bind(
                options[position],
                checked != null || active >= 0,
                checked == null ? active == position : checked[position]);
            return row;
          }
        });
    list.setOnItemClickListener(
        (parent, view, index, id) -> {
          if (checked != null) {
            if (exclusive) {
              for (int i = 0; i < checked.length; i++) checked[i] = i == index;
              for (int i = 0; i < list.getChildCount(); i++) {
                int position = list.getFirstVisiblePosition() + i;
                ((OptionRow) list.getChildAt(i)).bind(options[position], true, checked[position]);
              }
            } else {
              checked[index] = !checked[index];
              ((OptionRow) view).bind(options[index], true, checked[index]);
            }
            view.announceForAccessibility(
                options[index].title() + (checked[index] ? ", selected" : ", deselected"));
          }
          choose.accept(index);
        });
    list.setSelection(Math.max(0, active));
    body(list);
    firstFocus = list;
  }

  private final class OptionRow extends LinearLayout {
    private final FrameLayout leading;
    private final TextView name, detail;
    private final Ui.Symbol mark;
    private boolean checkable, checked;

    OptionRow() {
      super(ui.context);
      setOrientation(HORIZONTAL);
      setGravity(Gravity.CENTER_VERTICAL);
      setMinimumHeight(ui.dp(48));
      setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
      leading = new FrameLayout(ui.context);
      leading.setBackground(ui.background(0xff353b48, 9));
      LayoutParams iconSize = new LayoutParams(ui.dp(32), ui.dp(32));
      iconSize.setMarginEnd(ui.dp(12));
      addView(leading, iconSize);

      LinearLayout labels = ui.column();
      name = ui.title("", 16);
      name.setLetterSpacing(0);
      name.setMaxLines(2);
      name.setEllipsize(TextUtils.TruncateAt.END);
      detail = ui.text("", 13, 0xffbec5d5);
      detail.setPadding(0, ui.dp(4), 0, 0);
      labels.addView(name);
      labels.addView(detail);
      addView(labels, new LayoutParams(0, -2, 1));
      mark = new Ui.Symbol(ui.context, "check");
      mark.color = Ui.ACCENT;
      LayoutParams markSize = new LayoutParams(ui.dp(18), ui.dp(18));
      markSize.setMarginStart(ui.dp(10));
      addView(mark, markSize);
    }

    void bind(Choice option, boolean checkable, boolean checked) {
      this.checkable = checkable;
      this.checked = checked;
      name.setText(option.title());
      detail.setText(option.detail());
      detail.setVisibility(option.detail() == null ? GONE : VISIBLE);
      leading.removeAllViews();
      leading.setVisibility(option.symbol() == null ? GONE : VISIBLE);
      if (option.symbol() != null) {
        Ui.Symbol icon = new Ui.Symbol(ui.context, option.symbol());
        icon.color = Ui.ACCENT;
        leading.addView(icon, new FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER));
      }
      mark.setVisibility(checked ? VISIBLE : checkable ? INVISIBLE : GONE);
      setBackground(ui.background(checked ? 0xff313747 : Ui.RAISED, 12));
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
      super.onInitializeAccessibilityNodeInfo(info);
      info.setCheckable(checkable);
      info.setChecked(checked);
    }
  }

  static Button control(Ui ui, String text, boolean primary) {
    Button button = new Button(ui.context);
    button.setId(View.generateViewId());
    button.setText(text);
    button.setAllCaps(false);
    button.setLetterSpacing(0);
    button.setTextSize(14);
    button.setMinHeight(ui.dp(48));
    button.setMinimumHeight(ui.dp(48));
    button.setMinWidth(ui.dp(48));
    button.setMinimumWidth(ui.dp(48));
    button.setPadding(ui.dp(13), ui.dp(6), ui.dp(13), ui.dp(6));
    button.setStateListAnimator(null);
    button.setBackgroundTintList(null);
    button.setTextColor(controlText(primary));
    button.setBackground(
        states(
            ui,
            primary ? Ui.ACCENT : Ui.RAISED,
            primary ? Ui.TEXT : 0xff373f51,
            primary ? 0xffb6c8ea : 0xff414e65,
            Ui.ACCENT,
            11));
    return button;
  }

  private static ColorStateList controlText(boolean primary) {
    return new ColorStateList(
        new int[][] {new int[] {-android.R.attr.state_enabled}, new int[0]},
        new int[] {0xffa0a6b5, primary ? Ui.BG : Ui.TEXT});
  }

  static Drawable states(Ui ui, int normal, int focused, int pressed, int outline, int radius) {
    StateListDrawable states = new StateListDrawable();
    states.addState(new int[] {-android.R.attr.state_enabled}, ui.background(0xff282b34, radius));
    states.addState(
        new int[] {android.R.attr.state_pressed}, outlined(ui, pressed, outline, radius));
    states.addState(
        new int[] {android.R.attr.state_focused}, outlined(ui, focused, outline, radius));
    states.addState(new int[0], ui.background(normal, radius));
    return states;
  }

  static GradientDrawable outlined(Ui ui, int color, int outline, int radius) {
    GradientDrawable background = ui.background(color, radius);
    background.setStroke(ui.dp(2), outline);
    return background;
  }
}
