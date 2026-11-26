package ma.atlas.tv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;

final class Ui {
  static final int BG = Color.rgb(13, 14, 18),
      SURFACE = Color.rgb(24, 25, 31),
      RAISED = Color.rgb(34, 35, 42),
      LINE = Color.rgb(46, 47, 55),
      TEXT = Color.rgb(244, 244, 247),
      MUTED = Color.rgb(149, 151, 164),
      ACCENT = Color.rgb(213, 224, 248);
  final Context context;

  Ui(Context context) {
    this.context = context;
  }

  int dp(float n) {
    return Math.round(n * context.getResources().getDisplayMetrics().density);
  }

  TextView text(String value, float size, int color) {
    TextView v = new TextView(context);
    v.setText(value);
    v.setTextSize(size);
    v.setTextColor(color);
    v.setFontFeatureSettings("kern");
    v.setIncludeFontPadding(false);
    return v;
  }

  TextView title(String value, float size) {
    TextView v = text(value, size, TEXT);
    v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    v.setLetterSpacing(-.025f);
    return v;
  }

  LinearLayout column() {
    LinearLayout l = new LinearLayout(context);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  LinearLayout row() {
    LinearLayout l = new LinearLayout(context);
    l.setOrientation(LinearLayout.HORIZONTAL);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  GradientDrawable background(int color, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radius));
    return d;
  }

  View divider() {
    View v = new View(context);
    v.setBackgroundColor(LINE);
    v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(1)));
    return v;
  }

  TextView button(String label, Runnable action) {
    TextView v = text(label, 13, TEXT);
    v.setGravity(Gravity.CENTER);
    v.setPadding(dp(16), dp(11), dp(16), dp(11));
    v.setFocusable(true);
    v.setClickable(true);
    v.setBackground(background(RAISED, 10));
    v.setOnClickListener(w -> action.run());
    v.setOnFocusChangeListener(
        (w, focus) -> {
          v.setBackground(background(focus ? TEXT : RAISED, 10));
          v.setTextColor(focus ? BG : TEXT);
          animateFocus(v, focus);
        });
    return v;
  }

  View iconButton(String kind, String label, Runnable action, View.OnFocusChangeListener focus) {
    FrameLayout button = new FrameLayout(context);
    button.setId(View.generateViewId());
    button.setFocusable(true);
    button.setClickable(true);
    button.setContentDescription(label);
    FrameLayout face = new FrameLayout(context);
    face.setBackground(background(SURFACE, 10));
    button.addView(face, new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER));
    Symbol icon = new Symbol(context, kind);
    FrameLayout.LayoutParams iconP = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER);
    face.addView(icon, iconP);
    button.setOnClickListener(v -> action.run());
    button.setOnFocusChangeListener(
        (v, focused) -> {
          face.setBackground(background(focused ? TEXT : SURFACE, 10));
          icon.color = focused ? BG : TEXT;
          icon.invalidate();
          animateFocus(button, focused);
          focus.onFocusChange(button, focused);
        });
    return button;
  }

  void animateFocus(View view, boolean focused) {
    view.animate().cancel();
    if (!ValueAnimator.areAnimatorsEnabled()) {
      view.setScaleX(1);
      view.setScaleY(1);
      return;
    }
    view.animate()
        .scaleX(focused ? 1.015f : 1f)
        .scaleY(focused ? 1.015f : 1f)
        .setDuration(130)
        .setInterpolator(new DecelerateInterpolator())
        .start();
  }

  void pad(View v, int x, int y) {
    v.setPadding(dp(x), dp(y), dp(x), dp(y));
  }

  static final class Symbol extends View {
    String kind;
    int color = TEXT;
    final Paint paint = new Paint(3);
    final android.graphics.drawable.Drawable settingsIcon;

    Symbol(Context c, String kind) {
      super(c);
      this.kind = kind;
      settingsIcon =
          kind.equals("settings") ? c.getDrawable(R.drawable.ic_settings).mutate() : null;
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas c) {
      super.onDraw(c);
      float w = getWidth(), h = getHeight(), s = Math.min(w, h);
      c.save();
      c.translate((w - s) / 2, (h - s) / 2);
      c.scale(s / 24, s / 24);
      paint.setColor(color);
      paint.setStrokeWidth(1.7f);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeCap(Paint.Cap.ROUND);
      paint.setStrokeJoin(Paint.Join.ROUND);
      Path p = new Path();
      switch (kind) {
        case "check":
          c.drawLine(5, 12, 10, 17, paint);
          c.drawLine(10, 17, 20, 6, paint);
          break;
        case "star":
          for (int i = 0; i < 10; i++) {
            double a = -Math.PI / 2 + i * Math.PI / 5;
            float r = i % 2 == 0 ? 9 : 4.2f;
            float x = 12 + (float) Math.cos(a) * r, y = 12 + (float) Math.sin(a) * r;
            if (i == 0) p.moveTo(x, y);
            else p.lineTo(x, y);
          }
          p.close();
          c.drawPath(p, paint);
          break;
        case "clock":
          c.drawCircle(12, 12, 8.7f, paint);
          c.drawLine(12, 7, 12, 12, paint);
          c.drawLine(12, 12, 16, 14, paint);
          break;
        case "tv":
          c.drawRoundRect(3, 5, 21, 18, 2, 2, paint);
          c.drawLine(9, 21, 15, 21, paint);
          break;
        case "series":
          c.drawRoundRect(4, 7, 20, 20, 2, 2, paint);
          c.drawLine(7, 4, 17, 4, paint);
          p.moveTo(10, 11);
          p.lineTo(15, 13.5f);
          p.lineTo(10, 16);
          p.close();
          c.drawPath(p, paint);
          break;
        case "film":
          c.drawRoundRect(3, 5, 21, 19, 2, 2, paint);
          c.drawLine(7, 5, 7, 19, paint);
          c.drawLine(17, 5, 17, 19, paint);
          c.drawLine(3, 12, 7, 12, paint);
          c.drawLine(17, 12, 21, 12, paint);
          break;
        case "add":
          c.drawLine(5, 12, 19, 12, paint);
          c.drawLine(12, 5, 12, 19, paint);
          break;
        case "keyboard":
          c.drawRoundRect(3, 6, 21, 18, 2, 2, paint);
          c.drawPoint(7, 10, paint);
          c.drawPoint(12, 10, paint);
          c.drawPoint(17, 10, paint);
          c.drawLine(8, 14, 16, 14, paint);
          break;
        case "delete":
          p.moveTo(8, 6);
          p.lineTo(21, 6);
          p.lineTo(21, 18);
          p.lineTo(8, 18);
          p.lineTo(3, 12);
          p.close();
          c.drawPath(p, paint);
          c.drawLine(11, 10, 16, 15, paint);
          c.drawLine(16, 10, 11, 15, paint);
          break;
        case "search":
          c.drawCircle(10, 10, 6, paint);
          c.drawLine(15, 15, 21, 21, paint);
          break;
        case "play":
          paint.setStyle(Paint.Style.FILL);
          p.moveTo(9, 5);
          p.lineTo(20, 12);
          p.lineTo(9, 19);
          p.close();
          c.drawPath(p, paint);
          break;
        case "forward":
          c.translate(24, 0);
          c.scale(-1, 1);
        // Draw the back arrow mirrored.
        case "back":
          c.drawLine(20, 12, 4, 12, paint);
          c.drawLine(4, 12, 10, 6, paint);
          c.drawLine(4, 12, 10, 18, paint);
          break;
        case "up":
        case "down":
          float sign = kind.equals("up") ? 1 : -1;
          c.drawLine(6, 12 + 4 * sign, 12, 12 - 4 * sign, paint);
          c.drawLine(12, 12 - 4 * sign, 18, 12 + 4 * sign, paint);
          break;
        case "pause":
          c.drawLine(8, 5, 8, 19, paint);
          c.drawLine(16, 5, 16, 19, paint);
          break;
        case "heart":
        case "heart-filled":
          if (kind.equals("heart-filled")) paint.setStyle(Paint.Style.FILL);
          p.moveTo(12, 21);
          p.cubicTo(10, 18, 2, 13, 2, 8);
          p.cubicTo(2, 2, 9, 1, 12, 6);
          p.cubicTo(15, 1, 22, 2, 22, 8);
          p.cubicTo(22, 13, 14, 18, 12, 21);
          c.drawPath(p, paint);
          break;
        case "audio":
          p.moveTo(3, 9);
          p.lineTo(7, 9);
          p.lineTo(12, 4);
          p.lineTo(12, 20);
          p.lineTo(7, 15);
          p.lineTo(3, 15);
          p.close();
          c.drawPath(p, paint);
          c.drawArc(10, 4, 22, 20, -60, 120, false, paint);
          c.drawArc(12, 8, 18, 16, -60, 120, false, paint);
          break;
        case "captions":
          c.drawRoundRect(2, 4, 22, 20, 3, 3, paint);
          c.drawArc(5, 8, 11, 16, 55, 250, false, paint);
          c.drawArc(13, 8, 19, 16, 55, 250, false, paint);
          break;
        case "retry":
          c.drawArc(4, 4, 20, 20, -70, 290, false, paint);
          c.drawLine(16, 3, 20, 7, paint);
          c.drawLine(20, 7, 20, 2, paint);
          break;
        case "playlists":
          c.drawRoundRect(3, 7, 21, 21, 2, 2, paint);
          c.drawLine(6, 3, 18, 3, paint);
          c.drawLine(5, 5, 19, 5, paint);
          c.drawLine(7, 12, 17, 12, paint);
          c.drawLine(7, 16, 14, 16, paint);
          break;
        case "settings":
          if (settingsIcon != null) {
            settingsIcon.setBounds(0, 0, 24, 24);
            settingsIcon.setTint(color);
            settingsIcon.draw(c);
          }
          break;
        default:
          c.drawLine(6, 7, 18, 7, paint);
          c.drawLine(6, 12, 18, 12, paint);
          c.drawLine(6, 17, 18, 17, paint);
      }
      c.restore();
    }
  }
}
