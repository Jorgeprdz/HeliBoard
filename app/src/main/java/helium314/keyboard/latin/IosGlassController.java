/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package helium314.keyboard.latin;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.Window;

import androidx.core.graphics.ColorUtils;

import helium314.keyboard.keyboard.KeyboardTheme;
import helium314.keyboard.latin.common.ColorType;
import helium314.keyboard.latin.common.Colors;
import helium314.keyboard.latin.common.dynamic.MonetKeyboardColors;
import helium314.keyboard.latin.settings.IosGlassPreferences;
import helium314.keyboard.latin.settings.Settings;
import helium314.keyboard.latin.utils.KtxKt;

/** Applies the iOS-inspired adaptive frosted surface used by the Jorgeprdz HeliBoard fork. */
public final class IosGlassController {
    private static final String PREF_VISUAL_PROFILE_V4 = "ios_glass_visual_profile_v4";
    private static final String PREF_DYNAMIC_PALETTE_V5 = "ios_glass_dynamic_palette_v5";

    private IosGlassController() {}

    public static void apply(final View inputView, final View keyboardPanel) {
        if (inputView == null || keyboardPanel == null) {
            return;
        }

        ensureVisualProfile(inputView.getContext());

        // The IME root must stay transparent. Otherwise the rectangular SoftInputWindow/inputArea
        // leaks through around the rounded panel and produces white corner wedges.
        inputView.setBackgroundColor(Color.TRANSPARENT);

        final boolean dark = isNightMode(inputView.getResources().getConfiguration());
        final Colors colors = Settings.getValues().mColors;
        final boolean appPalette = colors instanceof MonetKeyboardColors
                && ((MonetKeyboardColors) colors).isByAppPaletteBound();
        final int base = appPalette ? colors.get(ColorType.MAIN_BACKGROUND)
                : dark ? Color.rgb(31, 31, 33) : Color.rgb(242, 242, 247);
        // Only the backing surface is translucent. Keycaps and legends stay opaque.
        final SharedPreferences prefs = KtxKt.prefs(inputView.getContext());
        final FrostValues values = FrostSession.values(prefs);
        final int alpha = IosGlassPreferences.panelAlpha(values.getTransparency());
        final float strength = Math.min(100, Math.max(0, prefs.getInt(
                IosGlassPreferences.PREF_GRADIENT, IosGlassPreferences.DEFAULT_GRADIENT))) / 100f;
        // Reuse the selected scheme's primary (also the action key). It has already
        // been resolved for the bound editor and family. Never sample another icon here.
        final int primary = colors.get(ColorType.ACTION_KEY_BACKGROUND);
        final int accent = colors.get(ColorType.FUNCTIONAL_KEY_BACKGROUND);
        final int middle = ColorUtils.blendARGB(base, accent, dark ? .12f : .24f);
        final int resting = ColorUtils.blendARGB(middle, accent, strength * (dark ? .19f : .52f));
        final int intensity = values.getBlur();
        final float density = inputView.getResources().getDisplayMetrics().density;
        final GlassPanelDrawable panel = new GlassPanelDrawable(density, resting, alpha,
                dark);
        panel.setSaturation(values.getSaturation());
        panel.setBounds(0, 0, keyboardPanel.getWidth(), keyboardPanel.getHeight());
        keyboardPanel.setBackground(panel);

        // Same principle used by modern BlurView integrations: clip the rendered surface to the
        // rounded background so neither children nor blur/tint spill into the transparent corners.
        keyboardPanel.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        keyboardPanel.setClipToOutline(true);

        if (inputView instanceof InputView ime && ime.frostVisible) {
            final boolean night = dark && prefs.getBoolean(Settings.PREF_THEME_DAY_NIGHT, true);
            final boolean reduced = SamsungFrost.INSTANCE.reduced(inputView.getContext());
            final int radius = Math.round(IosGlassPreferences.blurRadiusDp(intensity)
                    * inputView.getResources().getDisplayMetrics().density);
            final boolean live = !reduced && !values.getImageMode() && SamsungFrost.INSTANCE.getAvailable();
            final boolean clear = live && intensity == 0;
            ime.nativeFrost = live && intensity > 0 &&
                    SamsungFrost.INSTANCE.apply(ime.blurLayerFor(keyboardPanel, panel.cornerRadius()),
                            radius, panel.cornerRadius());
            if (!ime.nativeFrost) {
                ime.endLiveBlur();
            } else if (appPalette) {
                panel.setAppTint(primary);
            }
            FrostSession.shown(ime, ime.nativeFrost, reduced, clear);
            if (!ime.nativeFrost) {
                if (reduced) {
                    android.util.Log.i("TacticFrost", "route=opaque reduced=true");
                    panel.useOpaqueTint();
                } else if (clear) {
                    android.util.Log.i("TacticFrost", "route=clear radiusPx=0");
                } else {
                    android.util.Log.i("TacticFrost", "route=image intensity=" + intensity);
                    FrostBackdrop.bind(inputView.getContext(), panel, night, intensity);
                }
            }
        }
    }

    /**
     * Keep every layer outside the rounded keyboard panel transparent. SoftInputWindow uses a
     * rectangular inputArea even though the visible keyboard is rounded, so an opaque decor or
     * inputArea shows up as white wedges at the corners.
     */
    public static void prepareWindow(final LatinIME service, final View inputView) {
        if (service == null || inputView == null || service.getWindow() == null) {
            return;
        }
        try {
            final Window window = service.getWindow().getWindow();
            if (window == null) {
                return;
            }
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            final View decor = window.getDecorView();
            if (decor != null) {
                decor.setBackgroundColor(Color.TRANSPARENT);
            }
            final View inputArea = window.findViewById(android.R.id.inputArea);
            if (inputArea != null) {
                inputArea.setBackgroundColor(Color.TRANSPARENT);
            }
            inputView.setBackgroundColor(Color.TRANSPARENT);
        } catch (RuntimeException ignored) {
            // Transparency is a visual enhancement; never make the IME unusable if an OEM rejects it.
        }
    }

    /**
     * One-shot visual migration. It only changes theme presentation flags; keyboard features and
     * behavioral preferences remain untouched and subsequent user theme changes are respected.
     */
    private static void ensureVisualProfile(final Context context) {
        final SharedPreferences prefs = KtxKt.prefs(context);
        // Restore the per-app dynamic palette after the old Glass migration had forced
        // light/dark colors. Glass must tint from the active app palette, never replace it.
        if (!prefs.getBoolean(PREF_DYNAMIC_PALETTE_V5, false)) {
            prefs.edit()
                    .putString(Settings.PREF_THEME_COLORS, KeyboardTheme.THEME_DYNAMIC)
                    .putString(Settings.PREF_THEME_COLORS_NIGHT, KeyboardTheme.THEME_DYNAMIC)
                    .putBoolean(PREF_DYNAMIC_PALETTE_V5, true)
                    .apply();
        }
        if (prefs.getBoolean(PREF_VISUAL_PROFILE_V4, false)) {
            return;
        }
        prefs.edit()
                .putString(Settings.PREF_THEME_STYLE, KeyboardTheme.STYLE_MATERIAL)
                .putBoolean(Settings.PREF_THEME_DAY_NIGHT, true)
                // Logical borders keep normal/functional/action color roles separate. The iOS
                // drawable itself has no hard outline, so this does not reintroduce Material borders.
                .putBoolean(Settings.PREF_THEME_KEY_BORDERS, true)
                .putBoolean(PREF_VISUAL_PROFILE_V4, true)
                .apply();
    }

    private static boolean isNightMode(final Configuration configuration) {
        return (configuration.uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

}
