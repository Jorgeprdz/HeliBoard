// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.suggestions

import android.widget.ImageButton
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.common.ColorType
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ToolbarStartupTest {
    @Test fun arrowCanReceivePaletteBeforeDrawableExists() {
        val button = ImageButton(RuntimeEnvironment.getApplication())
        val colors = Mockito.mock(Colors::class.java)
        Mockito.`when`(colors.get(ColorType.TOOL_BAR_KEY)).thenReturn(0xff5577cc.toInt())
        button.setImageDrawable(null)
        SuggestionStripView.tintExpandButton(button, colors)
        assertNull(button.drawable)
        button.setImageDrawable(android.graphics.drawable.ColorDrawable(-1))
        assertNotNull(button.colorFilter)
    }
}
