package com.nuvio.app.features.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeHeroRotationTest {
    private val keys = List(20) { index -> "t$index" }

    @Test
    fun `titles passed are stale but not the current one or the two before it`() {
        val seen = keys.take(13).toSet()

        assertEquals(keys.take(10), staleHeroKeys(keys, seen, currentIndex = 12))
    }

    @Test
    fun `titles still to come are never stale`() {
        assertTrue(staleHeroKeys(keys, seenKeys = setOf("t0"), currentIndex = 0).isEmpty())
    }

    @Test
    fun `stale titles are replaced in place`() {
        val renewed = renewedHeroKeys(
            keys = keys,
            poolKeys = keys.toSet(),
            staleKeys = keys.take(10),
            freshKeys = List(12) { index -> "n$index" },
            currentKey = "t12",
        )

        assertEquals(List(10) { index -> "n$index" } + keys.drop(10), renewed)
    }

    @Test
    fun `titles that left the pool are replaced before stale ones`() {
        val renewed = renewedHeroKeys(
            keys = keys,
            poolKeys = keys.toSet() - "t15",
            staleKeys = listOf("t0", "t1"),
            freshKeys = listOf("n0", "n1"),
            currentKey = "t12",
        )

        assertEquals("n0", renewed[15])
        assertEquals("n1", renewed[0])
        assertEquals("t1", renewed[1])
    }

    @Test
    fun `without anything new the hero keeps its titles`() {
        val renewed = renewedHeroKeys(keys, keys.toSet(), keys.take(10), freshKeys = emptyList(), currentKey = "t12")

        assertEquals(keys, renewed)
    }

    @Test
    fun `a small hero grows from the current title`() {
        val renewed = renewedHeroKeys(
            keys = listOf("a", "b", "c", "d"),
            poolKeys = setOf("a", "b", "c", "d"),
            staleKeys = listOf("a", "b"),
            freshKeys = listOf("n0", "n1"),
            currentKey = "c",
        )

        assertEquals(listOf("c", "d", "n0", "n1", "a", "b"), renewed)
    }

    @Test
    fun `endless rotation shows every title once before any repeats`() {
        val pool = List(200) { index -> "p$index" }
        val shown = mutableSetOf<String>()
        var hero = renewedHeroKeys(emptyList(), pool.toSet(), emptyList(), pool, currentKey = null)
        shown += hero
        var seen = emptySet<String>()
        val order = mutableListOf<String>()
        repeat(150) { page ->
            val index = page % hero.size
            order += hero[index]
            seen = seen.intersect(hero.toSet()) + hero[index]
            val stale = staleHeroKeys(hero, seen, index)
            if (stale.size * 2 >= hero.size) {
                hero = renewedHeroKeys(hero, pool.toSet(), stale, pool.filter { it !in shown }, hero[index])
                shown += hero
            }
        }

        assertEquals(order.size, order.toSet().size)
    }
}
