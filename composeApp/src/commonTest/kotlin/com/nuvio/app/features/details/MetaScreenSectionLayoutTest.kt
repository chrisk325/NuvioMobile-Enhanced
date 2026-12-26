package com.nuvio.app.features.details

import com.nuvio.app.features.details.glass.detailPageBlocks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MetaScreenSectionLayoutTest {

    private val groupedEpisodes = MetaScreenSectionItem(
        key = MetaScreenSectionKey.EPISODES,
        title = "Episodes",
        description = "Episode list",
        enabled = true,
        order = 0,
        tabGroup = 3,
    )

    @Test
    fun `list episodes render outside a multi-section tab group`() {
        assertNull(groupedEpisodes.tabGroupForRendering(MetaEpisodeCardStyle.List))
    }

    @Test
    fun `horizontal episodes retain their configured tab group`() {
        assertEquals(3, groupedEpisodes.tabGroupForRendering(MetaEpisodeCardStyle.Horizontal))
    }

    @Test
    fun `other list sections retain their configured tab group`() {
        val groupedCast = groupedEpisodes.copy(key = MetaScreenSectionKey.CAST)

        assertEquals(3, groupedCast.tabGroupForRendering(MetaEpisodeCardStyle.List))
    }

    @Test
    fun `an order from before the rating map puts it after the episodes`() {
        val stored = listOf(
            MetaScreenSectionKey.CAST,
            MetaScreenSectionKey.EPISODES,
            MetaScreenSectionKey.ACTIONS,
        )

        val completed = completeSectionOrder(stored)

        assertEquals(
            listOf(
                MetaScreenSectionKey.CAST,
                MetaScreenSectionKey.EPISODES,
                MetaScreenSectionKey.RATING_MAP,
                MetaScreenSectionKey.ACTIONS,
            ),
            completed.take(4),
        )
        assertEquals(MetaScreenSectionKey.entries.toSet(), completed.toSet())
        assertEquals(MetaScreenSectionKey.entries.size, completed.size)
    }

    @Test
    fun `arranging leaves sections that are not shown where they are`() {
        val all = listOf(
            MetaScreenSectionKey.ACTIONS,
            MetaScreenSectionKey.OVERVIEW,
            MetaScreenSectionKey.EPISODES,
            MetaScreenSectionKey.CAST,
        )

        assertEquals(
            listOf(
                MetaScreenSectionKey.CAST,
                MetaScreenSectionKey.ACTIONS,
                MetaScreenSectionKey.EPISODES,
                MetaScreenSectionKey.OVERVIEW,
            ),
            rearrangedSectionOrder(
                all = all,
                shown = listOf(
                    MetaScreenSectionKey.CAST,
                    MetaScreenSectionKey.ACTIONS,
                    MetaScreenSectionKey.OVERVIEW,
                ),
            ),
        )
    }

    @Test
    fun `sections of a tab group are one block at the first one's place`() {
        fun section(key: MetaScreenSectionKey, group: Int? = null, enabled: Boolean = true) =
            groupedEpisodes.copy(key = key, tabGroup = group, enabled = enabled)
        val settings = MetaScreenSettingsUiState(
            items = listOf(
                section(MetaScreenSectionKey.ACTIONS),
                section(MetaScreenSectionKey.CAST, group = 1),
                section(MetaScreenSectionKey.OVERVIEW, enabled = false),
                section(MetaScreenSectionKey.DETAILS),
                section(MetaScreenSectionKey.TRAILERS, group = 1),
                section(MetaScreenSectionKey.COMMENTS),
            ),
            tabLayout = true,
        )

        val blocks = detailPageBlocks(settings) { it != MetaScreenSectionKey.COMMENTS }

        assertEquals(
            listOf(
                listOf(MetaScreenSectionKey.ACTIONS),
                listOf(MetaScreenSectionKey.CAST, MetaScreenSectionKey.TRAILERS),
                listOf(MetaScreenSectionKey.DETAILS),
            ),
            blocks.map { block -> block.sections.map { it.key } },
        )
        assertEquals(blocks.size, blocks.map { it.itemKey }.toSet().size)
    }
}
