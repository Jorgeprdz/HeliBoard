// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.dictionary

import helium314.keyboard.latin.utils.ScriptUtils.defaultScript
import helium314.keyboard.latin.utils.ScriptUtils.script
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.SubtypeLocaleUtils
import helium314.keyboard.latin.utils.locale
import java.util.Locale

// Adapted from HeliBoard 2908e6c8 and a78f739f. Bind every locale as a query argument.
internal fun personalLocales(locale: Locale, variants: Boolean, system: List<Locale>, enabled: Set<Locale>): Pair<String, Array<String>> {
    val conditions = mutableListOf("(locale is NULL)")
    val args = mutableListOf<String>()
    fun include(value: String, children: Boolean) {
        conditions.add("(locale=?)")
        args.add(value)
        if (children) {
            conditions.add("(locale like ?)")
            args.add(value + "_%")
        }
    }
    if (locale.language.isNotEmpty() && locale.language != SubtypeLocaleUtils.NO_LANGUAGE) {
        if (locale.script() != locale.defaultScript || locale.script.isNotEmpty()) {
            include(locale.toString(), false)
        } else {
            val parts = locale.toString().split('_', limit = 3)
            parts.indices.forEach { i ->
                include(parts.take(i + 1).joinToString("_"), variants && i == parts.lastIndex && parts.size < 3)
            }
            if (locale.country.isNotEmpty()) system.distinctBy { it.toLanguageTag() }.forEach {
                if (it.language == locale.language && it.country.isNotEmpty() && it.country != locale.country
                    && it.script() == locale.script() && it !in enabled)
                    include(it.language + "_" + it.country, variants)
            }
        }
    }
    return conditions.joinToString(" or ") to args.toTypedArray()
}

fun personalRequest(locale: Locale, variants: Boolean) = personalLocales(locale, variants,
    SubtypeSettings.getSystemLocales(), SubtypeSettings.getEnabledSubtypes(true).map { it.locale() }.toSet())
