// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.dictionary
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PersonalLocalesTest {
    private val mx = Locale.forLanguageTag("es-MX")
    private val es = Locale.forLanguageTag("es-ES")
    @Test fun secondaryRegion() {
        val (sql, args) = personalLocales(mx, true, listOf(es, Locale.US), emptySet())
        assertEquals(listOf("es", "es_MX", "es_MX_%", "es_ES", "es_ES_%"),args.toList())
        assertEquals(args.size, sql.count { it == '?' })
    }
    @Test fun activeRegionHasOwnDictionary() {
        assertEquals(listOf("es", "es_MX"),personalLocales(mx,false,listOf(es),setOf(es)).second.toList())
    }
    @Test fun noLanguage() {
        assertTrue(personalLocales(Locale.ROOT,true,listOf(es),emptySet()).second.isEmpty())
    }
    @Test fun respectExplicitScript() {
        val sr = Locale.forLanguageTag("sr-Latn")
        assertEquals(listOf(sr.toString()),personalLocales(sr,true,emptyList(),emptySet()).second.toList())
    }
}
