package ma.atlas.tv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.ImageView;

/** Draws the artwork and contrast scrims without reflowing the catalogue as focus moves. */
final class DemandBackdrop extends ImageView {
  static final int CANVAS = 0xff0a1315;
  static final int SECONDARY_TEXT = 0xffc4d1d0;
  private final Ui ui;
  private final LogoLoader artwork;
  private final Paint sideScrim = new Paint(), bottomScrim = new Paint();
  private Runnable pending;
  private ValueAnimator fade;
  private boolean landscape;
  private int artworkAlpha;
  private String wide = "", cover = "";

  DemandBackdrop(Context context, LogoLoader artwork) {
    super(context);
    this.artwork = artwork;
    ui = new Ui(context);
    setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    setBackground(
        new GradientDrawable(
            GradientDrawable.Orientation.TL_BR, new int[] {CANVAS, 0xff182d31, CANVAS}));
  }

  @Override
  protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
    super.onSizeChanged(width, height, oldWidth, oldHeight);
    sideScrim.setShader(
        new LinearGradient(
            0,
            0,
            width,
            0,
            new int[] {CANVAS, 0xea0a1315, 0x9e0a1315, 0x000a1315},
            new float[] {0, .24f, .48f, .82f},
            Shader.TileMode.CLAMP));
    bottomScrim.setShader(
        new LinearGradient(
            0,
            0,
            0,
            height,
            new int[] {0xb30a1315, 0x160a1315, 0x000a1315, 0x6c0a1315, CANVAS},
            new float[] {0, .18f, .48f, .77f, 1},
            Shader.TileMode.CLAMP));
  }

  @Override
  protected void onDraw(Canvas canvas) {
    Drawable picture = getDrawable();
    int width = getWidth(), height = getHeight();
    if (picture != null && artworkAlpha > 0) {
      float sourceWidth = picture.getIntrinsicWidth(), sourceHeight = picture.getIntrinsicHeight();
      if (sourceWidth > 0 && sourceHeight > 0) {
        float areaWidth = landscape ? width : width * .42f;
        float areaHeight = landscape ? height : height - ui.dp(90);
        float top = landscape ? 0 : ui.dp(56);
        float center = landscape ? width * .5f : width * .76f;
        float scale =
            landscape
                ? Math.max(areaWidth / sourceWidth, areaHeight / sourceHeight)
                : Math.min(areaWidth / sourceWidth, areaHeight / sourceHeight);
        float drawWidth = sourceWidth * scale, drawHeight = sourceHeight * scale;
        int x = Math.round(center - drawWidth / 2);
        int y = Math.round(top + (areaHeight - drawHeight) / 2);
        picture.setBounds(x, y, x + Math.round(drawWidth), y + Math.round(drawHeight));
        picture.setAlpha(artworkAlpha);
        picture.draw(canvas);
      }
    }
    canvas.drawRect(0, 0, width, height, sideScrim);
    canvas.drawRect(0, 0, width, height, bottomScrim);
  }

  void show(OnDemand.Title title) {
    String backdrop = title == null ? "" : title.backdrop();
    String poster = title == null ? "" : title.artwork();
    if (wide.equals(backdrop) && cover.equals(poster)) return;
    if (pending != null) removeCallbacks(pending);
    pending = null;
    setTag(null);
    if (fade != null) fade.cancel();
    wide = backdrop;
    cover = poster;
    if (wide.isEmpty() && cover.isEmpty()) {
      setImageDrawable(null);
      return;
    }
    pending =
        () -> {
          pending = null;
          load(!wide.isEmpty());
        };
    postDelayed(pending, 85);
  }

  private void load(boolean landscape) {
    this.landscape = landscape;
    artworkAlpha = 0;
    artwork.bind(
        this,
        landscape ? wide : cover,
        landscape ? 1280 : 640,
        loaded -> {
          if (!loaded) {
            if (landscape && !cover.isEmpty() && !cover.equals(wide)) load(false);
            return;
          }
          getDrawable().mutate();
          if (!ValueAnimator.areAnimatorsEnabled()) {
            artworkAlpha = 255;
            invalidate();
            return;
          }
          fade = ValueAnimator.ofInt(0, 255);
          fade.setDuration(150);
          fade.addUpdateListener(
              animation -> {
                artworkAlpha = (Integer) animation.getAnimatedValue();
                invalidate();
              });
          fade.start();
        });
  }
}
