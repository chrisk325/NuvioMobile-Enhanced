package com.nuvio.app.features.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchFuzzyMatcherTest {

    @Test
    fun `misspelled queries match the intended title`() {
        listOf("avenfers", "avvenger", "avender").forEach { typo ->
            assertTrue(SearchFuzzyMatcher.matches(typo, "Avengers: Endgame"), typo)
            assertTrue(SearchFuzzyMatcher.matches(typo, "The Avengers"), typo)
        }
        assertTrue(SearchFuzzyMatcher.matches("intersteller", "Interstellar"))
        assertTrue(SearchFuzzyMatcher.matches("spidr man", "The Amazing Spider-Man"))
        assertTrue(SearchFuzzyMatcher.matches("avtar", "Avatar"))
    }

    @Test
    fun `exact substring has zero distance`() {
        assertEquals(0, SearchFuzzyMatcher.distance("avengers", "Avengers: Infinity War"))
        assertEquals(0, SearchFuzzyMatcher.distance("spider-man", "Spider-Man: No Way Home"))
    }

    @Test
    fun `unrelated titles do not match`() {
        assertFalse(SearchFuzzyMatcher.matches("avenfers", "Avatar"))
        assertFalse(SearchFuzzyMatcher.matches("avenfers", "Interstellar"))
        // Too short to allow typos.
        assertFalse(SearchFuzzyMatcher.matches("avx", "Avatar"))
    }

    @Test
    fun `fallback queries drop the typo out of the query`() {
        assertEquals(listOf("avenger", "avve", "avv"), SearchFuzzyMatcher.fallbackQueries("avvenger"))
        assertEquals(listOf("aven", "ave"), SearchFuzzyMatcher.fallbackQueries("avenfers"))
        assertEquals(listOf("thrones", "gmae of t", "gmae", "gma"), SearchFuzzyMatcher.fallbackQueries("gmae of thrones"))
        assertEquals(listOf("titan", "tita", "tit"), SearchFuzzyMatcher.fallbackQueries("titanc"))
        assertEquals(listOf("dnu", "ndue", "dune", "dneu"), SearchFuzzyMatcher.fallbackQueries("dnue"))
        assertEquals(emptyList(), SearchFuzzyMatcher.fallbackQueries("ave"))
    }

    @Test
    fun `whole-word and title-start matches rank first`() {
        assertTrue(compare(SearchFuzzyMatcher.rank("frozn", "Frozen"), SearchFuzzyMatcher.rank("frozn", "Frontline")) < 0)
        assertTrue(compare(SearchFuzzyMatcher.rank("jokr", "Joker"), SearchFuzzyMatcher.rank("jokr", "Impractical Jokers")) < 0)
    }

    private fun compare(a: Triple<Int, Int, Int>, b: Triple<Int, Int, Int>): Int =
        compareValuesBy(a, b, { it.first }, { it.second }, { it.third })
}
