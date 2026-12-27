package com.nuvio.app.features.details.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import com.nuvio.app.features.details.MetaCompany
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.components.DetailSection
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun DetailProductionSection(
    meta: MetaDetails,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    onCompanyClick: ((MetaCompany, String) -> Unit)? = null,
) {
    val isSeriesLike = meta.type == "series" || meta.videos.any { it.season != null || it.episode != null }
    val isNetworkSource = isSeriesLike && meta.networks.isNotEmpty()
    val sourceItems = if (isSeriesLike) {
        meta.networks.ifEmpty { meta.productionCompanies }
    } else {
        meta.productionCompanies.ifEmpty { meta.networks }
    }
    if (sourceItems.isEmpty()) return

    val entityKind = if (isNetworkSource) "network" else "company"

    val displayItems = if (isSeriesLike) {
        sourceItems.take(6)
    } else {
        val logosOnly = sourceItems.filter { !it.logo.isNullOrBlank() }
        (if (logosOnly.isNotEmpty()) logosOnly else sourceItems).take(6)
    }
    if (displayItems.isEmpty()) return

    DetailSection(
        title = if (isSeriesLike) {
            stringResource(Res.string.details_networks)
        } else {
            stringResource(Res.string.meta_section_production_title)
        },
        modifier = modifier,
        showHeader = showHeader,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val chipHeight = when {
                maxWidth >= 1024.dp -> 44.dp
                maxWidth >= 720.dp -> 40.dp
                else -> 36.dp
            }
            val logoWidth = when {
                maxWidth >= 1024.dp -> 72.dp
                maxWidth >= 720.dp -> 68.dp
                else -> 64.dp
            }
            val logoHeight = when {
                maxWidth >= 1024.dp -> 26.dp
                maxWidth >= 720.dp -> 24.dp
                else -> 22.dp
            }

            // Rows as wide as the panel, but a few chips aren't stretched over all of it.
            val perRow = when {
                maxWidth >= 720.dp -> 6
                displayItems.size == 4 -> 2
                else -> 3
            }
            val stretched = displayItems.size >= 3 && maxWidth < 720.dp
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                displayItems.chunked(perRow).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { item ->
                            ProductionChip(
                                item = item,
                                chipHeight = chipHeight,
                                logoWidth = logoWidth,
                                logoHeight = logoHeight,
                                modifier = Modifier.weight(1f),
                                onClick = if (onCompanyClick != null && item.tmdbId != null) {
                                    { onCompanyClick(item, entityKind) }
                                } else null,
                            )
                        }
                        if (!stretched && row.size < perRow) {
                            Spacer(
                                modifier = Modifier.weight((perRow - row.size).toFloat()),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductionChip(
    item: MetaCompany,
    chipHeight: androidx.compose.ui.unit.Dp,
    logoWidth: androidx.compose.ui.unit.Dp,
    logoHeight: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val copy = rememberDetailCopy()
    Box(
        modifier = modifier
            .detailHoldable(
                title = item.name,
                cornerRadius = ProductionChipRadius,
                onClick = onClick,
                actions = buildList {
                    onClick?.let {
                        add(
                            PosterZoomOverlayAction(
                                icon = Icons.Rounded.Movie,
                                label = stringResource(Res.string.details_hold_browse_titles),
                                onSelected = it,
                            ),
                        )
                    }
                    add(
                        PosterZoomOverlayAction(
                            icon = Icons.Rounded.ContentCopy,
                            label = stringResource(Res.string.details_copy_name),
                            onSelected = { copy(item.name) },
                        ),
                    )
                },
                // The logos are dark drawings, so they need a light pane.
                surface = Modifier
                    .clip(RoundedCornerShape(ProductionChipRadius))
                    .background(color = ProductionChipBackground),
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .height(chipHeight),
        contentAlignment = Alignment.Center,
    ) {
        if (!item.logo.isNullOrBlank()) {
            AsyncImage(
                model = item.logo,
                contentDescription = item.name,
                modifier = Modifier
                    .width(logoWidth)
                    .height(logoHeight),
                contentScale = ContentScale.Fit,
            )
        } else {
            Text(
                text = item.name,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = ProductionTextColor,
            )
        }
    }
}

private val ProductionChipRadius = 18.dp

private val ProductionChipBackground = androidx.compose.ui.graphics.Color(0xE6F5F5F5)

private val ProductionTextColor = androidx.compose.ui.graphics.Color(0xFF333333)
