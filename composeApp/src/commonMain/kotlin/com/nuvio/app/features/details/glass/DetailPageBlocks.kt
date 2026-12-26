package com.nuvio.app.features.details.glass

import com.nuvio.app.features.details.MetaScreenSectionItem
import com.nuvio.app.features.details.MetaScreenSectionKey
import com.nuvio.app.features.details.MetaScreenSettingsUiState
import com.nuvio.app.features.details.tabGroupForRendering

/** What the details page shows as one block: a section, or the ones that share it as tabs. */
internal data class DetailPageBlock(
    /** Its key in the page's list. */
    val itemKey: String,
    val sections: List<MetaScreenSectionItem>,
)

/** The blocks of a page that has something for the sections [hasContent] says so of, in their order. */
internal fun detailPageBlocks(
    settings: MetaScreenSettingsUiState,
    /** With the sections that are switched off among them, for the page to be arranged. */
    includeDisabled: Boolean = false,
    hasContent: (MetaScreenSectionKey) -> Boolean,
): List<DetailPageBlock> {
    val shown = settings.items.filter { (it.enabled || includeDisabled) && hasContent(it.key) }
    fun MetaScreenSectionItem.group(): Int? =
        if (settings.tabLayout) tabGroupForRendering(settings.episodeCardStyle) else null

    val groups = mutableSetOf<Int>()
    return shown.mapNotNull { section ->
        when (val group = section.group()) {
            null -> DetailPageBlock("detail-section-${section.key.name}", listOf(section))
            else -> if (groups.add(group)) {
                DetailPageBlock("detail-section-group-$group", shown.filter { it.group() == group })
            } else {
                null
            }
        }
    }
}
