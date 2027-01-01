// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import androidx.core.graphics.ColorUtils;

/** A single inset outline for the strip, keys and bottom gesture area. */
final class GlassPanelDrawable extends Drawable {
    private final Paint backdrop = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Matrix crop = new Matrix();
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect frame = new Rect();
    private final RectF surface = new RectF();
    private final float density;
    private final int[] stops;
    private final boolean dark;
    private float radius;

    GlassPanelDrawable(float density, int top, int middle, int bottom, int alpha,
                       boolean dark) {
        this.density = density;
        this.dark = dark;
        stops = new int[] {
            ColorUtils.setAlphaComponent(top, alpha),
            ColorUtils.setAlphaComponent(middle, alpha),
            ColorUtils.setAlphaComponent(middle, alpha),
            ColorUtils.setAlphaComponent(bottom, alpha)
        };
        shadow.setStyle(Paint.Style.STROKE);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, density * .48f));
    }

    @Override protected void onBoundsChange(Rect bounds) {
        if (bounds.isEmpty()) return;
        // SemBlurInfo and the bitmap must clip to the same physical panel.
        frame.set(bounds);
        surface.set(frame);
        updateCrop();
        radius = Math.min(28f * density, Math.min(frame.width(), frame.height()) * .18f);
        fill.setShader(new LinearGradient(0, surface.top, 0, surface.bottom, stops,
                new float[]{0, .22f, .78f, 1}, Shader.TileMode.CLAMP));
        rim.setShader(new LinearGradient(surface.left, surface.top, surface.right, surface.bottom,
                new int[]{dark ? 0x66ffffff : 0xb0ffffff, 0x18ffffff, dark ? 0x3affffff : 0x33000000},
                null, Shader.TileMode.CLAMP));
    }

    // The parent paints this outside the panel clip. A few feathered strokes avoid a
    // software blur pass or a bitmap allocation each time the keyboard changes.
    void drawShadow(Canvas canvas) {
        if (frame.isEmpty()) return;
        int save = canvas.save();
        canvas.translate(0, .55f * density);
        for (int band = 4; band > 0; band--) {
            shadow.setStrokeWidth(band * .85f * density);
            shadow.setColor(Color.argb((dark ? 5 : 3) * (5 - band), 8, 10, 20));
            canvas.drawRoundRect(surface, radius, radius, shadow);
        }
        canvas.restoreToCount(save);
    }

    @Override public void getOutline(Outline outline) {
        outline.setRoundRect(frame, radius);
        outline.setAlpha(0f);
    }
    float cornerRadius() { return radius; }

    void useOpaqueTint() {
        for (int i = 0; i < stops.length; i++) stops[i] |= 0xff000000;
        onBoundsChange(getBounds());
    }

    // The matrix is applied to the photo alone, not to app colors, keys or labels.
    void setSaturation(int percent) {
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(percent / 50f);
        backdrop.setColorFilter(new ColorMatrixColorFilter(matrix));
        invalidateSelf();
    }

    private Bitmap image;

    void setBackdrop(Bitmap bitmap) {
        image = bitmap;
        backdrop.setShader(bitmap == null ? null :
                new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        updateCrop();
        invalidateSelf();
    }

    private void updateCrop() {
        if (!(backdrop.getShader() instanceof BitmapShader shader) || surface.isEmpty()) return;
        float scale = Math.max(surface.width() / image.getWidth(), surface.height() / image.getHeight());
        crop.setScale(scale, scale);
        crop.postTranslate(surface.centerX() - image.getWidth() * scale / 2f,
                surface.centerY() - image.getHeight() * scale / 2f);
        shader.setLocalMatrix(crop);
    }

    @Override public void draw(Canvas canvas) {
        if (backdrop.getShader() != null) canvas.drawRoundRect(surface, radius, radius, backdrop);
        canvas.drawRoundRect(surface, radius, radius, fill);
        canvas.drawRoundRect(surface, radius, radius, rim);
    }
    @Override public void setAlpha(int alpha) { backdrop.setAlpha(alpha); fill.setAlpha(alpha); rim.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { fill.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
