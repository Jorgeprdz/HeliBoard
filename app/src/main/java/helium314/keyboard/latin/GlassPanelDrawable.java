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
    private final RectF stroke = new RectF();
    private final int tint;
    private boolean opaque;
    private final boolean dark;
    private float radius;

    GlassPanelDrawable(float density, int color, int alpha, boolean dark) {
        this.density = density;
        this.dark = dark;
        tint = ColorUtils.setAlphaComponent(color, alpha);
        fill.setColor(tint);
        shadow.setStyle(Paint.Style.STROKE);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(density);
        // Only a low-alpha reflection. A stroke in the app's primary looks like
        // a second frame and can disappear against dark content with light keys.
        rim.setColor(Color.argb(dark ? 19 : 15, 255, 255, 255));
    }

    @Override protected void onBoundsChange(Rect bounds) {
        if (bounds.isEmpty()) return;
        // SemBlurInfo and the bitmap must clip to the same physical panel.
        frame.set(bounds);
        surface.set(frame);
        updateCrop();
        radius = Math.min(28f * density, Math.min(frame.width(), frame.height()) * .18f);
        // A stroke straddles its path. Insetting the centre by half its width
        // keeps a full dp inside the clip, including the screen and gesture edges.
        stroke.set(surface);
        stroke.inset(density / 2f, density / 2f);
    }

    // Paint after the children in the parent. The IME may reach all four screen limits,
    // so put the penumbra *inside* the perimeter instead of losing it outside the window.
    void drawEdge(Canvas canvas) {
        if (stroke.isEmpty()) return;
        // Limit the shadow to a soft contact at the inside of the rim; no dark halo.
        float spread = density * 2f;
        float offset = density + spread / 2f;
        shadow.setStrokeWidth(spread);
        shadow.setColor(Color.argb(dark ? 12 : 9, 0, 0, 0));
        float inner = Math.max(0f, radius - offset);
        canvas.drawRoundRect(surface.left + offset, surface.top + offset,
                surface.right - offset, surface.bottom - offset, inner, inner, shadow);
        float corner = Math.max(0f, radius - density * .5f);
        canvas.drawRoundRect(stroke, corner, corner, rim);
    }

    @Override public void getOutline(Outline outline) {
        outline.setRoundRect(frame, radius);
        outline.setAlpha(0f);
    }
    float cornerRadius() { return radius; }

    // Only the panel uses this paint, above the native blur and below its children.
    // Use the app's own primary tone, not a raw bright icon behind the suggestion labels.
    void setAppTint(int primary) {
        final int color = ColorUtils.blendARGB(tint | 0xff000000, primary | 0xff000000, dark ? .40f : .51f);
        fill.setColor(ColorUtils.setAlphaComponent(color, Color.alpha(tint)));
        invalidateSelf();
    }

    void useOpaqueTint() {
        opaque = true;
        fill.setColor(tint | 0xff000000);
        invalidateSelf();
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
    }
    @Override public void setAlpha(int alpha) {
        backdrop.setAlpha(alpha);
        fill.setAlpha(opaque ? alpha : Math.round(alpha * Color.alpha(tint) / 255f));
        invalidateSelf();
    }
    @Override public void setColorFilter(ColorFilter filter) { fill.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
