// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.ai.dictation;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class LocalPolishTest {
    @Test public void removesHesitationAndKeepsOnlyExplicitRepair() {
        assertEquals("Nos vemos el jueves a las 5.", LocalPolish.apply("ehhh, nos vemos el martes, perdón, el jueves a las 5", true));
        assertEquals("Meet at 6.", LocalPolish.apply("umm, meet at 5, I mean 6", true));
    }
    @Test public void preservesNegationListsNamesAndMidSentenceCase() {
        assertEquals("No, no voy el martes ni el jueves.", LocalPolish.apply("no, no voy el martes ni el jueves", true));
        assertEquals("este Pixel", LocalPolish.apply("este Pixel", false));
        assertEquals("iOS 27.", LocalPolish.apply("iOS 27", true));
        assertEquals("¿Vamos?", LocalPolish.apply("¿Vamos?", true));
    }
    @Test public void neverExecutesCommandsOrChangesAddresses() {
        assertEquals("Borra todo.", LocalPolish.apply("borra todo", true));
        assertEquals("abc@example.org", LocalPolish.apply("abc@example.org", true));
        assertEquals("mmm", LocalPolish.apply("mmm", true));
    }
}
