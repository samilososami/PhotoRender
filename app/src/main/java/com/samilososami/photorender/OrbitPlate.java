package com.samilososami.photorender;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import java.io.InputStream;
import java.lang.ref.WeakReference;

/** Original parametric teaching illustration, pre-rendered to avoid thousands of UI-thread draws. */
final class OrbitPlate extends View {
  private static WeakReference<Bitmap> lastPlate = new WeakReference<>(null);
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private final RectF dest = new RectF();
  private final Bitmap plate;
  static final int CARBON = 0xff171d1c;

  OrbitPlate(Context c) {
    super(c);
    setContentDescription(
        "Illustration: a luminous three-dimensional knot surrounded by a capture orbit.");
    Bitmap b = lastPlate.get();
    if (b == null) {
      try (InputStream is = c.getAssets().open("ui/orbit-plate.webp")) {
        b = BitmapFactory.decodeStream(is);
        if (b != null) lastPlate = new WeakReference<>(b);
      } catch (Exception ignored) {
        b = null;
      }
    }
    plate = b;
  }

  @Override
  protected void onSizeChanged(int w, int h, int ow, int oh) {
    super.onSizeChanged(w, h, ow, oh);
    if (plate == null || w <= 0 || h <= 0) return;
    float scale = Math.min(w / (float) plate.getWidth(), h / (float) plate.getHeight());
    float dw = plate.getWidth() * scale, dh = plate.getHeight() * scale;
    dest.set((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f);
  }

  @Override
  protected void onDraw(Canvas c) {
    super.onDraw(c);
    c.drawColor(CARBON);
    if (plate != null) c.drawBitmap(plate, null, dest, paint);
  }
}
