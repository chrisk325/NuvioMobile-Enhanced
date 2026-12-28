package com.nuvio.app.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_night_mode_off
import nuvio.composeapp.generated.resources.player_picture_boost
import nuvio.composeapp.generated.resources.player_picture_boost_description
import nuvio.composeapp.generated.resources.player_picture_boost_tunneling
import org.jetbrains.compose.resources.stringResource

/** The steps of the picture boost switcher; 0 is off. */
internal val PICTURE_BOOST_LEVELS = listOf(0, 5, 10, 15, 20)

/** Picks how much contrast, saturation, sharpness and brightness ExoPlayer adds to the video. */
@Composable
internal fun PictureBoostSwitcher(
    level: Int,
    tunnelingEnabled: Boolean,
    onLevelSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(Res.string.player_picture_boost),
            color = colors.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(
                if (tunnelingEnabled) Res.string.player_picture_boost_tunneling else Res.string.player_picture_boost_description,
            ),
            color = colors.onSurfaceVariant,
            fontSize = 13.sp,
        )
        if (tunnelingEnabled) return@Column
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PICTURE_BOOST_LEVELS.forEach { step ->
                val selected = step == level
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) colors.primary else colors.surfaceVariant)
                        .selectable(selected = selected, role = Role.RadioButton) { onLevelSelected(step) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (step == 0) stringResource(Res.string.player_night_mode_off) else step.toString(),
                        color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = 14.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
