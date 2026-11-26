package ma.atlas.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.icu.text.BreakIterator;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/** An app-local keyboard for remote entry, with a system IME option for any installed language. */
final class TvKeyboard {
  private static final String[] LETTERS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
  private static final String[] SYMBOLS = {
    "1234567890", "@#$%&*()-_", "+=[]{}<>!?", "\\|`'\";:,./~^"
  };

  private final Ui ui;
  private final EditText target;
  private final DraftField draft;
  private final TvDialog dialog;
  private final LinearLayout keypad, letters;
  private final Button alphabet, shift, system;
  private boolean symbols, uppercase, nativeInput;

  static EditText field(Ui ui, String name, String value, int variation) {
    EditText field = new EditText(ui.context);
    styleField(ui, field, value, InputType.TYPE_CLASS_TEXT | variation);
    field.setHint(name);
    field.setTag(name);
    field.setOnClickListener(v -> new TvKeyboard(ui, field).show());
    field.setOnKeyListener(
        (v, key, event) -> {
          if (key != KeyEvent.KEYCODE_DPAD_CENTER
              && key != KeyEvent.KEYCODE_ENTER
              && key != KeyEvent.KEYCODE_NUMPAD_ENTER) return false;
          if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) field.performClick();
          return true;
        });
    return field;
  }

  private static void styleField(Ui ui, EditText field, String value, int inputType) {
    field.setId(View.generateViewId());
    field.setSingleLine(true);
    field.setInputType(inputType);
    field.setTextColor(Ui.TEXT);
    field.setHintTextColor(0xffaeb6c8);
    field.setTextSize(16);
    field.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
    field.setSelectAllOnFocus(false);
    field.setShowSoftInputOnFocus(false);
    field.setImeOptions(
        EditorInfo.IME_ACTION_DONE
            | EditorInfo.IME_FLAG_NO_EXTRACT_UI
            | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
    field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
    field.setBackgroundTintList(null);
    field.setBackground(TvDialog.states(ui, 0xff151820, 0xff202735, 0xff202735, Ui.ACCENT, 11));
    field.setPadding(ui.dp(13), ui.dp(9), ui.dp(13), ui.dp(9));
    field.setMinHeight(ui.dp(48));
    field.setText(value);
    field.setSelection(field.length());
  }

  private TvKeyboard(Ui ui, EditText target) {
    this.ui = ui;
    this.target = target;
    String title = (String) target.getTag();
    dialog = new TvDialog(ui, title, 680);
    draft = new DraftField(ui.context);
    styleField(ui, draft, target.getText().toString(), target.getInputType());
    draft.setContentDescription(title);
    int start = target.getSelectionStart(), end = target.getSelectionEnd();
    if (start >= 0 && end >= 0) draft.setSelection(start, end);

    LinearLayout content = ui.column();
    content.addView(draft, new LinearLayout.LayoutParams(-1, -2));
    keypad = ui.column();
    keypad.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
    keypad.setPadding(0, ui.dp(12), 0, 0);
    content.addView(keypad, new LinearLayout.LayoutParams(-1, -2));
    letters = ui.column();
    keypad.addView(letters, new LinearLayout.LayoutParams(-1, -2));

    LinearLayout toolbar = ui.row();
    LinearLayout.LayoutParams toolbarSize = new LinearLayout.LayoutParams(-1, -2);
    toolbarSize.topMargin = ui.dp(8);
    keypad.addView(toolbar, toolbarSize);
    alphabet =
        key(
            toolbar,
            "123",
            1.3f,
            () -> {
              symbols = !symbols;
              uppercase = false;
              updateKeys();
            });
    shift =
        key(
            toolbar,
            "Shift",
            1.3f,
            () -> {
              symbols = false;
              uppercase = !uppercase;
              updateKeys();
            });
    key(toolbar, "Space", 2.5f, () -> insert(" "));
    iconKey(toolbar, "back", "Move cursor left", () -> moveCursor(false));
    iconKey(toolbar, "forward", "Move cursor right", () -> moveCursor(true));
    iconKey(toolbar, "delete", "Delete previous character", this::delete);
    updateKeys();

    dialog.scrollBody(content);
    system = dialog.button("System keyboard", false, v -> switchInput());
    dialog.action("Cancel", false, null);
    dialog.action("Done", true, this::commit);
    draft.setOnEditorActionListener(
        (v, action, event) -> {
          if (action != EditorInfo.IME_ACTION_DONE) return false;
          dialog.window.dismiss();
          commit();
          return true;
        });
    dialog.window.setOnKeyListener(
        (d, code, event) ->
            event.getAction() == KeyEvent.ACTION_DOWN
                && !draft.hasFocus()
                && (event.isPrintingKey()
                    || code == KeyEvent.KEYCODE_SPACE
                    || code == KeyEvent.KEYCODE_DEL
                    || code == KeyEvent.KEYCODE_FORWARD_DEL)
                && draft.onKeyDown(code, event));
  }

  private void show() {
    dialog.show(firstKey());
  }

  private View firstKey() {
    return ((ViewGroup) letters.getChildAt(0)).getChildAt(0);
  }

  private void updateKeys() {
    alphabet.setText(symbols ? "ABC" : "123");
    alphabet.setContentDescription(symbols ? "Letters" : "Numbers and symbols");
    shift.setText(uppercase ? "Shift on" : "Shift");
    letters.removeAllViews();
    for (String line : symbols ? SYMBOLS : LETTERS) {
      LinearLayout row = ui.row();
      row.setGravity(Gravity.CENTER);
      LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
      if (letters.getChildCount() > 0) size.topMargin = ui.dp(6);
      letters.addView(row, size);
      for (int i = 0; i < line.length(); i++) {
        char c = line.charAt(i);
        String value = String.valueOf(uppercase ? Character.toUpperCase(c) : c);
        key(
            row,
            value,
            1,
            () -> {
              int rowIndex = letters.indexOfChild(row),
                  keyIndex = row.indexOfChild(row.findFocus());
              insert(value);
              if (uppercase) {
                uppercase = false;
                updateKeys();
                if (keyIndex >= 0)
                  ((ViewGroup) letters.getChildAt(rowIndex)).getChildAt(keyIndex).requestFocus();
              }
            });
      }
    }
  }

  private Button key(LinearLayout row, String label, float weight, Runnable press) {
    Button button = keyFace(label);
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, weight);
    if (row.getChildCount() > 0) params.setMarginStart(ui.dp(6));
    row.addView(button, params);
    button.setOnClickListener(v -> press.run());
    return button;
  }

  private void iconKey(LinearLayout row, String icon, String label, Runnable press) {
    FrameLayout wrapper = new FrameLayout(ui.context);
    LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -2, 1);
    size.setMarginStart(ui.dp(6));
    row.addView(wrapper, size);
    Button button = keyFace("");
    button.setContentDescription(label);
    button.setOnClickListener(v -> press.run());
    wrapper.addView(button, new FrameLayout.LayoutParams(-1, -2));
    Ui.Symbol mark = new Ui.Symbol(ui.context, icon);
    wrapper.addView(mark, new FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER));
  }

  private Button keyFace(String label) {
    Button button = TvDialog.control(ui, label, false);
    button.setPadding(0, ui.dp(4), 0, ui.dp(4));
    button.setMinWidth(0);
    button.setMinimumWidth(0);
    button.setBackground(TvDialog.states(ui, 0xff2b303b, 0xff3a465c, 0xff485773, Ui.ACCENT, 11));
    return button;
  }

  private void switchInput() {
    nativeInput = !nativeInput;
    InputMethodManager ime = ui.context.getSystemService(InputMethodManager.class);
    if (nativeInput) {
      keypad.setVisibility(View.GONE);
      system.setText("Atlas keyboard");
      draft.setShowSoftInputOnFocus(true);
      draft.requestFocus();
      if (ime != null) draft.post(() -> ime.showSoftInput(draft, InputMethodManager.SHOW_IMPLICIT));
    } else {
      if (ime != null) ime.hideSoftInputFromWindow(draft.getWindowToken(), 0);
      draft.setShowSoftInputOnFocus(false);
      keypad.setVisibility(View.VISIBLE);
      system.setText("System keyboard");
      firstKey().requestFocus();
    }
  }

  private int selectionStart() {
    return Math.max(0, Math.min(draft.getSelectionStart(), draft.getSelectionEnd()));
  }

  private int selectionEnd() {
    return Math.max(selectionStart(), Math.max(draft.getSelectionStart(), draft.getSelectionEnd()));
  }

  private void insert(String value) {
    Editable text = draft.getText();
    int start = selectionStart(), end = selectionEnd(), before = text.length();
    text.replace(start, end, value);
    draft.moveTo(end + text.length() - before);
  }

  private void delete() {
    int start = selectionStart(), end = selectionEnd();
    if (start == end && start > 0) start = boundary(start, false);
    draft.getText().delete(start, end);
    draft.moveTo(start);
  }

  private int boundary(int position, boolean forward) {
    BreakIterator characters = BreakIterator.getCharacterInstance();
    characters.setText(draft.getText().toString());
    int next = forward ? characters.following(position) : characters.preceding(position);
    return next == BreakIterator.DONE ? position : next;
  }

  private void moveCursor(boolean forward) {
    int start = selectionStart(), end = selectionEnd();
    draft.moveTo(start == end ? boundary(start, forward) : forward ? end : start);
  }

  private void commit() {
    target.setText(draft.getText().toString());
    target.setSelection(Math.max(0, draft.getSelectionEnd()));
    target.requestFocus();
  }

  /** Keep the insertion point visible when focus moves from the editor to a remote key. */
  private static final class DraftField extends EditText {
    private final Paint caret = new Paint(Paint.ANTI_ALIAS_FLAG);

    DraftField(Context context) {
      super(context);
      caret.setColor(Ui.ACCENT);
    }

    void moveTo(int offset) {
      setSelection(offset);
      bringPointIntoView(offset);
      invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      Layout text = getLayout();
      int position = getSelectionEnd();
      if (hasFocus() || text == null || position < 0 || position != getSelectionStart()) return;
      float x = getTotalPaddingLeft() + text.getPrimaryHorizontal(position);
      int left = getScrollX() + getCompoundPaddingLeft();
      int right = getScrollX() + getWidth() - getCompoundPaddingRight();
      if (x < left || x > right) return;
      int baseline = getBaseline();
      canvas.drawRect(
          x,
          baseline + text.getLineAscent(0),
          x + 2 * getResources().getDisplayMetrics().density,
          baseline + text.getLineDescent(0),
          caret);
    }
  }
}
