package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.nuvio.app.features.player.DolbyVisionMode
import com.nuvio.app.features.player.DolbyVisionP5Status
import com.nuvio.app.features.player.DolbyVisionSettings
import com.nuvio.app.features.player.PlayerSettingsRepository
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** ExoPlayer's Dolby Vision and HDR10+ options. */
@Composable
internal fun PlaybackDolbyVisionSettings(
    isTablet: Boolean,
    settings: DolbyVisionSettings,
    enabled: Boolean,
) {
    var showModeDialog by remember { mutableStateOf(false) }
    var showConversionModeDialog by remember { mutableStateOf(false) }
    val lastProfile5Note by DolbyVisionP5Status.lastNote.collectAsState()
    val conversionEnabled = enabled && settings.convertsManually

    SettingsSection(
        title = stringResource(Res.string.settings_playback_section_dolby_vision),
        isTablet = isTablet,
    ) {
        SettingsGroup(isTablet = isTablet) {
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_playback_dolby_vision_mode),
                description = dolbyVisionModeLabel(settings.mode),
                enabled = enabled,
                isTablet = isTablet,
                onClick = { showModeDialog = true },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_playback_dv7_preserve_mapping),
                description = stringResource(Res.string.settings_playback_dv7_preserve_mapping_description),
                checked = settings.convertsManually && settings.preserveMapping,
                enabled = conversionEnabled,
                isTablet = isTablet,
                onCheckedChange = { PlayerSettingsRepository.setDolbyVision(settings.copy(preserveMapping = it)) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_playback_dv_conversion_mode),
                description = conversionModeLabel(settings.conversionMode.takeIf { settings.convertsManually }),
                enabled = conversionEnabled,
                isTablet = isTablet,
                onClick = { showConversionModeDialog = true },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_playback_dv5_to_dv81),
                description = stringResource(Res.string.settings_playback_dv5_to_dv81_description),
                checked = settings.convertsManually && settings.convertProfile5,
                enabled = conversionEnabled,
                isTablet = isTablet,
                onCheckedChange = { PlayerSettingsRepository.setDolbyVision(settings.copy(convertProfile5 = it)) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_playback_dv5_to_hdr10),
                description = stringResource(Res.string.settings_playback_dv5_to_hdr10_description),
                checked = settings.mapProfile5ToHdr10,
                enabled = enabled,
                isTablet = isTablet,
                onCheckedChange = { PlayerSettingsRepository.setDolbyVision(settings.copy(mapProfile5ToHdr10 = it)) },
            )
            lastProfile5Note?.takeIf { settings.mapProfile5ToHdr10 }?.let { note ->
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_playback_dv5_last_video),
                    description = note,
                    enabled = false,
                    isTablet = isTablet,
                    onClick = {},
                )
            }
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_playback_strip_hdr10plus),
                description = stringResource(Res.string.settings_playback_strip_hdr10plus_description),
                checked = settings.stripHdr10Plus,
                enabled = enabled,
                isTablet = isTablet,
                onCheckedChange = { PlayerSettingsRepository.setDolbyVision(settings.copy(stripHdr10Plus = it)) },
            )
        }
    }

    if (showModeDialog) {
        SettingsChoiceDialog(
            title = stringResource(Res.string.settings_playback_dolby_vision_mode),
            options = DolbyVisionMode.entries,
            selected = settings.mode,
            label = { dolbyVisionModeLabel(it) },
            description = { dolbyVisionModeDescription(it) },
            onSelect = {
                PlayerSettingsRepository.setDolbyVision(settings.copy(mode = it))
                showModeDialog = false
            },
            onDismiss = { showModeDialog = false },
        )
    }

    if (showConversionModeDialog) {
        SettingsChoiceDialog(
            title = stringResource(Res.string.settings_playback_dv_conversion_mode),
            options = listOf<Int?>(null) + DolbyVisionSettings.CONVERSION_MODES,
            selected = settings.conversionMode,
            label = { conversionModeLabel(it) },
            description = { conversionModeDescription(it) },
            onSelect = {
                PlayerSettingsRepository.setDolbyVision(settings.copy(conversionMode = it))
                showConversionModeDialog = false
            },
            onDismiss = { showConversionModeDialog = false },
        )
    }
}

@Composable
private fun dolbyVisionModeLabel(mode: DolbyVisionMode): String = when (mode) {
    DolbyVisionMode.Auto -> stringResource(Res.string.settings_playback_dolby_vision_mode_auto)
    DolbyVisionMode.Hdr10BaseLayer -> stringResource(Res.string.settings_playback_dolby_vision_mode_base_layer)
    DolbyVisionMode.ConvertToDv81 -> stringResource(Res.string.settings_playback_dolby_vision_mode_dv81)
    DolbyVisionMode.StripAll -> stringResource(Res.string.settings_playback_dolby_vision_mode_strip)
    DolbyVisionMode.Off -> stringResource(Res.string.settings_playback_dolby_vision_mode_off)
}

@Composable
private fun dolbyVisionModeDescription(mode: DolbyVisionMode): String = when (mode) {
    DolbyVisionMode.Auto -> stringResource(Res.string.settings_playback_dolby_vision_mode_auto_description)
    DolbyVisionMode.Hdr10BaseLayer -> stringResource(Res.string.settings_playback_dolby_vision_mode_base_layer_description)
    DolbyVisionMode.ConvertToDv81 -> stringResource(Res.string.settings_playback_dolby_vision_mode_dv81_description)
    DolbyVisionMode.StripAll -> stringResource(Res.string.settings_playback_dolby_vision_mode_strip_description)
    DolbyVisionMode.Off -> stringResource(Res.string.settings_playback_dolby_vision_mode_off_description)
}

@Composable
private fun conversionModeLabel(mode: Int?): String = when (mode) {
    0 -> stringResource(Res.string.settings_playback_dv_conversion_mode_0)
    1 -> stringResource(Res.string.settings_playback_dv_conversion_mode_1)
    2 -> stringResource(Res.string.settings_playback_dv_conversion_mode_2)
    3 -> stringResource(Res.string.settings_playback_dv_conversion_mode_3)
    4 -> stringResource(Res.string.settings_playback_dv_conversion_mode_4)
    else -> stringResource(Res.string.settings_playback_dv_conversion_mode_auto)
}

@Composable
private fun conversionModeDescription(mode: Int?): String = when (mode) {
    0 -> stringResource(Res.string.settings_playback_dv_conversion_mode_0_description)
    1 -> stringResource(Res.string.settings_playback_dv_conversion_mode_1_description)
    2 -> stringResource(Res.string.settings_playback_dv_conversion_mode_2_description)
    3 -> stringResource(Res.string.settings_playback_dv_conversion_mode_3_description)
    4 -> stringResource(Res.string.settings_playback_dv_conversion_mode_4_description)
    else -> stringResource(Res.string.settings_playback_dv_conversion_mode_auto_description)
}
