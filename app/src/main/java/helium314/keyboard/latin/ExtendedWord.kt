// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

/** Only the composing suffix may be replaced. Never reinsert the committed prefix. */
internal object ExtendedWord {
    fun prefix(committed: CharSequence, typed: String): String {
        if (typed.isEmpty() || typed.length > 32 || typed.any { !it.isLetter() }) return ""
        val end = committed.length
        var start = end
        while (start > 0 && committed[start - 1].isLetterOrDigit()) {
            if (end - start >= 24) return ""
            start--
        }
        if (start == end || !committed[end - 1].isDigit()) return ""
        if (start > 0 && !committed[start - 1].isWhitespace()) return ""
        return committed.subSequence(start, end).toString()
    }

    fun completion(prefix: String, typed: String, candidate: String): String? {
        if (prefix.isEmpty() || typed.isEmpty() || !candidate.startsWith(prefix + typed, ignoreCase = true)) return null
        val suffix = candidate.drop(prefix.length)
        return suffix.takeIf { it.length > typed.length && it.all(Char::isLetterOrDigit) }
    }
}
