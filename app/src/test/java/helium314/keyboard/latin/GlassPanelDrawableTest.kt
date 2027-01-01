// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.robolectric.annotation.GraphicsMode
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlassPanelDrawableTest {
    private fun material(accent: Int, opacity: Int = 128): Bitmap {
        // Three physical pixels per dp. Test the whole IME with a uniform source.
        val bitmap = Bitmap.createBitmap(540, 384, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val panel = GlassPanelDrawable(3f, Color.WHITE, opacity, false)
        panel.setBounds(0, 0, bitmap.width, bitmap.height)
        panel.setAppTint(accent)
        panel.draw(canvas)
        panel.drawEdge(canvas)
        return bitmap
    }

    @Test fun oneMaterialCoversStripKeysAndGestureArea() {
        val panel = material(Color.MAGENTA)
        val sample = panel.getPixel(270, 46)
        assertEquals(128, Color.alpha(sample))
        assertTrue(Color.red(sample) > Color.green(sample))
        for (y in listOf(47, 191, 331)) {
            for (x in listOf(103, 270, 435)) assertEquals(sample, panel.getPixel(x, y))
        }
        val other = material(Color.GREEN)
        assertTrue(Color.green(other.getPixel(270, 191)) > Color.red(other.getPixel(270, 191)))
        assertEquals(0, Color.alpha(material(Color.BLUE, 0).getPixel(270, 191)))
    }

    @Test fun strokeIsInsideAllFourEdgesOfTheClip() {
        val bitmap = material(Color.BLUE, 0)
        val edge = Color.alpha(bitmap.getPixel(270, 1))
        assertTrue(edge in 10..24)
        for (offset in 0..2) {
            for ((x, y) in listOf(270 to offset, 270 to 383 - offset, offset to 192, 539 - offset to 192))
                assertEquals(edge, Color.alpha(bitmap.getPixel(x, y)))
        }
        assertEquals(0, Color.alpha(bitmap.getPixel(0, 0)))
        assertEquals(0, Color.alpha(bitmap.getPixel(539, 383)))
    }
}
