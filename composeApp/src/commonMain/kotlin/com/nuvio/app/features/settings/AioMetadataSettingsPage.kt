package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.features.aiometadata.AioArtSource
import com.nuvio.app.features.aiometadata.AioCatalogs
import com.nuvio.app.features.aiometadata.AioMetadataRepository
import com.nuvio.app.features.aiometadata.AioMetadataSettings
import com.nuvio.app.features.aiometadata.AioPlacement
import com.nuvio.app.features.aiometadata.AioSeriesProvider
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.settings_aiometadata_anime
import nuvio.composeapp.generated.resources.settings_aiometadata_anime_description
import nuvio.composeapp.generated.resources.settings_aiometadata_background_source
import nuvio.composeapp.generated.resources.settings_aiometadata_background_source_description
import nuvio.composeapp.generated.resources.settings_aiometadata_enable
import nuvio.composeapp.generated.resources.settings_aiometadata_enable_description
import nuvio.composeapp.generated.resources.settings_aiometadata_fanart_key
import nuvio.composeapp.generated.resources.settings_aiometadata_fanart_key_description
import nuvio.composeapp.generated.resources.settings_aiometadata_language
import nuvio.composeapp.generated.resources.settings_aiometadata_language_description
import nuvio.composeapp.generated.resources.settings_aiometadata_logo_source
import nuvio.composeapp.generated.resources.settings_aiometadata_logo_source_description
import nuvio.composeapp.generated.resources.settings_aiometadata_placement
import nuvio.composeapp.generated.resources.settings_aiometadata_placement_description
import nuvio.composeapp.generated.resources.settings_aiometadata_placement_fallback
import nuvio.composeapp.generated.resources.settings_aiometadata_placement_primary
import nuvio.composeapp.generated.resources.settings_aiometadata_poster_source
import nuvio.composeapp.generated.resources.settings_aiometadata_poster_source_description
import nuvio.composeapp.generated.resources.settings_aiometadata_rpdb_key
import nuvio.composeapp.generated.resources.settings_aiometadata_rpdb_key_description
import nuvio.composeapp.generated.resources.settings_aiometadata_search
import nuvio.composeapp.generated.resources.settings_aiometadata_search_description
import nuvio.composeapp.generated.resources.settings_aiometadata_section_api_keys
import nuvio.composeapp.generated.resources.settings_aiometadata_section_artwork
import nuvio.composeapp.generated.resources.settings_aiometadata_section_catalogs
import nuvio.composeapp.generated.resources.settings_aiometadata_section_catalogs_description
import nuvio.composeapp.generated.resources.settings_aiometadata_section_metadata
import nuvio.composeapp.generated.resources.settings_aiometadata_section_title
import nuvio.composeapp.generated.resources.settings_aiometadata_series_provider
import nuvio.composeapp.generated.resources.settings_aiometadata_series_provider_description
import nuvio.composeapp.generated.resources.settings_aiometadata_tmdb_key
import nuvio.composeapp.generated.resources.settings_aiometadata_tmdb_key_description
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_key
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_key_description
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.aioMetadataSettingsContent(
    isTablet: Boolean,
) {
    item {
        val settings = rememberAioMetadataSettings()
        val controlsEnabled = settings.enabled
        SettingsSection(
            title = stringResource(Res.string.settings_aiometadata_section_title),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_aiometadata_enable),
                    description = stringResource(Res.string.settings_aiometadata_enable_description),
                    checked = settings.enabled,
                    isTablet = isTablet,
                    onCheckedChange = AioMetadataRepository::setEnabled,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsChipRow(
                    title = stringResource(Res.string.settings_aiometadata_placement),
                    description = stringResource(Res.string.settings_aiometadata_placement_description),
                    isTablet = isTablet,
                ) {
                    Chip(
                        label = stringResource(Res.string.settings_aiometadata_placement_primary),
                        selected = settings.placement == AioPlacement.PRIMARY,
                        onClick = { AioMetadataRepository.update { it.copy(placement = AioPlacement.PRIMARY) } },
                    )
                    Chip(
                        label = stringResource(Res.string.settings_aiometadata_placement_fallback),
                        selected = settings.placement == AioPlacement.FALLBACK,
                        onClick = { AioMetadataRepository.update { it.copy(placement = AioPlacement.FALLBACK) } },
                    )
                }
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        val controlsEnabled = settings.enabled
        SettingsSection(
            title = stringResource(Res.string.settings_aiometadata_section_metadata),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                AioTextSettingRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_language),
                    description = stringResource(Res.string.settings_aiometadata_language_description),
                    value = settings.language,
                    secret = false,
                    onCommit = { value -> AioMetadataRepository.update { it.copy(language = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsChipRow(
                    title = stringResource(Res.string.settings_aiometadata_series_provider),
                    description = stringResource(Res.string.settings_aiometadata_series_provider_description),
                    isTablet = isTablet,
                ) {
                    AioSeriesProvider.entries.forEach { provider ->
                        Chip(
                            label = when (provider) {
                                AioSeriesProvider.TMDB -> "TMDB"
                                AioSeriesProvider.TVDB -> "TVDB"
                                AioSeriesProvider.TVMAZE -> "TVmaze"
                            },
                            selected = settings.seriesProvider == provider,
                            onClick = { AioMetadataRepository.update { it.copy(seriesProvider = provider) } },
                        )
                    }
                }
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_aiometadata_anime),
                    description = stringResource(Res.string.settings_aiometadata_anime_description),
                    checked = settings.animeMetadata,
                    enabled = controlsEnabled,
                    isTablet = isTablet,
                    onCheckedChange = { value -> AioMetadataRepository.update { it.copy(animeMetadata = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_aiometadata_search),
                    description = stringResource(Res.string.settings_aiometadata_search_description),
                    checked = settings.searchEnabled,
                    enabled = controlsEnabled,
                    isTablet = isTablet,
                    onCheckedChange = { value -> AioMetadataRepository.update { it.copy(searchEnabled = value) } },
                )
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        val controlsEnabled = settings.enabled
        SettingsSection(
            title = stringResource(Res.string.settings_aiometadata_section_artwork),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                AioArtSourceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_poster_source),
                    description = stringResource(Res.string.settings_aiometadata_poster_source_description),
                    sources = listOf(AioArtSource.TMDB, AioArtSource.FANART, AioArtSource.TVDB, AioArtSource.RPDB),
                    selected = settings.posterSource,
                    onSelect = { source -> AioMetadataRepository.update { it.copy(posterSource = source) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AioArtSourceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_background_source),
                    description = stringResource(Res.string.settings_aiometadata_background_source_description),
                    sources = listOf(AioArtSource.TMDB, AioArtSource.FANART, AioArtSource.TVDB),
                    selected = settings.backgroundSource,
                    onSelect = { source -> AioMetadataRepository.update { it.copy(backgroundSource = source) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AioArtSourceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_logo_source),
                    description = stringResource(Res.string.settings_aiometadata_logo_source_description),
                    sources = listOf(AioArtSource.TMDB, AioArtSource.FANART, AioArtSource.TVDB),
                    selected = settings.logoSource,
                    onSelect = { source -> AioMetadataRepository.update { it.copy(logoSource = source) } },
                )
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        val controlsEnabled = settings.enabled
        SettingsSection(
            title = stringResource(Res.string.settings_aiometadata_section_api_keys),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                AioTextSettingRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_tmdb_key),
                    description = stringResource(Res.string.settings_aiometadata_tmdb_key_description),
                    value = settings.tmdbApiKey,
                    secret = true,
                    onCommit = { value -> AioMetadataRepository.update { it.copy(tmdbApiKey = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AioTextSettingRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_tvdb_key),
                    description = stringResource(Res.string.settings_aiometadata_tvdb_key_description),
                    value = settings.tvdbApiKey,
                    secret = true,
                    onCommit = { value -> AioMetadataRepository.update { it.copy(tvdbApiKey = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AioTextSettingRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_fanart_key),
                    description = stringResource(Res.string.settings_aiometadata_fanart_key_description),
                    value = settings.fanartApiKey,
                    secret = true,
                    onCommit = { value -> AioMetadataRepository.update { it.copy(fanartApiKey = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AioTextSettingRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_rpdb_key),
                    description = stringResource(Res.string.settings_aiometadata_rpdb_key_description),
                    value = settings.rpdbApiKey,
                    secret = true,
                    onCommit = { value -> AioMetadataRepository.update { it.copy(rpdbApiKey = value) } },
                )
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        val controlsEnabled = settings.enabled
        SettingsSection(
            title = stringResource(Res.string.settings_aiometadata_section_catalogs),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                Text(
                    text = stringResource(Res.string.settings_aiometadata_section_catalogs_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(
                        horizontal = if (isTablet) 20.dp else 16.dp,
                        vertical = if (isTablet) 16.dp else 14.dp,
                    ),
                )
                AioCatalogs.all.forEach { catalog ->
                    val animeOff = catalog.type == "anime" && !settings.animeMetadata
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSwitchRow(
                        title = catalog.name,
                        description = when (catalog.type) {
                            "movie" -> "Movies"
                            "series" -> "Series"
                            else -> "Anime"
                        },
                        checked = catalog.key in settings.enabledCatalogs,
                        enabled = controlsEnabled && !animeOff,
                        isTablet = isTablet,
                        onCheckedChange = { value -> AioMetadataRepository.setCatalogEnabled(catalog.key, value) },
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberAioMetadataSettings(): AioMetadataSettings {
    val settings by remember {
        AioMetadataRepository.ensureLoaded()
        AioMetadataRepository.settings
    }.collectAsStateWithLifecycle()
    return settings
}

@Composable
private fun AioArtSourceRow(
    isTablet: Boolean,
    title: String,
    description: String,
    sources: List<AioArtSource>,
    selected: AioArtSource,
    onSelect: (AioArtSource) -> Unit,
) {
    SettingsChipRow(
        title = title,
        description = description,
        isTablet = isTablet,
    ) {
        sources.forEach { source ->
            Chip(
                label = when (source) {
                    AioArtSource.TMDB -> "TMDB"
                    AioArtSource.FANART -> "Fanart.tv"
                    AioArtSource.TVDB -> "TVDB"
                    AioArtSource.RPDB -> "RPDB"
                },
                selected = selected == source,
                onClick = { onSelect(source) },
            )
        }
    }
}

@Composable
private fun AioTextSettingRow(
    isTablet: Boolean,
    title: String,
    description: String,
    value: String,
    secret: Boolean,
    onCommit: (String) -> Unit,
) {
    var draft by rememberSaveable(value) { mutableStateOf(value) }
    val normalizedDraft = draft.trim()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = if (isTablet) 16.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (secret) {
            SettingsSecretTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth(),
                label = title,
            )
        } else {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(title) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    disabledContainerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        }
        Button(
            onClick = {
                draft = normalizedDraft
                onCommit(normalizedDraft)
            },
            enabled = normalizedDraft != value,
        ) {
            Text(stringResource(Res.string.action_save))
        }
    }
}
