// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.ai.dictation;

import helium314.keyboard.keyboard.KeyboardSwitcher;
import helium314.keyboard.latin.LatinIME;
import helium314.keyboard.latin.ai.AiKeyboardAssistant;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class VoicePanelLifecycleTest {
    @Test public void mountingVoicePanelDoesNotEndItsOwnSession() {
        LatinIME ime = Robolectric.buildService(LatinIME.class).get();
        AiKeyboardAssistant assistant = mock(AiKeyboardAssistant.class);
        KeyboardSwitcher switcher = mock(KeyboardSwitcher.class);
        ReflectionHelpers.setField(ime, "mAiKeyboardAssistant", assistant);
        ReflectionHelpers.setField(ime, "mKeyboardSwitcher", switcher);
        for (int i = 0; i < 3; i++) {
            DictationPanel panel = new DictationPanel(ime, mock(DictationPanel.Actions.class));
            ime.showInternalInputPanel(panel);
            verify(switcher).showInternalInputPanel(panel);
            ime.closeInternalInputPanel();
        }
        verify(assistant, never()).onNewEditor();
        verify(switcher, times(3)).closeInternalInputPanel();
    }
}
