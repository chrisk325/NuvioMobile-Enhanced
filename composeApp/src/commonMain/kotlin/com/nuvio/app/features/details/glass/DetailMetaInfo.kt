package com.nuvio.app.features.details.glass

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.details.components.ExpandableDescription
import com.nuvio.app.features.details.components.ImdbRatingSourceLabel
import com.nuvio.app.features.details.components.detailStatusBadge
import com.nuvio.app.features.details.components.formatOneDecimal
import com.nuvio.app.features.details.formatMetaReleaseLineForDetails
import com.nuvio.app.features.details.formatRuntimeForDisplay
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_AUDIENCE
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_LETTERBOXD
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_MAL
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_METACRITIC
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TOMATOES
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TRAKT
import com.nuvio.app.features.mdblist.RottenTomatoesStatus
import com.nuvio.app.features.mdblist.rottenTomatoesStatus
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.*
import nuvio.composeapp.generated.resources.rating_audience_score
import nuvio.composeapp.generated.resources.rating_imdb
import nuvio.composeapp.generated.resources.rating_letterboxd
import nuvio.composeapp.generated.resources.rating_metacritic
import nuvio.composeapp.generated.resources.rating_rotten_tomatoes
import nuvio.composeapp.generated.resources.rating_tmdb
import nuvio.composeapp.generated.resources.rating_trakt
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** What the title is and what is thought of it: with [ratings], their average in a dial beside its facts. */
@Composable
internal fun DetailMetaInfo(
    meta: MetaDetails,
    modifier: Modifier = Modifier,
    ratings: List<MetaExternalRating> = emptyList(),
) {
    val ordered = remember(ratings) { orderedRatings(ratings) }
    // That animates its own size. Following it with another animation would start that again for each frame.
    var descriptionResizing by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (descriptionResizing) Modifier else Modifier.animateContentSize()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (ordered.isEmpty()) {
            DetailFacts(meta = meta)
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                DetailScoreDial(ratings = ordered)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DetailFacts(meta = meta)
                }
            }
            // The only one there is has the dial to itself.
            if (ordered.size > 1) DetailScoreStrip(ratings = ordered)
        }

        if (!meta.description.isNullOrBlank()) {
            val copy = rememberDetailCopy()
            ExpandableDescription(
                text = meta.description,
                collapsedMaxLines = 4,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                onLongClick = { copy(meta.description) },
                onResizing = { descriptionResizing = it },
            )
        }

        if (meta.director.isNotEmpty() || meta.writer.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(DetailInfoDivider))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (meta.director.isNotEmpty()) {
                    DetailCredit(label = stringResource(Res.string.details_director), names = meta.director)
                }
                if (meta.writer.isNotEmpty()) {
                    DetailCredit(label = stringResource(Res.string.details_writer), names = meta.writer)
                }
            }
        }

        DetailNextEpisodeLine(meta = meta, fillWidth = true)
    }
}

/** When it is from, how long it is, whom it is for and what it is about, for a column to lay out. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailFacts(meta: MetaDetails) {
    val releaseLine = formatMetaReleaseLineForDetails(meta)
    val runtimeText = formatRuntimeForDisplay(meta.runtime)
    val ageBadge = meta.ageRating?.trim()?.takeIf { it.isNotBlank() }
    val statusBadge = detailStatusBadge(meta)
    val hasMetaRow = releaseLine != null ||
        runtimeText != null ||
        ageBadge != null ||
        statusBadge != null
    if (hasMetaRow) {
        // Wraps onto a second line on narrow phones now that the pill also carries the status.
        FlowRow(
            itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOfNotNull(releaseLine, runtimeText).forEach { fact ->
                Text(
                    text = fact,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.holdToCopy(fact),
                )
            }
            DetailRatingStatusBadge(ageRating = ageBadge, status = statusBadge)
        }
    }

    if (meta.genres.isNotEmpty()) {
        val genres = remember(meta.genres) { meta.genres.take(GenresShown).joinToString(", ") }
        Text(
            text = genres,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.holdToCopy(meta.genres.joinToString(", ")),
        )
    }
}

/** The first genres tell what a title is, and more of them only wrap onto another line. */
private const val GenresShown = 3

internal val DetailInfoDivider = Brush.horizontalGradient(
    listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.06f)),
)

/** More names than this are cut to the first two, until they are tapped. */
private const val CreditNamesShown = 3

/** Who did what. Of many names, the first and how many there are besides; a tap shows them all. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailCredit(label: String, names: List<String>) {
    val all = remember(names) { names.joinToString(", ") }
    val foldable = names.size > CreditNamesShown
    var open by rememberSaveable(all) { mutableStateOf(false) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val text = remember(names, open, quiet) {
        if (!foldable || open) {
            AnnotatedString(all)
        } else {
            buildAnnotatedString {
                append(names.take(2).joinToString(", "))
                withStyle(SpanStyle(color = quiet)) { append("  +${names.size - 2}") }
            }
        }
    }
    val copy = rememberDetailCopy()
    Row(
        modifier = if (foldable) {
            Modifier.fillMaxWidth().combinedClickable(
                interactionSource = null,
                indication = null,
                role = Role.Button,
                onLongClick = { copy(all) },
                onClick = { open = !open },
            )
        } else {
            Modifier.holdToCopy(all)
        },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = quiet,
            fontWeight = FontWeight.SemiBold,
            // Wide enough for both labels in most languages, for the names to start below each other.
            modifier = Modifier.widthIn(min = 62.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** The ratings in the order they are shown in, each with how it is shown. */
internal fun orderedRatings(ratings: List<MetaExternalRating>): List<Pair<RatingVisuals, MetaExternalRating>> {
    val bySource = ratings.associateBy { it.source }
    return ratingVisuals.mapNotNull { visuals ->
        bySource[visuals.source]?.let { rating -> visuals to rating }
    }
}

@Composable
internal fun RatingsRow(
    ratings: List<MetaExternalRating>,
    modifier: Modifier = Modifier,
    maxItems: Int = Int.MAX_VALUE,
) {
    val orderedRatings = remember(ratings, maxItems) { orderedRatings(ratings).take(maxItems) }

    if (orderedRatings.isEmpty()) return

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        orderedRatings.forEach { (visuals, rating) ->
            val ratingTextStyle = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.sp,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (visuals.source == PROVIDER_IMDB && !AppFeaturePolicy.imdbRatingLogoEnabled) {
                    ImdbRatingSourceLabel(storeTextStyle = ratingTextStyle)
                } else {
                    val logoHeight = when (rating.rottenTomatoesStatus) {
                        RottenTomatoesStatus.CERTIFIED_FRESH, RottenTomatoesStatus.VERIFIED_HOT -> 24.dp
                        else -> 16.dp
                    }
                    Image(
                        painter = painterResource(visuals.logoFor(rating)),
                        contentDescription = visuals.displayName,
                        modifier = Modifier.size(width = maxOf(visuals.logoWidth, logoHeight), height = logoHeight),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = visuals.format(rating.value),
                    style = ratingTextStyle,
                    color = visuals.valueColor,
                )
            }
        }
    }
}

@Composable
internal fun MetaLabelValueRow(
    label: String,
    value: String,
) {
    Row(modifier = Modifier.holdToCopy(value)) {
        Text(
            text = "$label:  ",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private val RatingStatusBadgeShape = CircleShape

/**
 * Age rating and status in one glass pill ("TV-14 | ENDED"); either alone when the other is missing.
 * The age rating opens IMDb's parents guide, which tells what it is given for.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailRatingStatusBadge(ageRating: String?, status: String?) {
    if (ageRating == null && status == null) return
    val links = LocalDetailTitleLinks.current
    val copy = rememberDetailCopy()
    Row(
        modifier = Modifier
            .height(30.dp)
            .detailGlassControl(shape = RatingStatusBadgeShape)
            .border(1.dp, Color.White.copy(alpha = 0.34f), RatingStatusBadgeShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ageRating?.let { rating ->
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .then(
                        if (links != null) {
                            Modifier.combinedClickable(
                                onClickLabel = stringResource(Res.string.details_open_parents_guide),
                                role = Role.Button,
                                onLongClick = { copy(rating) },
                                onClick = links::openParentsGuide,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .padding(start = 12.dp, end = if (status != null) 10.dp else 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                MetaBadgeText(text = rating, color = MaterialTheme.colorScheme.onBackground)
            }
        }
        if (ageRating != null && status != null) {
            Box(
                modifier = Modifier
                    .size(width = 1.dp, height = 12.dp)
                    .background(Color.White.copy(alpha = 0.32f)),
            )
        }
        status?.let {
            Box(
                modifier = Modifier.padding(start = if (ageRating != null) 10.dp else 12.dp, end = 12.dp),
            ) {
                MetaBadgeText(text = it, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MetaBadgeText(
    text: String,
    color: Color,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

internal data class RatingVisuals(
    val source: String,
    val displayName: String,
    val logo: DrawableResource,
    val logoWidth: androidx.compose.ui.unit.Dp,
    val valueColor: Color,
    val format: (Double) -> String,
)

internal fun RatingVisuals.logoFor(rating: MetaExternalRating): DrawableResource =
    when (rating.rottenTomatoesStatus) {
        RottenTomatoesStatus.FRESH -> Res.drawable.rating_rotten_tomatoes
        RottenTomatoesStatus.ROTTEN -> Res.drawable.rating_rotten_tomatoes_rotten
        RottenTomatoesStatus.CERTIFIED_FRESH -> Res.drawable.rating_rotten_tomatoes_certified
        RottenTomatoesStatus.HOT -> Res.drawable.rating_audience_score
        RottenTomatoesStatus.STALE -> Res.drawable.rating_audience_stale
        RottenTomatoesStatus.VERIFIED_HOT -> Res.drawable.rating_audience_verified_hot
        null -> logo
    }

private val ratingVisuals = listOf(
    RatingVisuals(
        source = PROVIDER_IMDB,
        displayName = "IMDb",
        logo = Res.drawable.rating_imdb,
        logoWidth = 30.dp,
        valueColor = Color(0xFFF5C518),
        format = ::formatOneDecimal,
    ),
    RatingVisuals(
        source = PROVIDER_TMDB,
        displayName = "TMDB",
        logo = Res.drawable.rating_tmdb,
        logoWidth = 16.dp,
        valueColor = Color(0xFF01B4E4),
        format = ::formatWhole,
    ),
    RatingVisuals(
        source = PROVIDER_TRAKT,
        displayName = "Trakt",
        logo = Res.drawable.rating_trakt,
        logoWidth = 16.dp,
        valueColor = Color(0xFFED1C24),
        format = ::formatWhole,
    ),
    RatingVisuals(
        source = PROVIDER_LETTERBOXD,
        displayName = "Letterboxd",
        logo = Res.drawable.rating_letterboxd,
        logoWidth = 16.dp,
        valueColor = Color(0xFF00E054),
        format = ::formatOneDecimal,
    ),
    RatingVisuals(
        source = PROVIDER_MAL,
        displayName = "MyAnimeList",
        logo = Res.drawable.rating_mal,
        logoWidth = 16.dp,
        valueColor = Color(0xFF2E51A2),
        format = ::formatOneDecimal,
    ),
    RatingVisuals(
        source = PROVIDER_TOMATOES,
        displayName = "Rotten Tomatoes",
        logo = Res.drawable.rating_rotten_tomatoes,
        logoWidth = 16.dp,
        valueColor = Color(0xFFFA320A),
        format = ::formatPercent,
    ),
    RatingVisuals(
        source = PROVIDER_AUDIENCE,
        displayName = runBlocking { getString(Res.string.rating_audience_score) },
        logo = Res.drawable.rating_audience_score,
        logoWidth = 16.dp,
        valueColor = Color(0xFFFA320A),
        format = ::formatPercent,
    ),
    RatingVisuals(
        source = PROVIDER_METACRITIC,
        displayName = "Metacritic",
        logo = Res.drawable.rating_metacritic,
        logoWidth = 16.dp,
        valueColor = Color(0xFFFFCC33),
        format = ::formatWhole,
    ),
)

private fun formatWhole(value: Double): String = value.roundToInt().toString()

private fun formatPercent(value: Double): String = "${value.roundToInt()}%"
