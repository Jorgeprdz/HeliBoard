// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import kotlin.test.*

class ExtendedWordTest {
    @Test fun prefixAfterDigit() = assertEquals("abc123", ExtendedWord.prefix("voy abc123", "de"))
    @Test fun onlyReplaceSuffix() = assertEquals("demo", ExtendedWord.completion("a2","de","a2demo"))
    @Test fun noPredictionDuplicates() {
        assertEquals("", ExtendedWord.prefix("a2",""))
        assertNull(ExtendedWord.completion("a2","","a2demo"))
    }
    @Test fun noOtherPrefixes() {
        for (s in listOf("a3demo", "a2de", "a2de más", "a2de@host", "a2zz"))
            assertNull(ExtendedWord.completion("a2","de",s))
    }
    @Test fun preserveCaseInCompletion() {
        assertEquals("dEmo", ExtendedWord.completion("A2","dE","a2demo"))
    }
    @Test fun neverAutocorrectNumericSuffix() {
        assertFalse(ExtendedWord.allowCorrection(true, "A2"))
        assertFalse(ExtendedWord.allowCorrection(false, ""))
        assertTrue(ExtendedWord.allowCorrection(true, ""))
    }
    @Test fun bounded() {
        for (s in listOf("abc", "1".repeat(25), "me@mail1", "http://a2", ""))
            assertEquals("",ExtendedWord.prefix(s,"a"))
    }
}
