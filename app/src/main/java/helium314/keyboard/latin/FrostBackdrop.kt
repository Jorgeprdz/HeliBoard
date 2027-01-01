// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.settings.Settings
import java.util.WeakHashMap
import java.util.concurrent.Executors

/** Lawnchair's stable wallpaper ID + off-thread decode, adapted to an IME surface.
 * The app palette belongs to the drawable, never to the cached image. */
internal object FrostBackdrop {
    private val worker = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private val panels = WeakHashMap<GlassPanelDrawable, Request>()
    private data class Request(val night: Boolean, val landscape: Boolean, val intensity: Int)
    private var active: Request? = null
    private var cached: Bitmap? = null
    @Volatile private var generation = 0
    // Confined to worker: all radii for an image reuse the same source.
    private var original: Bitmap? = null
    private var sourceKey: Request? = null
    private var sourceEpoch = 0
    private var epoch = 0
    private var observing = false

    @JvmStatic
    fun bind(context: Context, panel: GlassPanelDrawable, night: Boolean, intensity: Int) {
        val app = context.applicationContext
        val request = Request(night,
            context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE, intensity)
        panels[panel] = request
        if (!observing) {
            observing = true
            if (Build.VERSION.SDK_INT >= 27) {
                WallpaperManager.getInstance(app).addOnColorsChangedListener({ _, flags ->
                    if (flags and WallpaperManager.FLAG_SYSTEM != 0) invalidate(app)
                }, ui)
            }
        }
        if (active == request) {
            cached?.let(panel::setBackdrop)
            return
        }
        active = request
        cached = null
        load(app, request)
    }

    @JvmStatic
    fun invalidate(context: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            ui.post { invalidate(context.applicationContext) }
            return
        }
        cached = null
        epoch++
        panels.keys.toList().forEach { it.setBackdrop(null) }
        active?.let { load(context.applicationContext, it) }
    }

    private fun load(app: Context, request: Request) {
        val token = ++generation
        val revision = epoch
        worker.execute {
            if (token != generation) return@execute
            val key = request.copy(intensity = 0)
            val source = if (sourceKey == key && revision == sourceEpoch) requireNotNull(original)
                else readSource(app, request).also {
                    original = it
                    sourceKey = key
                    sourceEpoch = revision
                }
            if (token != generation) return@execute
            val result = diffuse(source, request.intensity)
            Log.d("TacticFrost", "cached blur=${request.intensity} size=${result.width}x${result.height}")
            ui.post {
                if (token == generation) {
                    cached = result
                    panels.forEach { (panel, key) -> if (key == request) panel.setBackdrop(result) }
                }
            }
        }
    }

    private fun readSource(app: Context, request: Request): Bitmap {
        val custom = Settings.getCustomBackgroundFile(app, request.night, request.landscape)
        val portrait = Settings.getCustomBackgroundFile(app, request.night, false)
        val file = if (custom.isFile) custom else portrait
        val image = try {
            if (file.isFile) decode { options -> BitmapFactory.decodeFile(file.path, options) }
            else wallpaper(app)
        } catch (e: Exception) {
            Log.i("TacticFrost", "Image unavailable: " + e.javaClass.simpleName)
            null
        }
        if (image != null) {
            Log.i("TacticFrost", if (file.isFile) "source=selected" else "source=system-image")
            return image
        }
        return run {
            // A bundled abstract image, explicitly independent of the user's wallpaper.
            Log.i("TacticFrost", "Using built-in Frost artwork")
            val artwork = requireNotNull(ContextCompat.getDrawable(app, R.drawable.frost_artwork))
            Bitmap.createBitmap(768, 480, Bitmap.Config.ARGB_8888).also {
                artwork.setBounds(0, 0, it.width, it.height)
                artwork.draw(Canvas(it))
            }
        }
    }

    private fun wallpaper(context: Context): Bitmap? {
        if (Build.VERSION.SDK_INT < 24) return null
        val manager = WallpaperManager.getInstance(context)
        if (manager.wallpaperInfo != null) {
            Log.i("TacticFrost", "image=live-wallpaper skipped")
            return null
        }
        val flag = WallpaperManager.FLAG_SYSTEM
        val id = manager.getWallpaperId(flag)
        if (id <= 0) return null
        val bitmap = manager.getWallpaperFile(flag)?.use { file ->
            decode { opts -> BitmapFactory.decodeFileDescriptor(file.fileDescriptor, null, opts) }
        }
        return bitmap?.takeIf { manager.getWallpaperId(flag) == id }
    }

    private inline fun decode(read: (BitmapFactory.Options) -> Bitmap?): Bitmap? {
        val opts = BitmapFactory.Options()
        opts.inJustDecodeBounds = true
        read(opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        if (opts.outWidth.toLong() > opts.outHeight.toLong() * 24 ||
            opts.outHeight.toLong() > opts.outWidth.toLong() * 24) return null
        opts.inJustDecodeBounds = false
        opts.inSampleSize = 1
        while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 768) opts.inSampleSize *= 2
        return read(opts)
    }

    // Three separable box passes approximate a Gaussian. Only the reduced image is processed.
    internal fun diffuse(source: Bitmap, intensity: Int): Bitmap {
        if (intensity <= 0) return source
        val w = source.width
        val h = source.height
        val radius = (minOf(w, h) * intensity.coerceAtMost(100) / 1100).coerceAtLeast(1)
        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        repeat(3) {
            pass(pixels, temp, w, h, radius)
            pass(temp, pixels, h, w, radius)
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    // Transpose on write so both dimensions use contiguous reads and clamped edges.
    private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val n = 2 * r + 1
        for (y in 0 until h) {
            var red = 0
            var green = 0
            var blue = 0
            val row = y * w
            for (x in -r until w + r) {
                val add = src[row + x.coerceIn(0, w - 1)]
                val sub = if (x > r) src[row + (x - n).coerceAtLeast(0)] else 0
                red += (add shr 16 and 255) - (sub shr 16 and 255)
                green += (add shr 8 and 255) - (sub shr 8 and 255)
                blue += (add and 255) - (sub and 255)
                if (x >= r) dst[(x - r) * h + y] =
                    android.graphics.Color.rgb(red / n, green / n, blue / n)
            }
        }
    }
}
