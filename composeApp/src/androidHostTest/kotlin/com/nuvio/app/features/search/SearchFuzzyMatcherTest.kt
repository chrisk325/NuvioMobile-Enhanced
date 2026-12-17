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
    fun `fallback queries fix doubled letters and fall back to prefixes`() {
        assertEquals(listOf("avenger", "avve", "avv"), SearchFuzzyMatcher.fallbackQueries("avvenger"))
        assertEquals(listOf("aven", "ave"), SearchFuzzyMatcher.fallbackQueries("avenfers"))
        assertEquals(listOf("spidr", "spi"), SearchFuzzyMatcher.fallbackQueries("spidr man"))
        assertEquals(emptyList(), SearchFuzzyMatcher.fallbackQueries("ave"))
    }
}
