package com.nuvio.app.features.library

import com.nuvio.app.core.ui.GlideLazyRow
import com.nuvio.app.core.ui.horizontalGlideScroll
import com.nuvio.app.core.ui.nuvioAnimateItem
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.i18n.localizedMediaTypeLabel
import com.nuvio.app.core.poster.withCustomPosterUrl
import com.nuvio.app.core.poster.addonArtworkKey
import com.nuvio.app.core.poster.rememberAddonArtworks
import com.nuvio.app.core.poster.withAddonArtwork
import com.nuvio.app.core.ui.ArtworkGlassPill
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.features.cinema.CinemaGridDeck
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.PosterGridRow
import com.nuvio.app.features.home.components.PosterGridSkeletonRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.library_filter_all_types
import nuvio.composeapp.generated.resources.library_filter_genre
import nuvio.composeapp.generated.resources.library_filter_sort
import nuvio.composeapp.generated.resources.library_filter_type
import nuvio.composeapp.generated.resources.library_filter_watched
import nuvio.composeapp.generated.resources.library_filter_year
import nuvio.composeapp.generated.resources.library_type_all
import nuvio.composeapp.generated.resources.library_watched_filter_all
import nuvio.composeapp.generated.resources.library_watched_filter_unwatched
import nuvio.composeapp.generated.resources.library_watched_filter_watched
import nuvio.composeapp.generated.resources.library_sort_added_asc
import nuvio.composeapp.generated.resources.library_sort_added_desc
import nuvio.composeapp.generated.resources.library_sort_title_asc
import nuvio.composeapp.generated.resources.library_sort_title_desc
import nuvio.composeapp.generated.resources.library_sort_provider_order
import nuvio.composeapp.generated.resources.library_sort_released_asc
import nuvio.composeapp.generated.resources.library_sort_released_desc
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LibrarySavedControls(
    layoutMode: LibraryLayoutMode,
    sourceMode: LibrarySourceMode,
    sortOption: LibrarySortOption,
    verticalProjection: LibraryVerticalProjection,
    watchedFilter: LibraryWatchedFilter,
    onSectionSelected: (String) -> Unit,
    onTypeSelected: (String?) -> Unit,
    onGenreSelected: (String?) -> Unit,
    onYearSelected: (String?) -> Unit,
    onWatchedFilterSelected: (LibraryWatchedFilter) -> Unit,
    onSortSelected: (LibrarySortOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sortOptions = availableLibrarySortOptions(sourceMode)
    val allTypesLabel = stringResource(Res.string.library_filter_all_types)
    val allLabel = stringResource(Res.string.library_type_all)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (layoutMode == LibraryLayoutMode.VERTICAL && verticalProjection.availableSections.isNotEmpty()) {
            val sections = verticalProjection.availableSections
            GlideLazyRow(
                state = rememberLazyListState(
                    initialFirstVisibleItemIndex = sections
                        .indexOfFirst { it.type == verticalProjection.selectedSectionKey }
                        .coerceAtLeast(0),
                ),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items = sections, key = { it.type }) { section ->
                    ArtworkGlassPill(
                        label = localizedLibrarySectionTitle(section.type, section.displayTitle),
                        selected = section.type == verticalProjection.selectedSectionKey,
                        onClick = { onSectionSelected(section.type) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .horizontalGlideScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (layoutMode == LibraryLayoutMode.VERTICAL) {
                val typeOptions = buildList {
                    add(NuvioDropdownOption(key = "", label = "$allTypesLabel (${verticalProjection.allTypesCount})"))
                    addAll(
                        verticalProjection.availableTypes.map { type ->
                            NuvioDropdownOption(
                                key = type,
                                label = "${localizedMediaTypeLabel(type)} (${verticalProjection.typeCounts[type] ?: 0})",
                            )
                        },
                    )
                }
                NuvioDropdownChip(
                    title = stringResource(Res.string.library_filter_type),
                    label = verticalProjection.selectedType
                        ?.let(::localizedMediaTypeLabel)
                        ?: allTypesLabel,
                    selectedKey = verticalProjection.selectedType.orEmpty(),
                    options = typeOptions,
                    enabled = typeOptions.size > 1,
                    onSelected = { option -> onTypeSelected(option.key.ifBlank { null }) },
                )
            }

            NuvioDropdownChip(
                title = stringResource(Res.string.library_filter_sort),
                label = librarySortOptionLabel(sortOption),
                selectedKey = sortOption.name,
                options = sortOptions.map { option ->
                    NuvioDropdownOption(key = option.name, label = librarySortOptionLabel(option))
                },
                enabled = sortOptions.size > 1,
                onSelected = { option ->
                    LibrarySortOption.entries
                        .firstOrNull { it.name == option.key }
                        ?.let(onSortSelected)
                },
            )

            if (layoutMode == LibraryLayoutMode.VERTICAL) {
                if (verticalProjection.availableGenres.isNotEmpty()) {
                    val genreTitle = stringResource(Res.string.library_filter_genre)
                    NuvioDropdownChip(
                        title = genreTitle,
                        label = "$genreTitle: ${verticalProjection.selectedGenre ?: allLabel}",
                        selectedKey = verticalProjection.selectedGenre.orEmpty(),
                        options = libraryFacetOptions(allLabel, verticalProjection.availableGenres),
                        onSelected = { option -> onGenreSelected(option.key.ifBlank { null }) },
                    )
                }
                if (verticalProjection.availableYears.isNotEmpty()) {
                    val yearTitle = stringResource(Res.string.library_filter_year)
                    NuvioDropdownChip(
                        title = yearTitle,
                        label = "$yearTitle: ${verticalProjection.selectedYear ?: allLabel}",
                        selectedKey = verticalProjection.selectedYear.orEmpty(),
                        options = libraryFacetOptions(allLabel, verticalProjection.availableYears),
                        onSelected = { option -> onYearSelected(option.key.ifBlank { null }) },
                    )
                }
                val watchedTitle = stringResource(Res.string.library_filter_watched)
                NuvioDropdownChip(
                    title = watchedTitle,
                    label = "$watchedTitle: ${libraryWatchedFilterLabel(watchedFilter)}",
                    selectedKey = watchedFilter.name,
                    options = LibraryWatchedFilter.entries.map { filter ->
                        NuvioDropdownOption(key = filter.name, label = libraryWatchedFilterLabel(filter))
                    },
                    onSelected = { option ->
                        LibraryWatchedFilter.entries
                            .firstOrNull { it.name == option.key }
                            ?.let(onWatchedFilterSelected)
                    },
                )
            }
        }
    }
}

internal fun LazyListScope.libraryVerticalContent(
    projection: LibraryVerticalProjection,
    columns: Int,
    releaseInfoFor: (LibraryItem) -> String,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    posterPattern: String,
    onPosterClick: ((LibraryItem) -> Unit)?,
    onPosterLongClick: ((LibraryItem, LibrarySection) -> Unit)?,
    deck: CinemaGridDeck,
) {
    items(
        items = projection.entries.chunked(columns),
        key = { rowEntries ->
            val firstEntry = rowEntries.first()
            "library-vertical:${firstEntry.item.type}:${firstEntry.item.id}"
        },
        contentType = { "library_poster_row" },
    ) { rowEntries ->
        val rowPreviews = remember(rowEntries) { rowEntries.map { entry -> entry.item.toMetaPreview() } }
        val addonArtwork = rememberAddonArtworks(rowPreviews)
        val resolvedItems = remember(rowEntries, posterPattern, releaseInfoFor, addonArtwork) {
            rowEntries.mapIndexed { index, entry ->
                val preview = rowPreviews[index]
                preview
                    .copy(releaseInfo = releaseInfoFor(entry.item))
                    .withAddonArtwork(addonArtwork[preview.addonArtworkKey()])
                    .let { if (posterPattern.isNotBlank()) it.withCustomPosterUrl(posterPattern) else it }
            }
        }
        PosterGridRow(
            items = resolvedItems,
            columns = columns,
            modifier = libraryContentTransitionModifier()
                .padding(horizontal = 16.dp),
            watchedKeys = watchedKeys,
            fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
            onPosterClick = onPosterClick?.let { callback ->
                { preview -> rowEntries.findEntry(preview)?.item?.let(callback) }
            },
            onPosterLongClick = onPosterLongClick?.let { callback ->
                { preview ->
                    rowEntries.findEntry(preview)?.let { entry -> callback(entry.item, entry.section) }
                }
            },
            deck = deck,
        )
    }
}

internal fun LazyListScope.libraryVerticalSkeletonItems(columns: Int) {
    items(
        count = 2,
        key = { index -> "library-vertical-skeleton:$index" },
        contentType = { "library_skeleton_row" },
    ) {
        PosterGridSkeletonRow(
            columns = columns,
            modifier = libraryContentTransitionModifier()
                .padding(horizontal = 16.dp),
        )
    }
}

internal fun LazyItemScope.libraryContentTransitionModifier(): Modifier = nuvioAnimateItem()

@Composable
private fun librarySortOptionLabel(option: LibrarySortOption): String =
    when (option) {
        LibrarySortOption.DEFAULT -> stringResource(Res.string.library_sort_provider_order)
        LibrarySortOption.ADDED_DESC -> stringResource(Res.string.library_sort_added_desc)
        LibrarySortOption.ADDED_ASC -> stringResource(Res.string.library_sort_added_asc)
        LibrarySortOption.RELEASED_DESC -> stringResource(Res.string.library_sort_released_desc)
        LibrarySortOption.RELEASED_ASC -> stringResource(Res.string.library_sort_released_asc)
        LibrarySortOption.TITLE_ASC -> stringResource(Res.string.library_sort_title_asc)
        LibrarySortOption.TITLE_DESC -> stringResource(Res.string.library_sort_title_desc)
    }

private fun libraryFacetOptions(
    allLabel: String,
    options: List<LibraryFilterOption>,
): List<NuvioDropdownOption> =
    listOf(NuvioDropdownOption(key = "", label = allLabel)) +
        options.map { option -> NuvioDropdownOption(key = option.key, label = "${option.key} (${option.count})") }

@Composable
private fun libraryWatchedFilterLabel(filter: LibraryWatchedFilter): String =
    when (filter) {
        LibraryWatchedFilter.ALL -> stringResource(Res.string.library_watched_filter_all)
        LibraryWatchedFilter.WATCHED -> stringResource(Res.string.library_watched_filter_watched)
        LibraryWatchedFilter.UNWATCHED -> stringResource(Res.string.library_watched_filter_unwatched)
    }

private fun List<LibraryVerticalEntry>.findEntry(preview: MetaPreview): LibraryVerticalEntry? =
    firstOrNull { entry -> entry.item.id == preview.id && entry.item.type == preview.type }
