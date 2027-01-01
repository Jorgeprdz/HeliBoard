// SPDX-License-Identifier: GPL-3.0-only
// Samsung window-mode adapter based on FrostedGlassHelper.kt (FrostKeys contributors).
// https://github.com/AshwinSoni-01/FrostKeys/blob/da5b95db213f5f99e4d0ffce5e6744e16e25869e/app/src/main/java/helium314/keyboard/latin/FrostedGlassHelper.kt
package helium314.keyboard.latin

import android.content.Context
import android.graphics.Color
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.View
import java.lang.reflect.Method

/** Window mode affects only the backdrop. Never put a RenderEffect on the key hierarchy. */
internal object SamsungFrost {
    private const val TAG = "TacticFrost"
    private const val REDUCE = "accessibility_reduce_transparency"

    private fun Class<*>.method(name: String, vararg parameters: Class<*>): Method {
        for (candidate in listOf(name, "hidden_$name")) {
            try {
                return getMethod(candidate, *parameters)
            } catch (_: NoSuchMethodException) {
                // One UI exposes different public names on different platform versions.
            }
        }
        throw NoSuchMethodException(name)
    }

    private class Api {
        val info = Class.forName("android.view.SemBlurInfo")
        val builder = Class.forName("android.view.SemBlurInfo\$Builder")
        val create = builder.getConstructor(Integer.TYPE)
        val radius = builder.method("setRadius", Integer.TYPE)
        val tint = builder.method("setBackgroundColor", Integer.TYPE)
        val corner = builder.method("setBackgroundCornerRadius", java.lang.Float.TYPE)
        val build = builder.method("build")
        val apply = View::class.java.method("semSetBlurInfo", info)
    }

    private val api: Api? by lazy {
        if (Build.VERSION.SDK_INT < 31 || !Build.MANUFACTURER.equals("samsung", true)) null
        else try {
            Api().also { Log.i(TAG, "sem_api=true method=${it.apply.name}") }
        } catch (e: Exception) {
            Log.i(TAG, "sem_api=false type=${e.javaClass.simpleName}")
            null
        } catch (_: LinkageError) {
            Log.i(TAG, "sem_api=false type=linkage")
            null
        }
    }

    val available get() = api != null

    fun reduced(context: Context): Boolean = try {
        val resolver = context.contentResolver
        Settings.Global.getInt(resolver, REDUCE, 0) == 1 ||
            Settings.System.getInt(resolver, REDUCE, 0) == 1
    } catch (_: SecurityException) {
        false
    }

    fun apply(panel: View, radiusPx: Int, cornerPx: Float): Boolean {
        val methods = api ?: return false
        if (!panel.isAttachedToWindow || !panel.isHardwareAccelerated) return false
        return try {
            val builder = methods.create.newInstance(0) // BLUR_MODE_WINDOW, never captured mode
            methods.radius.invoke(builder, radiusPx)
            methods.tint.invoke(builder, Color.TRANSPARENT)
            methods.corner.invoke(builder, cornerPx)
            val effect = methods.build.invoke(builder) ?: return false
            val result = methods.apply.invoke(panel, effect)
            if (result == false) return false
            panel.invalidate()
            Log.i(TAG, "route=sem radiusPx=$radiusPx accepted=true visual=unverified")
            true
        } catch (e: Exception) {
            Log.i(TAG, "sem accepted=false type=${(e.cause ?: e).javaClass.simpleName}")
            clear(panel)
            false
        }
    }

    fun clear(panel: View) {
        val methods = api ?: return
        try {
            methods.apply.invoke(panel, null as Any?)
            panel.invalidate()
            Log.i(TAG, "sem cleared")
        } catch (e: Exception) {
            Log.w(TAG, "sem clear failed: ${e.javaClass.simpleName}")
        }
    }
}
