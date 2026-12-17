package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.player.AndroidAudioChannels
import com.nuvio.app.features.player.AndroidPlaybackEngine
import com.nuvio.app.features.player.AudioLanguageOption
import com.nuvio.app.features.player.AvailableLanguageOptions
import com.nuvio.app.features.player.IosAudioOutputMode
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.languageLabelForCode
import com.nuvio.app.isIos
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.features.player.PlayerSettingsUiState

@Composable
internal fun PlaybackAudioSettings(
    isTablet: Boolean,
    settings: PlayerSettingsUiState,
) {
    var showPreferredAudioDialog by remember { mutableStateOf(false) }
    var showSecondaryAudioDialog by remember { mutableStateOf(false) }
    var showIosAudioOutputDialog by remember { mutableStateOf(false) }
    var showAudioChannelsDialog by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(if (isTablet) 18.dp else 12.dp)) {
        SettingsSection(
            title = stringResource(Res.string.settings_playback_page_audio),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_playback_preferred_audio_language),
                    description = when (settings.preferredAudioLanguage) {
                        AudioLanguageOption.DEFAULT -> stringResource(Res.string.settings_playback_option_default)
                        AudioLanguageOption.DEVICE -> stringResource(Res.string.settings_playback_option_device_language)
                        AudioLanguageOption.ORIGINAL -> stringResource(Res.string.settings_playback_option_original)
                        else -> languageLabelForCode(settings.preferredAudioLanguage)
                    },
                    enabled = !settings.externalPlayerEnabled,
                    isTablet = isTablet,
                    onClick = { showPreferredAudioDialog = true },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_playback_secondary_audio_language),
                    description = languageLabelForCode(settings.secondaryPreferredAudioLanguage),
                    enabled = !settings.externalPlayerEnabled,
                    isTablet = isTablet,
                    onClick = { showSecondaryAudioDialog = true },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_playback_night_mode_button),
                    description = stringResource(Res.string.settings_playback_night_mode_button_description),
                    checked = settings.nightModeButtonEnabled,
                    enabled = !settings.externalPlayerEnabled,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setNightModeButtonEnabled,
                )
                if (!isIos) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSwitchRow(
                        title = stringResource(Res.string.settings_playback_remember_audio_delay),
                        description = stringResource(Res.string.settings_playback_remember_audio_delay_description),
                        checked = settings.rememberAudioDelayPerDevice,
                        enabled = !settings.externalPlayerEnabled,
                        isTablet = isTablet,
                        onCheckedChange = PlayerSettingsRepository::setRememberAudioDelayPerDevice,
                    )
                }
            }
        }

        if (!isIos) {
            SettingsSection(
                title = stringResource(Res.string.settings_playback_audio_output_section),
                isTablet = isTablet,
            ) {
                SettingsGroup(isTablet = isTablet) {
                    SettingsNavigationRow(
                        title = stringResource(Res.string.settings_playback_audio_channels),
                        description = androidAudioChannelsLabel(settings.androidAudioChannels),
                        // ExoPlayer only: libmpv keeps its own audio output.
                        enabled = !settings.externalPlayerEnabled &&
                            settings.androidPlaybackEngine != AndroidPlaybackEngine.Libmpv,
                        isTablet = isTablet,
                        onClick = { showAudioChannelsDialog = true },
                    )
                }
            }
        }

        if (isIos) {
            SettingsSection(
                title = stringResource(Res.string.settings_playback_ios_audio_output_section),
                isTablet = isTablet,
            ) {
                SettingsGroup(isTablet = isTablet) {
                    SettingsNavigationRow(
                        title = stringResource(Res.string.settings_playback_ios_audio_output),
                        description = settings.iosAudioOutputMode.label,
                        isTablet = isTablet,
                        onClick = { showIosAudioOutputDialog = true },
                    )
                }
            }
        }
    }

    if (showAudioChannelsDialog) {
        SettingsChoiceDialog(
            title = stringResource(Res.string.settings_playback_audio_channels_dialog),
            options = AndroidAudioChannels.entries,
            selected = settings.androidAudioChannels,
            label = { androidAudioChannelsLabel(it) },
            description = {
                when (it) {
                    AndroidAudioChannels.Automatic -> stringResource(Res.string.settings_playback_audio_channels_automatic_desc)
                    AndroidAudioChannels.Stereo -> stringResource(Res.string.settings_playback_audio_channels_stereo_desc)
                    AndroidAudioChannels.Surround51,
                    AndroidAudioChannels.Surround71 -> stringResource(Res.string.settings_playback_audio_channels_surround_desc)
                }
            },
            onSelect = {
                PlayerSettingsRepository.setAndroidAudioChannels(it)
                showAudioChannelsDialog = false
            },
            onDismiss = { showAudioChannelsDialog = false },
        )
    }

    if (showPreferredAudioDialog) {
        val originalHint = stringResource(Res.string.settings_playback_option_original_hint)
        LanguageSelectionDialog(
            title = stringResource(Res.string.settings_playback_preferred_audio_language),
            options = listOf(
                LanguageSelectionOption(AudioLanguageOption.DEFAULT, stringResource(Res.string.settings_playback_option_default)),
                LanguageSelectionOption(AudioLanguageOption.DEVICE, stringResource(Res.string.settings_playback_option_device_language)),
                LanguageSelectionOption(AudioLanguageOption.ORIGINAL, stringResource(Res.string.settings_playback_option_original), description = originalHint),
            ) + AvailableLanguageOptions.map { option ->
                LanguageSelectionOption(option.code, stringResource(option.labelRes))
            },
            selectedValue = settings.preferredAudioLanguage,
            onSelect = { value ->
                PlayerSettingsRepository.setPreferredAudioLanguage(value ?: AudioLanguageOption.DEVICE)
                showPreferredAudioDialog = false
            },
            onDismiss = { showPreferredAudioDialog = false },
        )
    }

    if (showSecondaryAudioDialog) {
        val originalHint = stringResource(Res.string.settings_playback_option_original_hint)
        LanguageSelectionDialog(
            title = stringResource(Res.string.settings_playback_secondary_audio_language),
            options = listOf(
                LanguageSelectionOption(null, stringResource(Res.string.settings_playback_option_none)),
                LanguageSelectionOption(AudioLanguageOption.ORIGINAL, stringResource(Res.string.settings_playback_option_original), description = originalHint),
            ) + AvailableLanguageOptions.map { option ->
                LanguageSelectionOption(option.code, stringResource(option.labelRes))
            },
            selectedValue = settings.secondaryPreferredAudioLanguage,
            onSelect = { value ->
                PlayerSettingsRepository.setSecondaryPreferredAudioLanguage(value)
                showSecondaryAudioDialog = false
            },
            onDismiss = { showSecondaryAudioDialog = false },
        )
    }

    if (showIosAudioOutputDialog) {
        SettingsChoiceDialog(
            title = stringResource(Res.string.settings_playback_ios_audio_output_dialog),
            options = IosAudioOutputMode.selectableEntries,
            selected = settings.iosAudioOutputMode,
            label = { it.label },
            description = {
                when (it) {
                    IosAudioOutputMode.Auto -> stringResource(Res.string.settings_playback_ios_audio_output_auto_desc)
                    IosAudioOutputMode.AvFoundation -> stringResource(Res.string.settings_playback_ios_audio_output_avfoundation_desc)
                    IosAudioOutputMode.AudioUnit -> stringResource(Res.string.settings_playback_ios_audio_output_audiounit_desc)
                }
            },
            onSelect = {
                PlayerSettingsRepository.setIosAudioOutputMode(it)
                showIosAudioOutputDialog = false
            },
            onDismiss = { showIosAudioOutputDialog = false },
        )
    }
}

@Composable
private fun androidAudioChannelsLabel(channels: AndroidAudioChannels): String = when (channels) {
    AndroidAudioChannels.Automatic -> stringResource(Res.string.settings_playback_audio_channels_automatic)
    AndroidAudioChannels.Stereo -> stringResource(Res.string.settings_playback_audio_channels_stereo)
    AndroidAudioChannels.Surround51 -> stringResource(Res.string.settings_playback_audio_channels_51)
    AndroidAudioChannels.Surround71 -> stringResource(Res.string.settings_playback_audio_channels_71)
}
