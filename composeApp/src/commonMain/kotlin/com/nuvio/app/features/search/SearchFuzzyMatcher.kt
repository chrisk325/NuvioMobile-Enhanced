package com.nuvio.app.features.search

import kotlin.math.max
import kotlin.math.min

/**
 * Typo-tolerant matching for search suggestions.
 *
 * TMDB (and most media servers) only match what was typed exactly, so "avenfers", "avvenger" or
 * "avender" find nothing. [fallbackQueries] produces a few looser queries to fetch candidates with,
 * and [distance] decides which candidate titles are close enough to what the user typed.
 */
internal object SearchFuzzyMatcher {

    /** Normalizes for comparison: lowercase, letters/digits only, single spaces. */
    fun normalize(value: String): String = buildString {
        var lastWasSpace = true
        value.lowercase().forEach { char ->
            if (char.isLetterOrDigit()) {
                append(char)
                lastWasSpace = false
            } else if (!lastWasSpace) {
                append(' ')
                lastWasSpace = true
            }
        }
    }.trimEnd()

    /** Typos allowed for a query of this many characters. */
    fun allowedTypos(query: String): Int {
        val length = normalize(query).length
        return when {
            length < 4 -> 0
            length < 7 -> 1
            else -> 2
        }
    }

    /**
     * Smallest edit distance between [query] and any part of [title] that starts at a word boundary,
     * so the query can match a title prefix ("avender" -> "Avengers: Endgame") or a later word
     * ("spidr" -> "The Amazing Spider-Man"). 0 means the title already contains the query.
     */
    fun distance(query: String, title: String): Int {
        val q = normalize(query)
        val t = normalize(title)
        if (q.isEmpty() || t.isEmpty()) return Int.MAX_VALUE
        if (t.contains(q)) return 0

        var best = Int.MAX_VALUE
        val starts = buildList {
            add(0)
            t.forEachIndexed { index, char -> if (char == ' ' && index + 1 < t.length) add(index + 1) }
        }
        for (start in starts) {
            val remaining = t.length - start
            // Compare against slices a couple of characters shorter/longer than the query, which
            // covers a missing, extra or swapped letter.
            val minLength = max(1, q.length - 2)
            val maxLength = min(remaining, q.length + 2)
            for (length in minLength..maxLength) {
                best = min(best, damerauLevenshtein(q, t.substring(start, start + length)))
                if (best == 0) return 0
            }
        }
        return best
    }

    /** True when [title] is within the allowed number of typos of [query]. */
    fun matches(query: String, title: String): Boolean = distance(query, title) <= allowedTypos(query)

    /**
     * Looser queries to send to TMDB when the typed query finds nothing close. Results from these are
     * then filtered with [matches], so a broad query like "aven" only contributes Avengers-like titles.
     *
     * - doubled letters collapsed ("avvenger" -> "avenger")
     * - a shorter prefix, which TMDB matches as a word prefix ("avenfers" -> "aven")
     * - the first three letters, for a typo early on ("spidr man" -> "spi")
     *
     * At most three extra requests; they only run when the typed query finds nothing close.
     */
    fun fallbackQueries(query: String): List<String> {
        val q = normalize(query)
        if (q.length < 4) return emptyList()
        val collapsed = buildString {
            q.forEachIndexed { index, char -> if (index == 0 || char != q[index - 1] || char.isDigit()) append(char) }
        }
        val shortPrefixLength = max(3, (q.length * 0.6).toInt()).coerceAtMost(q.length - 1)
        return listOf(
            collapsed,
            q.take(shortPrefixLength).trimEnd(),
            q.take(3),
        )
            .filter { it.length >= 3 && it != q }
            .distinct()
    }

    /** Optimal string alignment distance (Damerau-Levenshtein with adjacent transpositions). */
    fun damerauLevenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val rows = a.length + 1
        val cols = b.length + 1
        val d = Array(rows) { IntArray(cols) }
        for (i in 0 until rows) d[i][0] = i
        for (j in 0 until cols) d[0][j] = j
        for (i in 1 until rows) {
            for (j in 1 until cols) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var value = min(min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    value = min(value, d[i - 2][j - 2] + 1)
                }
                d[i][j] = value
            }
        }
        return d[a.length][b.length]
    }
}
