// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.ai.panels;
import android.widget.Button;
import android.view.View;
import android.view.ViewGroup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class WritingToolsPanelTest {
    private void collect(View v, Map<String, Button> buttons) {
        if (v instanceof Button) buttons.put(((Button)v).getText().toString(), (Button)v);
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)v;
            for (int i=0; i<group.getChildCount(); i++) collect(group.getChildAt(i), buttons);
        }
    }
    @Test public void toolsNeedSelectionAndConsentAndOnlyDispatchOnce() {
        for (int state = 0; state < 5; state++) {
            List<String> sent = new ArrayList<>();
            Map<String,Button> buttons = new HashMap<>();
            WritingToolsPanel panel = new WritingToolsPanel(RuntimeEnvironment.getApplication(),
                    (state & 1) != 0, (state & 2) != 0, state == 4, sent::add);
            collect(panel, buttons);
            assertTrue(sent.isEmpty());
            if (state == 4) { assertFalse(buttons.containsKey("Corregir")); continue; }
            for (String label : Arrays.asList("Corregir","Gramática","Claridad","Reescribir","Acortar","Ampliar","Resumir","Traducir","Responder"))
                assertEquals(state == 3, buttons.get(label).isEnabled());
            if (state == 3) {
                buttons.get("Responder").performClick();
                buttons.get("Responder").performClick();
                assertEquals(Collections.singletonList("Respuesta"), sent);
            }
        }
    }
}
