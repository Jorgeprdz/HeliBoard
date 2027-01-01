/* SPDX-License-Identifier: GPL-3.0-only */
package helium314.keyboard.latin.settings;

import android.content.SharedPreferences;

/** Preferences owned by the iOS Glass layer, kept separate from upstream HeliBoard settings. */
public final class IosGlassPreferences {
    public static final String PREF_HAPTIC_STRENGTH = "ios_glass_haptic_strength";
    public static final int DEFAULT_HAPTIC_STRENGTH = 82;

    public static final String PREF_BLUR_INTENSITY = "ios_glass_blur_intensity";
    public static final int DEFAULT_BLUR_INTENSITY = 50;
    public static final String PREF_TRANSPARENCY = "ios_glass_panel_transparency";
    public static final int DEFAULT_TRANSPARENCY = 75;
    public static final String PREF_IMAGE_MODE = "tactic_frost_image_mode";
    public static final String PREF_SATURATION = "tactic_frost_saturation";
    public static final int DEFAULT_SATURATION = 55;
    public static final String PREF_GRADIENT_INTENSITY = "ios_glass_gradient_intensity";
    public static final int DEFAULT_GRADIENT_INTENSITY = 29;
    // Compatibility aliases used by the Tactic glass renderer.
    public static final String PREF_GRADIENT = "ios_glass_panel_gradient";
    public static final int DEFAULT_GRADIENT = DEFAULT_GRADIENT_INTENSITY;
    public static final int MAX_TRANSPARENCY = 100;
    private static final int MIN_BLUR_INTENSITY = 0;
    private static final int MAX_BLUR_INTENSITY = 100;
    private static final int MIN_BLUR_RADIUS_DP = 0;
    private static final int MAX_BLUR_RADIUS_DP = 48;

    private IosGlassPreferences() {}

    public static int getBlurIntensity(final SharedPreferences prefs) {
        final int value = prefs.getInt(PREF_BLUR_INTENSITY, DEFAULT_BLUR_INTENSITY);
        return Math.max(MIN_BLUR_INTENSITY, Math.min(MAX_BLUR_INTENSITY, value));
    }

    public static int getTransparency(final SharedPreferences prefs) {
        final int value = prefs.getInt(PREF_TRANSPARENCY, DEFAULT_TRANSPARENCY);
        return Math.max(0, Math.min(100, value));
    }

    public static int getGradientIntensity(final SharedPreferences prefs) {
        final int value = prefs.getInt(PREF_GRADIENT_INTENSITY, DEFAULT_GRADIENT_INTENSITY);
        return Math.max(0, Math.min(100, value));
    }

    public static int getSaturation(final SharedPreferences prefs) {
        return Math.max(0, Math.min(100, prefs.getInt(PREF_SATURATION, DEFAULT_SATURATION)));
    }

    /** Only the tint responds to transparency. Background and key legends stay independent. */
    public static int panelAlpha(final int transparency) {
        return Math.round(255f * (1f - Math.max(0, Math.min(100, transparency)) / 100f));
    }

    /** Maps the user-facing 0..100 control to 0..48dp Samsung blur; 0% is truly off. */
    public static int resolveBlurRadiusDp(final SharedPreferences prefs) {
        return blurRadiusDp(getBlurIntensity(prefs));
    }

    public static int blurRadiusDp(final int percent) {
        final float fraction = Math.max(0, Math.min(100, percent)) / 100.0f;
        return Math.round(MIN_BLUR_RADIUS_DP
                + fraction * (MAX_BLUR_RADIUS_DP - MIN_BLUR_RADIUS_DP));
    }

    /** Maps transparency control to panel opacity: 0 is solid, 100 is clear. */
    public static int resolveSurfaceAlpha(final SharedPreferences prefs) {
        return panelAlpha(getTransparency(prefs));
    }
}
