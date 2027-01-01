package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.glass.GlassQuality
import com.nuvio.app.core.ui.glass.GlassTuning
import com.nuvio.app.core.ui.glass.LightGlassTint
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported
import com.nuvio.app.core.ui.glass.liquidGlassSurface
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import kotlin.math.roundToInt
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_glass_bend
import nuvio.composeapp.generated.resources.settings_glass_bend_description
import nuvio.composeapp.generated.resources.settings_glass_blur
import nuvio.composeapp.generated.resources.settings_glass_blur_description
import nuvio.composeapp.generated.resources.settings_glass_colour
import nuvio.composeapp.generated.resources.settings_glass_colour_description
import nuvio.composeapp.generated.resources.settings_glass_edge
import nuvio.composeapp.generated.resources.settings_glass_edge_description
import nuvio.composeapp.generated.resources.settings_glass_light
import nuvio.composeapp.generated.resources.settings_glass_light_description
import nuvio.composeapp.generated.resources.settings_glass_preview
import nuvio.composeapp.generated.resources.settings_glass_preview_button
import nuvio.composeapp.generated.resources.settings_glass_quality
import nuvio.composeapp.generated.resources.settings_glass_quality_balanced
import nuvio.composeapp.generated.resources.settings_glass_quality_description
import nuvio.composeapp.generated.resources.settings_glass_quality_fine
import nuvio.composeapp.generated.resources.settings_glass_quality_light
import nuvio.composeapp.generated.resources.settings_glass_rainbow
import nuvio.composeapp.generated.resources.settings_glass_rainbow_description
import nuvio.composeapp.generated.resources.settings_glass_reset
import nuvio.composeapp.generated.resources.settings_glass_shadow
import nuvio.composeapp.generated.resources.settings_glass_shadow_description
import nuvio.composeapp.generated.resources.settings_glass_tint
import nuvio.composeapp.generated.resources.settings_glass_tint_description
import nuvio.composeapp.generated.resources.settings_glass_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val MostPercent = (GlassTuning.MostFactor * 100).toInt()
private const val StepPercent = 5

/** Everything there is to set about the glass and the blur of the whole app, which follows at once. */
@Composable
internal fun GlassTuningSettings(isTablet: Boolean) {
    val tuning = GlassTuning.current
    val set: (GlassTuning) -> Unit = ThemeSettingsRepository::setGlassTuning
    SettingsSection(
        title = stringResource(Res.string.settings_glass_title),
        isTablet = isTablet,
        actions = {
            if (tuning != GlassTuning.Default) {
                TextButton(onClick = { set(GlassTuning.Default) }) {
                    Text(stringResource(Res.string.settings_glass_reset))
                }
            }
        },
    ) {
        SettingsGroup(isTablet = isTablet) {
            GlassPreview()
            SettingsChipRow(
                title = stringResource(Res.string.settings_glass_quality),
                description = stringResource(Res.string.settings_glass_quality_description),
                isTablet = isTablet,
            ) {
                for (quality in GlassQuality.entries) {
                    FilterChip(
                        selected = quality == tuning.quality,
                        onClick = { set(tuning.copy(quality = quality)) },
                        label = { Text(stringResource(quality.labelRes)) },
                    )
                }
            }
            FactorRow(Res.string.settings_glass_blur, Res.string.settings_glass_blur_description, tuning.blur, isTablet) {
                set(tuning.copy(blur = it))
            }
            if (isLiquidRefractionSupported()) {
                FactorRow(Res.string.settings_glass_bend, Res.string.settings_glass_bend_description, tuning.bend, isTablet) {
                    set(tuning.copy(bend = it))
                }
                FactorRow(Res.string.settings_glass_edge, Res.string.settings_glass_edge_description, tuning.edge, isTablet) {
                    set(tuning.copy(edge = it))
                }
                FactorRow(
                    Res.string.settings_glass_rainbow,
                    Res.string.settings_glass_rainbow_description,
                    tuning.rainbow,
                    isTablet,
                    most = 100,
                ) { set(tuning.copy(rainbow = it)) }
            }
            FactorRow(Res.string.settings_glass_colour, Res.string.settings_glass_colour_description, tuning.colour, isTablet) {
                set(tuning.copy(colour = it))
            }
            FactorRow(Res.string.settings_glass_tint, Res.string.settings_glass_tint_description, tuning.tint, isTablet) {
                set(tuning.copy(tint = it))
            }
            FactorRow(Res.string.settings_glass_light, Res.string.settings_glass_light_description, tuning.light, isTablet) {
                set(tuning.copy(light = it))
            }
            FactorRow(Res.string.settings_glass_shadow, Res.string.settings_glass_shadow_description, tuning.shadow, isTablet) {
                set(tuning.copy(shadow = it))
            }
        }
    }
}

private val GlassQuality.labelRes: StringResource
    get() = when (this) {
        GlassQuality.LIGHT -> Res.string.settings_glass_quality_light
        GlassQuality.BALANCED -> Res.string.settings_glass_quality_balanced
        GlassQuality.FINE -> Res.string.settings_glass_quality_fine
    }

@Composable
private fun FactorRow(
    title: StringResource,
    description: StringResource,
    factor: Float,
    isTablet: Boolean,
    most: Int = MostPercent,
    onChange: (Float) -> Unit,
) {
    SettingsSliderRow(
        title = stringResource(title),
        description = stringResource(description),
        value = (factor * 100f).roundToInt(),
        valueText = { "$it%" },
        valueRange = 0..most,
        step = StepPercent,
        isTablet = isTablet,
        onValueChange = { onChange(it / 100f) },
    )
}

private val PreviewPanel = RoundedCornerShape(22.dp)
private val PreviewPill = RoundedCornerShape(50)

/** A panel and a button of the app's glass over something to look at through it. */
@Composable
private fun GlassPreview() {
    val backdrop = rememberNuvioBackdrop()
    Box(
        Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .height(140.dp)
            .clip(RoundedCornerShape(20.dp))
            .clearAndSetSemantics {},
    ) {
        Box(Modifier.matchParentSize().nuvioBackdropSource(backdrop).drawBehind { drawPreviewScene() })
        Row(
            Modifier.fillMaxSize().padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .liquidGlassSurface(
                        backdrop = backdrop,
                        shape = PreviewPanel,
                        tint = Color.Black.copy(alpha = 0.2f),
                        fallback = Color.Black.copy(alpha = 0.5f),
                        blurRadius = 14.dp,
                        refractionHeight = 20.dp,
                        refractionAmount = 40.dp,
                        withShadow = true,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(Res.string.settings_glass_preview),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Box(
                Modifier
                    .liquidGlassSurface(
                        backdrop = backdrop,
                        shape = PreviewPill,
                        tint = LightGlassTint,
                        fallback = LightGlassTint,
                        blurRadius = 5.dp,
                        refractionHeight = 12.dp,
                        refractionAmount = 26.dp,
                    )
                    .padding(horizontal = 22.dp, vertical = 12.dp),
            ) {
                Text(
                    stringResource(Res.string.settings_glass_preview_button),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

private fun DrawScope.drawPreviewScene() {
    drawRect(
        Brush.linearGradient(listOf(Color(0xFF14213D), Color(0xFF7B2D5B), Color(0xFFE07A3F), Color(0xFF1B6B72))),
    )
    val unit = size.height / 10f
    val dots = listOf(
        Triple(0.08f, 0.25f, Color(0xFFFFC857)), Triple(0.24f, 0.80f, Color(0xFF3DDC97)),
        Triple(0.40f, 0.20f, Color(0xFF59A5FF)), Triple(0.55f, 0.78f, Color(0xFFFF6B6B)),
        Triple(0.72f, 0.28f, Color(0xFFB388FF)), Triple(0.90f, 0.70f, Color(0xFFFFE0B2)),
    )
    for ((x, y, color) in dots) drawCircle(color, unit * 2f, Offset(size.width * x, size.height * y))
    for (line in 0..14) {
        val x = size.width * line / 14f
        drawLine(Color.White.copy(alpha = 0.35f), Offset(x, 0f), Offset(x - unit * 2f, size.height), unit * 0.18f)
    }
}
