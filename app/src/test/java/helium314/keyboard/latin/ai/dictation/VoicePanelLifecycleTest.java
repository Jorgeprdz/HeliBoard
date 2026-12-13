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
    @Test public void spectrumDistinguishesSilenceAndVoiceBand(){
        byte[] samples=new byte[1024];
        for(float x:RamblrAudioCapture.spectrum(samples,1024)) org.junit.Assert.assertEquals(0f,x,0f);
        for(int i=0;i<512;i++){
            int sample=(int)(12000*Math.sin(2*Math.PI*110*i/16000));
            samples[2*i]=(byte)sample;
            samples[2*i+1]=(byte)(sample>>8);
        }
        float[] levels=RamblrAudioCapture.spectrum(samples,1024);
        org.junit.Assert.assertTrue(levels[0]>levels[21]);
    }
    @Test public void stopAboveScrollingContentFinishesRecording() {
        LatinIME ime = Robolectric.buildService(LatinIME.class).get();
        DictationPanel.Actions actions = mock(DictationPanel.Actions.class);
        DictationPanel panel = new DictationPanel(ime, actions);
        panel.listening(false);
        android.view.ViewGroup controls = (android.view.ViewGroup) panel.getChildAt(1);
        controls.getChildAt(0).performClick();
        verify(actions).finish();
        panel.processing();
    }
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
