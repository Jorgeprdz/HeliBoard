// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import kotlin.test.Test
import kotlin.test.assertEquals

class PredictionCacheTest {
    @Test fun evictsLeastRecentlyUsedContext() {
        val cache = PredictionCache<String, Int>(2)
        cache.getOrLoad("a") { 1 }
        cache.getOrLoad("b") { 2 }
        assertEquals(1, cache.getOrLoad("a") { 3 })
        cache.getOrLoad("c") { 4 }
        assertEquals(5, cache.getOrLoad("b") { 5 })
    }

    @Test fun lateLookupCannotRepopulateAfterEditorChange() {
        val cache = PredictionCache<String, Int>(2)
        cache.getOrLoad("hola") {
            cache.clear()
            cache.getOrLoad("hola") { 2 }
            1
        }
        assertEquals(2, cache.getOrLoad("hola") { 3 })
    }
}
