// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

/** Keep recent contexts only. Dictionary lookup must never block an editor change. */
internal class PredictionCache<K, V : Any>(private val limit: Int) {
    private val entries = LinkedHashMap<K, V>(16, 0.75f, true)
    private var generation = 0L

    @Synchronized fun clear() {
        generation++
        entries.clear()
    }

    fun getOrLoad(key: K, load: () -> V): V {
        val started = synchronized(this) {
            entries[key]?.let { return it }
            generation
        }
        val value = load()
        synchronized(this) {
            if (started == generation) {
                entries[key] = value
                if (entries.size > limit) entries.remove(entries.keys.first())
            }
        }
        return value
    }
}
