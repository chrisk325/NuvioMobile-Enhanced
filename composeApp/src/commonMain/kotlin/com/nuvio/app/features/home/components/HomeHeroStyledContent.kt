package com.nuvio.app.features.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.nuvio.app.core.i18n.localizedMediaStatusLabel
import com.nuvio.app.core.ui.focusedAlignment
import com.nuvio.app.core.ui.rememberBackdropFocusState
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.details.components.DetailHeroMetaBadge
import com.nuvio.app.features.details.components.RatingSourceLogo
import com.nuvio.app.features.details.components.ratingDisplays
import com.nuvio.app.features.details.formatRuntimeForDisplay
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import kotlin.math.abs
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_release_date
import nuvio.composeapp.generated.resources.home_hero_rated
import nuvio.composeapp.generated.resources.media_movie
import nuvio.composeapp.generated.resources.media_series
import nuvio.composeapp.generated.resources.settings_playback_page_up_next
import nuvio.composeapp.generated.resources.stream_info_language
import org.jetbrains.compose.resources.stringResource

private const val HeroStyledRatingsLimit = 3
private const val HeroUpNextCount = 4
private val HeroStatsHeight = 44.dp
private val HeroThumbnailGap = 10.dp
private val HeroThumbnailShape = RoundedCornerShape(10.dp)
private val HeroYearRegex = Regex("""\d{4}""")

/** An item with what its catalog leaves out filled in from its cached details. */
internal class HeroItemContent(val item: MetaPreview, val synopsis: String?)

@Composable
internal fun rememberHeroItemContent(item: MetaPreview): HeroItemContent {
    var details by remember(item.type, item.id) {
        mutableStateOf(MetaDetailsRepository.peek(item.type, item.id))
    }
    LaunchedEffect(item.type, item.id) {
        if (details == null) {
            details = runCatching { MetaDetailsRepository.fetch(item.type, item.id) }.getOrNull()
        }
    }
    val resolved = details
    return remember(item, resolved) {
        HeroItemContent(
            item = if (resolved == null) {
                item
            } else {
                item.copy(
                    imdbRating = item.imdbRating ?: resolved.imdbRating,
                    releaseInfo = item.releaseInfo ?: resolved.releaseInfo,
                    genres = item.genres.ifEmpty { resolved.genres },
                    ageRating = item.ageRating ?: resolved.ageRating,
                )
            },
            synopsis = (item.description ?: resolved?.description)?.trim()?.takeIf { it.isNotBlank() },
        )
    }
}

private class HeroFacts(
    val type: String,
    val genre: String?,
    val runtime: String?,
    val year: String?,
    val status: String?,
    val ageRating: String?,
    val language: String?,
    val ratings: List<MetaExternalRating>,
)

@Composable
private fun heroFacts(
    item: MetaPreview,
    showImdbRating: Boolean,
    showMdbListRatings: Boolean,
): HeroFacts {
    val type = item.type.trim().lowercase()
    val isSeries = type == "series" || type == "tv"
    val typeLabel = when (type) {
        "movie" -> stringResource(Res.string.media_movie)
        "series", "tv" -> stringResource(Res.string.media_series)
        else -> item.type.replaceFirstChar(Char::uppercase)
    }
    val external = if (showMdbListRatings) item.externalRatings else emptyList()
    val imdbRating = item.imdbRating?.trim()?.toDoubleOrNull()?.takeIf { it > 0.0 }
    return HeroFacts(
        type = typeLabel,
        genre = item.genres.firstOrNull()?.takeIf { it.isNotBlank() },
        runtime = formatRuntimeForDisplay(item.runtime)?.takeIf { it.isNotBlank() },
        year = item.releaseInfo?.trim()?.takeIf { it.isNotBlank() }
            ?.let { release -> HeroYearRegex.find(release)?.value ?: release },
        status = item.status?.trim()?.takeIf { it.isNotBlank() }?.let { localizedMediaStatusLabel(it, isSeries) },
        ageRating = item.ageRating?.trim()?.takeIf { it.isNotBlank() },
        language = item.language?.trim()?.takeIf { it.isNotBlank() }?.uppercase(),
        ratings = when {
            external.isNotEmpty() -> external
            showImdbRating && imdbRating != null -> listOf(MetaExternalRating(PROVIDER_IMDB, imdbRating))
            else -> emptyList()
        },
    )
}

/** One line of a title's text. The lines leave together and come in one after the other. */
private fun Modifier.heroLine(index: Float, pageOffset: () -> Float): Modifier = graphicsLayer {
    val offset = pageOffset()
    val nearness = 1f - abs(offset) * 2f
    val delay = (index * 0.09f).coerceAtMost(0.4f)
    val reveal = heroEase((nearness - delay) / (1f - delay))
    alpha = reveal
    translationY = 16.dp.toPx() * (1f - reveal)
    translationX = -offset * 28.dp.toPx()
}

@Composable
private fun HeroLogo(
    item: MetaPreview,
    widthFraction: Float,
    modifier: Modifier = Modifier,
) {
    var failed by remember(item.type, item.id, item.logo) { mutableStateOf(false) }
    val logoUrl = item.logo?.takeIf { it.isNotBlank() }
    if (logoUrl != null && !failed) {
        AsyncImage(
            model = logoUrl,
            contentDescription = item.name,
            modifier = modifier
                .fillMaxWidth(widthFraction)
                .aspectRatio(2.6f),
            alignment = Alignment.BottomStart,
            contentScale = ContentScale.Fit,
            onError = { failed = true },
        )
    } else {
        Text(
            text = item.name,
            modifier = modifier,
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.Black,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** [facts] in a row, with a dot between them. The first long one gives way when they do not all fit. */
@Composable
private fun HeroFactRow(
    facts: List<String>,
    modifier: Modifier = Modifier,
    badge: String? = null,
) {
    val color = MaterialTheme.colorScheme.onBackground
    val longest = facts.indices.maxByOrNull { facts[it].length }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        facts.forEachIndexed { index, fact ->
            if (index > 0) {
                Box(Modifier.size(4.dp).clip(CircleShape).background(color.copy(alpha = 0.7f)))
            }
            Text(
                text = fact,
                modifier = if (index == longest) Modifier.weight(1f, fill = false) else Modifier,
                style = MaterialTheme.typography.labelLarge,
                color = color,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        badge?.let { DetailHeroMetaBadge(text = it, contentColor = color) }
    }
}

@Composable
private fun HeroSynopsis(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.76f),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The Focus hero's title: logo, facts and synopsis, from the left. */
@Composable
internal fun HeroFocusTitle(
    content: HeroItemContent,
    logoWidthFraction: Float,
    showImdbRating: Boolean,
    showMdbListRatings: Boolean,
    pageOffset: () -> Float,
) {
    val facts = heroFacts(content.item, showImdbRating, showMdbListRatings)
    Column(modifier = Modifier.fillMaxWidth()) {
        HeroLogo(content.item, logoWidthFraction, Modifier.heroLine(0f, pageOffset))
        Spacer(Modifier.height(12.dp))
        HeroFactRow(
            facts = listOfNotNull(facts.type, facts.genre, facts.runtime),
            modifier = Modifier.heroLine(1f, pageOffset),
        )
        content.synopsis?.let {
            Spacer(Modifier.height(8.dp))
            HeroSynopsis(it, Modifier.heroLine(2f, pageOffset))
        }
    }
}

private class HeroStat(
    val value: String,
    val label: String?,
    val rating: MetaExternalRating? = null,
) {
    /** About how wide it is, to share the row by. */
    val weight: Float = maxOf(value.length.toFloat(), (label?.length ?: 0) * 0.62f, 2.6f)
}

/** The Focus hero's bottom strip: the ratings, then the age rating, year and language, each over its label. */
@Composable
internal fun HeroFocusStats(
    content: HeroItemContent,
    showImdbRating: Boolean,
    showMdbListRatings: Boolean,
    pageOffset: () -> Float,
) {
    val facts = heroFacts(content.item, showImdbRating, showMdbListRatings)
    val ratedLabel = stringResource(Res.string.home_hero_rated)
    val yearLabel = facts.status ?: stringResource(Res.string.details_release_date)
    val languageLabel = stringResource(Res.string.stream_info_language)
    val stats = buildList {
        ratingDisplays(facts.ratings, HeroStyledRatingsLimit).forEach { display ->
            add(HeroStat(value = display.value, label = null, rating = display.rating))
        }
        facts.ageRating?.let { add(HeroStat(it, ratedLabel)) }
        facts.year?.let { add(HeroStat(it, yearLabel)) }
        facts.language?.let { add(HeroStat(it, languageLabel)) }
    }
    val color = MaterialTheme.colorScheme.onBackground
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = HeroStatsHeight),
        horizontalArrangement = if (stats.size > 3) Arrangement.SpaceBetween else Arrangement.spacedBy(28.dp),
    ) {
        stats.forEachIndexed { index, stat ->
            Column(
                modifier = Modifier
                    .weight(stat.weight, fill = false)
                    .heroLine(3f + index * 0.4f, pageOffset),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stat.value,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 22.sp),
                    color = color,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(modifier = Modifier.height(18.dp), contentAlignment = Alignment.CenterStart) {
                    if (stat.rating != null) {
                        RatingSourceLogo(stat.rating, MaterialTheme.typography.labelMedium)
                    } else if (stat.label != null) {
                        Text(
                            text = stat.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = color.copy(alpha = 0.66f),
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** The line above the Focus hero's strip, which fills up until the hero moves on. */
@Composable
internal fun HeroFocusProgress(
    progress: () -> Float,
    fillAlpha: () -> Float,
    modifier: Modifier = Modifier,
) {
    val color = MaterialTheme.colorScheme.onBackground
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        modifier = modifier
            .height(1.5.dp)
            .clip(CircleShape)
            .drawBehind {
                drawRect(color.copy(alpha = 0.24f))
                val filled = size.width * progress().coerceIn(0f, 1f)
                drawRect(
                    color = color,
                    topLeft = Offset(if (isRtl) size.width - filled else 0f, 0f),
                    size = Size(filled, size.height),
                    alpha = fillAlpha(),
                )
            },
    )
}

/** The Up Next hero's title: logo and facts on the left, ratings stacked on the right, then the synopsis. */
@Composable
internal fun HeroUpNextTitle(
    content: HeroItemContent,
    logoWidthFraction: Float,
    showImdbRating: Boolean,
    showMdbListRatings: Boolean,
    pageOffset: () -> Float,
) {
    val facts = heroFacts(content.item, showImdbRating, showMdbListRatings)
    val ratings = ratingDisplays(facts.ratings, HeroStyledRatingsLimit)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                HeroLogo(
                    item = content.item,
                    // Of the narrower column beside the ratings.
                    widthFraction = (logoWidthFraction * 1.3f).coerceAtMost(1f),
                    modifier = Modifier.heroLine(0f, pageOffset),
                )
                Spacer(Modifier.height(12.dp))
                HeroFactRow(
                    facts = listOfNotNull(facts.type, facts.genre),
                    modifier = Modifier.heroLine(1f, pageOffset),
                    badge = facts.ageRating,
                )
                val secondRow = listOfNotNull(facts.runtime, facts.year, facts.status, facts.language)
                if (secondRow.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    HeroFactRow(facts = secondRow, modifier = Modifier.heroLine(1.6f, pageOffset))
                }
            }
            if (ratings.isNotEmpty()) {
                Spacer(Modifier.width(16.dp))
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ratings.forEachIndexed { index, display ->
                        Row(
                            modifier = Modifier.heroLine(1f + index * 0.5f, pageOffset),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = display.value,
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 22.sp),
                                color = MaterialTheme.colorScheme.onBackground,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                            Box(modifier = Modifier.width(30.dp), contentAlignment = Alignment.Center) {
                                RatingSourceLogo(display.rating, MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
        content.synopsis?.let {
            Spacer(Modifier.height(10.dp))
            HeroSynopsis(it, Modifier.heroLine(2.5f, pageOffset))
        }
    }
}

/**
 * The titles after the one in the hero. The first is where the next hero grows from; a ring around it
 * fills up until then, and the others move up as it goes.
 */
@Composable
internal fun HeroUpNextStrip(
    pagerState: PagerState,
    items: List<MetaPreview>,
    artworkUrl: (MetaPreview) -> String?,
    imageLoader: ImageLoader,
    thumbnailWidth: Dp,
    thumbnailHeight: Dp,
    artworkScale: Float,
    artworkAlignment: Alignment,
    progress: () -> Float,
    fillAlpha: () -> Float,
    onSelect: (page: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstPage by remember(pagerState) { derivedStateOf { pagerState.heroTransition().page } }
    val count = minOf(HeroUpNextCount, items.size - 1)
    if (count <= 0) return
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val step = thumbnailWidth + HeroThumbnailGap
    val color = MaterialTheme.colorScheme.onBackground

    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(width = step * count - HeroThumbnailGap, height = thumbnailHeight)) {
            // One more than there is room for, which fades in as the first one leaves.
            for (index in 1..count + 1) {
                val page = firstPage + index
                val item = items[page % items.size]
                key(page) {
                    HeroUpNextThumbnail(
                        item = item,
                        artworkUrl = artworkUrl(item),
                        imageLoader = imageLoader,
                        artworkScale = artworkScale,
                        artworkAlignment = artworkAlignment,
                        onClick = { onSelect(page) },
                        modifier = Modifier
                            .size(width = thumbnailWidth, height = thumbnailHeight)
                            .graphicsLayer {
                                val transition = pagerState.heroTransition()
                                val slot = (page - transition.page - 1) - transition.progress
                                translationX = slot * step.toPx() * direction
                                alpha = when {
                                    // The hero itself is growing from here now.
                                    slot < 0f -> 0f
                                    slot > count - 1 -> (count - slot).coerceIn(0f, 1f)
                                    else -> 1f
                                }
                            },
                    )
                }
            }
            HeroUpNextRing(
                progress = progress,
                fillAlpha = fillAlpha,
                color = color,
                modifier = Modifier
                    .size(width = thumbnailWidth, height = thumbnailHeight)
                    .graphicsLayer { alpha = abs(1f - 2f * pagerState.heroTransition().progress) },
            )
        }
        Spacer(Modifier.width(18.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .graphicsLayer { alpha = heroEase(abs(1f - 2f * pagerState.heroTransition().progress)) },
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = stringResource(Res.string.settings_playback_page_up_next),
                style = MaterialTheme.typography.labelMedium,
                color = color.copy(alpha = 0.66f),
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = items[(pagerState.currentPage + 1) % items.size].name,
                style = MaterialTheme.typography.labelLarge,
                color = color,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HeroUpNextThumbnail(
    item: MetaPreview,
    artworkUrl: String?,
    imageLoader: ImageLoader,
    artworkScale: Float,
    artworkAlignment: Alignment,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    key(item.stableKey(), artworkUrl) {
        val focus = rememberBackdropFocusState(artworkUrl)
        Box(
            modifier = modifier
                .clip(HeroThumbnailShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                .clickable(onClick = onClick),
        ) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = item.name,
                imageLoader = imageLoader,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = artworkScale
                        scaleY = artworkScale
                    },
                // Framed like the hero, as it turns into it.
                alignment = focus.focusedAlignment(artworkAlignment),
                contentScale = ContentScale.Crop,
                onSuccess = { state -> focus.onImageLoaded(state.result.image) },
                onError = { focus.onImageFailed() },
            )
        }
    }
}

@Composable
private fun HeroUpNextRing(
    progress: () -> Float,
    fillAlpha: () -> Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.drawWithCache {
            val outset = 3.5.dp.toPx()
            val stroke = Stroke(width = 1.75.dp.toPx(), cap = StrokeCap.Round)
            val outline = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = -outset,
                        top = -outset,
                        right = size.width + outset,
                        bottom = size.height + outset,
                        cornerRadius = CornerRadius(13.dp.toPx()),
                    ),
                )
            }
            val measure = PathMeasure().apply { setPath(outline, forceClosed = false) }
            val filled = Path()
            onDrawBehind {
                drawPath(outline, color.copy(alpha = 0.26f), style = stroke)
                val amount = progress().coerceIn(0f, 1f)
                if (amount > 0f) {
                    filled.reset()
                    measure.getSegment(0f, measure.length * amount, filled, startWithMoveTo = true)
                    drawPath(filled, color, alpha = fillAlpha(), style = stroke)
                }
            }
        },
    )
}
