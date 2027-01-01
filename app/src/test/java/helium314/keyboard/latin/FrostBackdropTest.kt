// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FrostBackdropTest {
    @Test fun zeroBlurKeepsEveryPixel() {
        val source = Bitmap.createBitmap(41, 23, Bitmap.Config.ARGB_8888)
        source.setPixel(17, 11, Color.RED)
        assertTrue(FrostBackdrop.diffuse(source, 0) === source)
    }

    @Test fun tintOpacityIsIndependentOfRadius() {
        assertEquals(255, helium314.keyboard.latin.settings.IosGlassPreferences.panelAlpha(0))
        assertEquals(128, helium314.keyboard.latin.settings.IosGlassPreferences.panelAlpha(50))
        assertEquals(0, helium314.keyboard.latin.settings.IosGlassPreferences.panelAlpha(100))
    }

    @Test fun preservesUniformColorAtEveryEdge() {
        val source = Bitmap.createBitmap(73, 41, Bitmap.Config.ARGB_8888)
        source.eraseColor(0xffab5019.toInt())
        val result = FrostBackdrop.diffuse(source, 100)
        for (y in 0 until result.height) for (x in 0 until result.width)
            assertEquals(source.getPixel(x, y), result.getPixel(x, y))
    }

    @Test fun widerBlurSpreadsAnEdgeWithoutChangingSource() {
        val source = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.BLACK)
        for (x in 100 until 200) for (y in 0 until 120) source.setPixel(x, y, Color.WHITE)
        val medium = FrostBackdrop.diffuse(source, 50)
        val strong = FrostBackdrop.diffuse(source, 100)
        assertEquals(Color.BLACK, source.getPixel(94, 50))
        assertTrue(Color.red(medium.getPixel(94, 50)) > 0)
        assertTrue(Color.red(strong.getPixel(94, 50)) > Color.red(medium.getPixel(94, 50)))
        assertEquals(Color.WHITE, strong.getPixel(199, 119))
    }
}
