// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.SharedPreferences
import android.view.View
import helium314.keyboard.latin.settings.IosGlassPreferences as Glass
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class FrostValues(
    val blur: Int = Glass.DEFAULT_BLUR_INTENSITY,
    val transparency: Int = Glass.DEFAULT_TRANSPARENCY,
    val saturation: Int = Glass.DEFAULT_SATURATION,
    val imageMode: Boolean = false,
) {
    fun save(prefs: SharedPreferences) {
        prefs.edit().putInt(Glass.PREF_BLUR_INTENSITY, blur)
            .putInt(Glass.PREF_TRANSPARENCY, transparency)
            .putInt(Glass.PREF_SATURATION, saturation)
            .putBoolean(Glass.PREF_IMAGE_MODE, imageMode).apply()
    }

    companion object {
        fun read(prefs: SharedPreferences) = FrostValues(
            Glass.getBlurIntensity(prefs), Glass.getTransparency(prefs), Glass.getSaturation(prefs),
            prefs.getBoolean(Glass.PREF_IMAGE_MODE, false)
        )
    }
}

/** The settings screen and IME share a process. Preview the real panel, never the key content. */
internal object FrostSession {
    enum class Route { IDLE, SAMSUNG, IMAGE, REDUCED, CLEAR }
    private val current = MutableStateFlow(Route.IDLE)
    val route = current.asStateFlow()
    private var target = WeakReference<InputView>(null)
    private var draft: FrostValues? = null

    @JvmStatic fun values(prefs: SharedPreferences) = draft ?: FrostValues.read(prefs)

    @JvmStatic fun shown(view: InputView, native: Boolean, reduced: Boolean, clear: Boolean) {
        target = WeakReference(view)
        current.value = when {
            reduced -> Route.REDUCED
            clear -> Route.CLEAR
            native -> Route.SAMSUNG
            else -> Route.IMAGE
        }
    }

    @JvmStatic fun hidden(view: InputView) {
        if (target.get() !== view) return
        target.clear()
        current.value = Route.IDLE
    }

    fun preview(values: FrostValues?) {
        draft = values
        val view = target.get() ?: return
        if (!view.isAttachedToWindow || !view.frostVisible) return
        val panel = view.findViewById<View>(R.id.main_keyboard_frame) ?: return
        IosGlassController.apply(view, panel)
    }
}
