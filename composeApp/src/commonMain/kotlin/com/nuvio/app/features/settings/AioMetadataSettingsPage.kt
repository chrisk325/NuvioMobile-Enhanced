package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.nuvio.app.features.aiometadata.AioKeyKind
import com.nuvio.app.features.aiometadata.hasKeyFor
import com.nuvio.app.features.home.HomeRepository
import nuvio.composeapp.generated.resources.catalog_refresh
import nuvio.composeapp.generated.resources.settings_aiometadata_catalog_discover_only
import nuvio.composeapp.generated.resources.settings_aiometadata_catalog_show_on_home
import nuvio.composeapp.generated.resources.settings_aiometadata_section_catalog_refresh
import nuvio.composeapp.generated.resources.settings_aiometadata_section_catalog_refresh_description
import nuvio.composeapp.generated.resources.settings_aiometadata_catalog_refresh_interval
import nuvio.composeapp.generated.resources.settings_aiometadata_catalog_refresh_hours
import nuvio.composeapp.generated.resources.settings_aiometadata_catalog_refresh_interval_description
import nuvio.composeapp.generated.resources.settings_aiometadata_catalog_refresh_all
import nuvio.composeapp.generated.resources.settings_aiometadata_catalog_refresh_all_description
import nuvio.composeapp.generated.resources.settings_aiometadata_lumiere_url
import nuvio.composeapp.generated.resources.settings_aiometadata_lumiere_url_description
import nuvio.composeapp.generated.resources.settings_aiometadata_needs_lumiere
import nuvio.composeapp.generated.resources.settings_aiometadata_needs_tvdb
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.features.aiometadata.AioAgeRating
import com.nuvio.app.features.aiometadata.AioAnimeIdProvider
import com.nuvio.app.features.aiometadata.AioAnimeProvider
import com.nuvio.app.features.aiometadata.AioAnimeSearchProvider
import com.nuvio.app.features.aiometadata.AioMetadataAddon
import com.nuvio.app.features.aiometadata.AioSimklSearch
import com.nuvio.app.features.aiometadata.animeMovieSearchProvider
import com.nuvio.app.features.aiometadata.animeSeriesSearchProvider
import com.nuvio.app.features.aiometadata.AioArtChoice
import com.nuvio.app.features.aiometadata.AioArtSource
import com.nuvio.app.features.aiometadata.AioCatalogs
import com.nuvio.app.features.aiometadata.AioContentKind
import com.nuvio.app.features.aiometadata.AioCustomList
import com.nuvio.app.features.aiometadata.AioListSource
import com.nuvio.app.features.aiometadata.AioMetadataRepository
import com.nuvio.app.features.aiometadata.AioMetadataSettings
import com.nuvio.app.features.aiometadata.AioMovieProvider
import com.nuvio.app.features.aiometadata.AioPlacement
import com.nuvio.app.features.aiometadata.AioPosterRatingProvider
import com.nuvio.app.features.aiometadata.AioSearchProvider
import com.nuvio.app.features.aiometadata.AioPeopleSearchProvider
import nuvio.composeapp.generated.resources.settings_aiometadata_people_search_provider
import nuvio.composeapp.generated.resources.settings_aiometadata_people_search_provider_description
import com.nuvio.app.features.aiometadata.AioSeriesProvider
import com.nuvio.app.features.aiometadata.AioStreamingServices
import com.nuvio.app.features.aiometadata.AioTvdbSeasonType
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.action_reset
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.settings_aiometadata_catalog_name
import nuvio.composeapp.generated.resources.settings_aiometadata_catalog_default_name
import nuvio.composeapp.generated.resources.settings_aiometadata_catalog_rename
import nuvio.composeapp.generated.resources.settings_aiometadata_section_catalog_names_description
import nuvio.composeapp.generated.resources.settings_aiometadata_section_catalog_names
import nuvio.composeapp.generated.resources.settings_aiometadata_age_rating
import nuvio.composeapp.generated.resources.settings_aiometadata_age_rating_description
import nuvio.composeapp.generated.resources.settings_aiometadata_ai_model
import nuvio.composeapp.generated.resources.settings_aiometadata_ai_model_description
import nuvio.composeapp.generated.resources.settings_aiometadata_ai_search
import nuvio.composeapp.generated.resources.settings_aiometadata_ai_search_description
import nuvio.composeapp.generated.resources.settings_aiometadata_anime_id_provider
import nuvio.composeapp.generated.resources.settings_aiometadata_anime_id_provider_description
import nuvio.composeapp.generated.resources.settings_aiometadata_anime_provider
import nuvio.composeapp.generated.resources.settings_aiometadata_anime_provider_description
import nuvio.composeapp.generated.resources.settings_aiometadata_anime_movie_search
import nuvio.composeapp.generated.resources.settings_aiometadata_anime_search_provider_description
import nuvio.composeapp.generated.resources.settings_aiometadata_anime_series_search
import nuvio.composeapp.generated.resources.settings_aiometadata_any_region
import nuvio.composeapp.generated.resources.settings_aiometadata_art_source_description
import nuvio.composeapp.generated.resources.settings_aiometadata_attribution
import nuvio.composeapp.generated.resources.settings_aiometadata_attribution_description
import nuvio.composeapp.generated.resources.settings_aiometadata_background_source
import nuvio.composeapp.generated.resources.settings_aiometadata_background_source_description
import nuvio.composeapp.generated.resources.settings_aiometadata_blur_thumbs
import nuvio.composeapp.generated.resources.settings_aiometadata_blur_thumbs_description
import nuvio.composeapp.generated.resources.settings_aiometadata_cast_count
import nuvio.composeapp.generated.resources.settings_aiometadata_cast_count_description
import nuvio.composeapp.generated.resources.settings_aiometadata_custom
import nuvio.composeapp.generated.resources.settings_aiometadata_display_age_rating
import nuvio.composeapp.generated.resources.settings_aiometadata_display_age_rating_description
import nuvio.composeapp.generated.resources.settings_aiometadata_enable
import nuvio.composeapp.generated.resources.settings_aiometadata_enable_description
import nuvio.composeapp.generated.resources.settings_aiometadata_english_art
import nuvio.composeapp.generated.resources.settings_aiometadata_english_art_description
import nuvio.composeapp.generated.resources.settings_aiometadata_fanart_key
import nuvio.composeapp.generated.resources.settings_aiometadata_fanart_key_description
import nuvio.composeapp.generated.resources.settings_aiometadata_force_anime
import nuvio.composeapp.generated.resources.settings_aiometadata_force_anime_description
import nuvio.composeapp.generated.resources.settings_aiometadata_gemini_key
import nuvio.composeapp.generated.resources.settings_aiometadata_gemini_key_description
import nuvio.composeapp.generated.resources.settings_aiometadata_hide_unreleased_digital
import nuvio.composeapp.generated.resources.settings_aiometadata_hide_unreleased_digital_description
import nuvio.composeapp.generated.resources.settings_aiometadata_hide_unreleased_shows
import nuvio.composeapp.generated.resources.settings_aiometadata_hide_unreleased_shows_description
import nuvio.composeapp.generated.resources.settings_aiometadata_include_adult
import nuvio.composeapp.generated.resources.settings_aiometadata_include_adult_description
import nuvio.composeapp.generated.resources.settings_aiometadata_kind_anime
import nuvio.composeapp.generated.resources.settings_aiometadata_kind_movies
import nuvio.composeapp.generated.resources.settings_aiometadata_kind_series
import nuvio.composeapp.generated.resources.settings_aiometadata_language
import nuvio.composeapp.generated.resources.settings_aiometadata_language_description
import nuvio.composeapp.generated.resources.settings_aiometadata_list_add
import nuvio.composeapp.generated.resources.settings_aiometadata_list_add_button
import nuvio.composeapp.generated.resources.settings_aiometadata_list_disable
import nuvio.composeapp.generated.resources.settings_aiometadata_list_enable
import nuvio.composeapp.generated.resources.settings_aiometadata_list_name
import nuvio.composeapp.generated.resources.settings_aiometadata_list_reference
import nuvio.composeapp.generated.resources.settings_aiometadata_list_remove
import nuvio.composeapp.generated.resources.settings_aiometadata_list_source
import nuvio.composeapp.generated.resources.settings_aiometadata_list_source_description
import nuvio.composeapp.generated.resources.settings_aiometadata_list_type
import nuvio.composeapp.generated.resources.settings_aiometadata_list_type_all
import nuvio.composeapp.generated.resources.settings_aiometadata_list_type_description
import nuvio.composeapp.generated.resources.settings_aiometadata_logo_source
import nuvio.composeapp.generated.resources.settings_aiometadata_logo_source_description
import nuvio.composeapp.generated.resources.settings_aiometadata_mdblist_key
import nuvio.composeapp.generated.resources.settings_aiometadata_mdblist_key_description
import nuvio.composeapp.generated.resources.settings_aiometadata_movie_provider
import nuvio.composeapp.generated.resources.settings_aiometadata_movie_provider_description
import nuvio.composeapp.generated.resources.settings_aiometadata_movie_search
import nuvio.composeapp.generated.resources.settings_aiometadata_off
import nuvio.composeapp.generated.resources.settings_aiometadata_original_lang_art
import nuvio.composeapp.generated.resources.settings_aiometadata_original_lang_art_description
import nuvio.composeapp.generated.resources.settings_aiometadata_pattern_background
import nuvio.composeapp.generated.resources.settings_aiometadata_pattern_description
import nuvio.composeapp.generated.resources.settings_aiometadata_pattern_landscape
import nuvio.composeapp.generated.resources.settings_aiometadata_pattern_logo
import nuvio.composeapp.generated.resources.settings_aiometadata_pattern_poster
import nuvio.composeapp.generated.resources.settings_aiometadata_pattern_thumbnail
import nuvio.composeapp.generated.resources.settings_aiometadata_patterns_description
import nuvio.composeapp.generated.resources.settings_aiometadata_people_search
import nuvio.composeapp.generated.resources.settings_aiometadata_people_search_description
import nuvio.composeapp.generated.resources.settings_aiometadata_everywhere
import nuvio.composeapp.generated.resources.settings_aiometadata_everywhere_description
import nuvio.composeapp.generated.resources.settings_aiometadata_placement
import nuvio.composeapp.generated.resources.settings_aiometadata_placement_description
import nuvio.composeapp.generated.resources.settings_aiometadata_placement_fallback
import nuvio.composeapp.generated.resources.settings_aiometadata_placement_primary
import nuvio.composeapp.generated.resources.settings_aiometadata_poster_source
import nuvio.composeapp.generated.resources.settings_aiometadata_rating_country
import nuvio.composeapp.generated.resources.settings_aiometadata_rating_country_description
import nuvio.composeapp.generated.resources.settings_aiometadata_rating_provider
import nuvio.composeapp.generated.resources.settings_aiometadata_rating_provider_description
import nuvio.composeapp.generated.resources.settings_aiometadata_rpdb_key
import nuvio.composeapp.generated.resources.settings_aiometadata_rpdb_key_description
import nuvio.composeapp.generated.resources.settings_aiometadata_search
import nuvio.composeapp.generated.resources.settings_aiometadata_search_description
import nuvio.composeapp.generated.resources.settings_aiometadata_search_provider_description
import nuvio.composeapp.generated.resources.settings_aiometadata_section_api_keys
import nuvio.composeapp.generated.resources.settings_aiometadata_section_artwork
import nuvio.composeapp.generated.resources.settings_aiometadata_section_catalogs
import nuvio.composeapp.generated.resources.settings_aiometadata_section_catalogs_description
import nuvio.composeapp.generated.resources.settings_aiometadata_section_display
import nuvio.composeapp.generated.resources.settings_aiometadata_section_filters
import nuvio.composeapp.generated.resources.settings_aiometadata_section_lists
import nuvio.composeapp.generated.resources.settings_aiometadata_section_lists_description
import nuvio.composeapp.generated.resources.settings_aiometadata_section_metadata
import nuvio.composeapp.generated.resources.settings_aiometadata_section_rating_posters
import nuvio.composeapp.generated.resources.settings_aiometadata_section_streaming
import nuvio.composeapp.generated.resources.settings_aiometadata_section_streaming_description
import nuvio.composeapp.generated.resources.settings_aiometadata_section_title
import nuvio.composeapp.generated.resources.settings_aiometadata_series_provider
import nuvio.composeapp.generated.resources.settings_aiometadata_series_provider_description
import nuvio.composeapp.generated.resources.settings_aiometadata_series_search
import nuvio.composeapp.generated.resources.settings_aiometadata_sfw
import nuvio.composeapp.generated.resources.settings_aiometadata_sfw_description
import nuvio.composeapp.generated.resources.settings_aiometadata_show_prefix
import nuvio.composeapp.generated.resources.settings_aiometadata_show_prefix_description
import nuvio.composeapp.generated.resources.settings_aiometadata_skip_filler
import nuvio.composeapp.generated.resources.settings_aiometadata_skip_filler_description
import nuvio.composeapp.generated.resources.settings_aiometadata_skip_recap
import nuvio.composeapp.generated.resources.settings_aiometadata_skip_recap_description
import nuvio.composeapp.generated.resources.settings_aiometadata_tmdb_key
import nuvio.composeapp.generated.resources.settings_aiometadata_tmdb_key_description
import nuvio.composeapp.generated.resources.settings_aiometadata_top_key
import nuvio.composeapp.generated.resources.settings_aiometadata_top_key_description
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_key
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_key_description
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_season_type
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_season_type_description
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.nuvio.app.features.aiometadata.AioTvdbShowInfo
import com.nuvio.app.features.aiometadata.AioTvdbShows
import com.nuvio.app.features.aiometadata.AioSeasonNumbering
import com.nuvio.app.features.aiometadata.AioTrailerProvider
import com.nuvio.app.features.aiometadata.AioAnimeEpisodeDates
import nuvio.composeapp.generated.resources.settings_aiometadata_skip_mixed
import nuvio.composeapp.generated.resources.settings_aiometadata_skip_mixed_description
import nuvio.composeapp.generated.resources.settings_aiometadata_mark_episodes
import nuvio.composeapp.generated.resources.settings_aiometadata_mark_episodes_description
import nuvio.composeapp.generated.resources.settings_aiometadata_use_imdb_id
import nuvio.composeapp.generated.resources.settings_aiometadata_use_imdb_id_description
import nuvio.composeapp.generated.resources.settings_aiometadata_episode_dates
import nuvio.composeapp.generated.resources.settings_aiometadata_episode_dates_description
import nuvio.composeapp.generated.resources.settings_aiometadata_episode_dates_provider
import nuvio.composeapp.generated.resources.settings_aiometadata_episode_dates_earliest
import nuvio.composeapp.generated.resources.settings_aiometadata_episode_dates_dub
import nuvio.composeapp.generated.resources.settings_aiometadata_trailers
import nuvio.composeapp.generated.resources.settings_aiometadata_trailers_description
import nuvio.composeapp.generated.resources.settings_aiometadata_trailers_provider
import nuvio.composeapp.generated.resources.settings_aiometadata_trailers_addon
import nuvio.composeapp.generated.resources.settings_aiometadata_trailer_addon_url
import nuvio.composeapp.generated.resources.settings_aiometadata_trailer_addon_url_description
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_normalize_years
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_normalize_years_description
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_per_show
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_per_show_description
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_show_id
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_lookup
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_not_found
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_episode_order
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_season_numbering
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_default
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_numbering_sequential
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_numbering_years
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_remove_show
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_export
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_exported
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_import
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_import_hint
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_import_result
import nuvio.composeapp.generated.resources.settings_aiometadata_tvdb_import_failed
import nuvio.composeapp.generated.resources.settings_aiometadata_tmdb_scrape_imdb
import nuvio.composeapp.generated.resources.settings_aiometadata_tmdb_scrape_imdb_description
import nuvio.composeapp.generated.resources.settings_aiometadata_tmdb_latin_cast
import nuvio.composeapp.generated.resources.settings_aiometadata_tmdb_latin_cast_description
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private fun aioUpdate(transform: (AioMetadataSettings) -> AioMetadataSettings) = AioMetadataRepository.update(transform)

internal fun LazyListScope.aioMetadataSettingsContent(
    isTablet: Boolean,
) {
    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_section_title), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_aiometadata_enable),
                    description = stringResource(Res.string.settings_aiometadata_enable_description),
                    checked = settings.enabled,
                    isTablet = isTablet,
                    onCheckedChange = AioMetadataRepository::setEnabled,
                )
                AioSwitch(
                    isTablet = isTablet,
                    title = Res.string.settings_aiometadata_everywhere,
                    description = Res.string.settings_aiometadata_everywhere_description,
                    checked = settings.useEverywhere,
                    onChange = { value -> aioUpdate { it.copy(useEverywhere = value) } },
                )
                if (!settings.useEverywhere) {
                    SettingsGroupDivider(isTablet = isTablet)
                    AioChoiceRow(
                        isTablet = isTablet,
                        title = stringResource(Res.string.settings_aiometadata_placement),
                        description = stringResource(Res.string.settings_aiometadata_placement_description),
                        options = AioPlacement.entries,
                        selected = settings.placement,
                        label = {
                            when (it) {
                                AioPlacement.PRIMARY -> stringResource(Res.string.settings_aiometadata_placement_primary)
                                AioPlacement.FALLBACK -> stringResource(Res.string.settings_aiometadata_placement_fallback)
                            }
                        },
                        onSelect = { value -> aioUpdate { it.copy(placement = value) } },
                    )
                }
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_section_metadata), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                AioTextSettingRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_language),
                    description = stringResource(Res.string.settings_aiometadata_language_description),
                    value = settings.language,
                    secret = false,
                    onCommit = { value -> aioUpdate { it.copy(language = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_movie_provider),
                    description = stringResource(Res.string.settings_aiometadata_movie_provider_description),
                    options = AioMovieProvider.entries,
                    selected = settings.movieProvider,
                    label = { providerLabel(it.name) },
                    onSelect = { value -> aioUpdate { it.copy(movieProvider = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_series_provider),
                    description = stringResource(Res.string.settings_aiometadata_series_provider_description),
                    options = AioSeriesProvider.entries,
                    selected = settings.seriesProvider,
                    label = { providerLabel(it.name) },
                    onSelect = { value -> aioUpdate { it.copy(seriesProvider = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_tvdb_season_type),
                    description = stringResource(Res.string.settings_aiometadata_tvdb_season_type_description),
                    options = AioTvdbSeasonType.entries,
                    selected = settings.tvdbSeasonType,
                    label = { tvdbOrderLabel(it) },
                    onSelect = { value -> aioUpdate { it.copy(tvdbSeasonType = value) } },
                )
                AioSwitch(isTablet, Res.string.settings_aiometadata_tvdb_normalize_years, Res.string.settings_aiometadata_tvdb_normalize_years_description,
                    settings.tvdbNormalizeYearSeasons) { v -> aioUpdate { it.copy(tvdbNormalizeYearSeasons = v) } }
                SettingsGroupDivider(isTablet = isTablet)
                AioTvdbShowSettings(isTablet = isTablet, settings = settings)
                SettingsGroupDivider(isTablet = isTablet)
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_trailers),
                    description = stringResource(Res.string.settings_aiometadata_trailers_description),
                    options = AioTrailerProvider.entries,
                    selected = settings.trailerProvider,
                    label = {
                        when (it) {
                            AioTrailerProvider.PROVIDER -> stringResource(Res.string.settings_aiometadata_trailers_provider)
                            AioTrailerProvider.ADDON -> stringResource(Res.string.settings_aiometadata_trailers_addon)
                        }
                    },
                    onSelect = { value -> aioUpdate { it.copy(trailerProvider = value) } },
                )
                if (settings.trailerProvider == AioTrailerProvider.ADDON) {
                    SettingsGroupDivider(isTablet = isTablet)
                    AioTextSettingRow(
                        isTablet = isTablet,
                        title = stringResource(Res.string.settings_aiometadata_trailer_addon_url),
                        description = stringResource(Res.string.settings_aiometadata_trailer_addon_url_description),
                        value = settings.trailerAddonUrl,
                        secret = false,
                        onCommit = { value -> aioUpdate { it.copy(trailerAddonUrl = value) } },
                    )
                }
                AioSwitch(isTablet, Res.string.settings_aiometadata_tmdb_scrape_imdb, Res.string.settings_aiometadata_tmdb_scrape_imdb_description,
                    settings.tmdbScrapeImdb) { v -> aioUpdate { it.copy(tmdbScrapeImdb = v) } }
                AioSwitch(isTablet, Res.string.settings_aiometadata_tmdb_latin_cast, Res.string.settings_aiometadata_tmdb_latin_cast_description,
                    settings.tmdbForceLatinCastNames) { v -> aioUpdate { it.copy(tmdbForceLatinCastNames = v) } }
                SettingsGroupDivider(isTablet = isTablet)
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_anime_provider),
                    description = stringResource(Res.string.settings_aiometadata_anime_provider_description),
                    options = AioAnimeProvider.entries,
                    selected = settings.animeProvider,
                    label = {
                        if (it == AioAnimeProvider.OFF) stringResource(Res.string.settings_aiometadata_off) else providerLabel(it.name)
                    },
                    onSelect = { value -> aioUpdate { it.copy(animeProvider = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_anime_id_provider),
                    description = stringResource(Res.string.settings_aiometadata_anime_id_provider_description),
                    options = AioAnimeIdProvider.entries,
                    selected = settings.animeIdProvider,
                    enabled = settings.animeMetadata,
                    label = {
                        if (it == AioAnimeIdProvider.RETAIN) "Retain requested ID" else providerLabel(it.name)
                    },
                    onSelect = { value -> aioUpdate { it.copy(animeIdProvider = value) } },
                )
                AioSwitch(isTablet, Res.string.settings_aiometadata_use_imdb_id, Res.string.settings_aiometadata_use_imdb_id_description,
                    settings.animeUseImdbIdForCatalogAndSearch, settings.animeMetadata) { v ->
                    aioUpdate {
                        it.copy(
                            animeUseImdbIdForCatalogAndSearch = v,
                            animeProvider = if (v && (it.animeProvider == AioAnimeProvider.MAL || it.animeProvider == AioAnimeProvider.KITSU)) {
                                AioAnimeProvider.IMDB
                            } else {
                                it.animeProvider
                            },
                        )
                    }
                }
                SettingsGroupDivider(isTablet = isTablet)
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_episode_dates),
                    description = stringResource(Res.string.settings_aiometadata_episode_dates_description),
                    options = AioAnimeEpisodeDates.entries,
                    selected = settings.animeEpisodeDates,
                    label = {
                        when (it) {
                            AioAnimeEpisodeDates.PROVIDER -> stringResource(Res.string.settings_aiometadata_episode_dates_provider)
                            AioAnimeEpisodeDates.EARLIEST -> stringResource(Res.string.settings_aiometadata_episode_dates_earliest)
                            AioAnimeEpisodeDates.DUB -> stringResource(Res.string.settings_aiometadata_episode_dates_dub)
                        }
                    },
                    onSelect = { value -> aioUpdate { it.copy(animeEpisodeDates = value) } },
                )
                AioSwitch(isTablet, Res.string.settings_aiometadata_force_anime, Res.string.settings_aiometadata_force_anime_description,
                    settings.forceAnimeForDetectedImdb, settings.animeMetadata) { v -> aioUpdate { it.copy(forceAnimeForDetectedImdb = v) } }
                AioSwitch(isTablet, Res.string.settings_aiometadata_skip_filler, Res.string.settings_aiometadata_skip_filler_description,
                    settings.malSkipFiller) { v -> aioUpdate { it.copy(malSkipFiller = v) } }
                AioSwitch(isTablet, Res.string.settings_aiometadata_skip_mixed, Res.string.settings_aiometadata_skip_mixed_description,
                    settings.malSkipFiller && settings.malSkipMixedFiller, settings.malSkipFiller) { v -> aioUpdate { it.copy(malSkipMixedFiller = v) } }
                AioSwitch(isTablet, Res.string.settings_aiometadata_skip_recap, Res.string.settings_aiometadata_skip_recap_description,
                    settings.malSkipRecap) { v -> aioUpdate { it.copy(malSkipRecap = v) } }
                AioSwitch(isTablet, Res.string.settings_aiometadata_mark_episodes, Res.string.settings_aiometadata_mark_episodes_description,
                    settings.malMarkEpisodes) { v -> aioUpdate { it.copy(malMarkEpisodes = v) } }
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_section_display), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_cast_count),
                    description = stringResource(Res.string.settings_aiometadata_cast_count_description),
                    options = listOf(0, 5, 10, 15, 20, 30, 50),
                    selected = settings.castCount,
                    label = { it.toString() },
                    onSelect = { value -> aioUpdate { it.copy(castCount = value) } },
                )
                AioSwitch(isTablet, Res.string.settings_aiometadata_show_prefix, Res.string.settings_aiometadata_show_prefix_description,
                    settings.showPrefix) { v -> aioUpdate { it.copy(showPrefix = v) } }
                AioSwitch(isTablet, Res.string.settings_aiometadata_attribution, Res.string.settings_aiometadata_attribution_description,
                    settings.showMetaProviderAttribution) { v -> aioUpdate { it.copy(showMetaProviderAttribution = v) } }
                AioSwitch(isTablet, Res.string.settings_aiometadata_display_age_rating, Res.string.settings_aiometadata_display_age_rating_description,
                    settings.displayAgeRating) { v -> aioUpdate { it.copy(displayAgeRating = v) } }
                SettingsGroupDivider(isTablet = isTablet)
                AioTextSettingRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_rating_country),
                    description = stringResource(Res.string.settings_aiometadata_rating_country_description),
                    value = settings.contentRatingCountry,
                    secret = false,
                    onCommit = { value -> aioUpdate { it.copy(contentRatingCountry = value) } },
                )
                AioSwitch(isTablet, Res.string.settings_aiometadata_blur_thumbs, Res.string.settings_aiometadata_blur_thumbs_description,
                    settings.blurThumbs) { v -> aioUpdate { it.copy(blurThumbs = v) } }
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_section_filters), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_age_rating),
                    description = stringResource(Res.string.settings_aiometadata_age_rating_description),
                    options = AioAgeRating.entries,
                    selected = settings.ageRating,
                    label = { it.label },
                    onSelect = { value -> aioUpdate { it.copy(ageRating = value) } },
                )
                AioSwitch(isTablet, Res.string.settings_aiometadata_include_adult, Res.string.settings_aiometadata_include_adult_description,
                    settings.includeAdult) { v -> aioUpdate { it.copy(includeAdult = v) } }
                AioSwitch(isTablet, Res.string.settings_aiometadata_sfw, Res.string.settings_aiometadata_sfw_description,
                    settings.sfw) { v -> aioUpdate { it.copy(sfw = v) } }
                AioSwitch(isTablet, Res.string.settings_aiometadata_hide_unreleased_digital, Res.string.settings_aiometadata_hide_unreleased_digital_description,
                    settings.hideUnreleasedDigital) { v -> aioUpdate { it.copy(hideUnreleasedDigital = v) } }
                AioSwitch(isTablet, Res.string.settings_aiometadata_hide_unreleased_shows, Res.string.settings_aiometadata_hide_unreleased_shows_description,
                    settings.hideUnreleasedShows) { v -> aioUpdate { it.copy(hideUnreleasedShows = v) } }
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_section_artwork), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                val standardSources = listOf(AioArtSource.META, AioArtSource.TMDB, AioArtSource.TVDB, AioArtSource.FANART, AioArtSource.IMDB)
                val animeSources = listOf(
                    AioArtSource.META, AioArtSource.MAL, AioArtSource.ANILIST, AioArtSource.KITSU,
                    AioArtSource.TMDB, AioArtSource.TVDB, AioArtSource.FANART, AioArtSource.IMDB,
                )
                AioContentKind.entries.forEachIndexed { index, kind ->
                    val kindName = when (kind) {
                        AioContentKind.MOVIE -> stringResource(Res.string.settings_aiometadata_kind_movies)
                        AioContentKind.SERIES -> stringResource(Res.string.settings_aiometadata_kind_series)
                        AioContentKind.ANIME -> stringResource(Res.string.settings_aiometadata_kind_anime)
                    }
                    val sources = if (kind == AioContentKind.ANIME) animeSources else standardSources
                    val choice = settings.artFor(kind)
                    val store: (AioArtChoice) -> Unit = { next ->
                        aioUpdate {
                            when (kind) {
                                AioContentKind.MOVIE -> it.copy(movieArt = next)
                                AioContentKind.SERIES -> it.copy(seriesArt = next)
                                AioContentKind.ANIME -> it.copy(animeArt = next)
                            }
                        }
                    }
                    if (index > 0) SettingsGroupDivider(isTablet = isTablet)
                    AioChoiceRow(
                        isTablet = isTablet,
                        title = "$kindName · ${stringResource(Res.string.settings_aiometadata_poster_source)}",
                        description = stringResource(Res.string.settings_aiometadata_art_source_description),
                        options = sources,
                        selected = choice.poster,
                        label = { artLabel(it) },
                        onSelect = { store(choice.copy(poster = it)) },
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                    AioChoiceRow(
                        isTablet = isTablet,
                        title = "$kindName · ${stringResource(Res.string.settings_aiometadata_background_source)}",
                        description = stringResource(Res.string.settings_aiometadata_background_source_description),
                        options = sources,
                        selected = choice.background,
                        label = { artLabel(it) },
                        onSelect = { store(choice.copy(background = it)) },
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                    AioChoiceRow(
                        isTablet = isTablet,
                        title = "$kindName · ${stringResource(Res.string.settings_aiometadata_logo_source)}",
                        description = stringResource(Res.string.settings_aiometadata_logo_source_description),
                        options = sources,
                        selected = choice.logo,
                        label = { artLabel(it) },
                        onSelect = { store(choice.copy(logo = it)) },
                    )
                }
                AioSwitch(isTablet, Res.string.settings_aiometadata_english_art, Res.string.settings_aiometadata_english_art_description,
                    settings.englishArtOnly) { v -> aioUpdate { it.copy(englishArtOnly = v) } }
                AioSwitch(isTablet, Res.string.settings_aiometadata_original_lang_art, Res.string.settings_aiometadata_original_lang_art_description,
                    settings.originalLangFallback) { v -> aioUpdate { it.copy(originalLangFallback = v) } }
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_section_rating_posters), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_rating_provider),
                    description = stringResource(Res.string.settings_aiometadata_rating_provider_description),
                    options = AioPosterRatingProvider.entries,
                    selected = settings.posterRatingProvider,
                    label = {
                        when (it) {
                            AioPosterRatingProvider.NONE -> stringResource(Res.string.settings_aiometadata_off)
                            AioPosterRatingProvider.RPDB -> "RPDB"
                            AioPosterRatingProvider.TOP -> "TOP Posters"
                            AioPosterRatingProvider.CUSTOM -> stringResource(Res.string.settings_aiometadata_custom)
                        }
                    },
                    onSelect = { value -> aioUpdate { it.copy(posterRatingProvider = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AioNote(isTablet, stringResource(Res.string.settings_aiometadata_patterns_description))
                AioPatternRow(isTablet, Res.string.settings_aiometadata_pattern_poster, settings.customPosterUrlPattern) { v -> aioUpdate { it.copy(customPosterUrlPattern = v) } }
                AioPatternRow(isTablet, Res.string.settings_aiometadata_pattern_background, settings.customBackgroundUrlPattern) { v -> aioUpdate { it.copy(customBackgroundUrlPattern = v) } }
                AioPatternRow(isTablet, Res.string.settings_aiometadata_pattern_landscape, settings.customLandscapeUrlPattern) { v -> aioUpdate { it.copy(customLandscapeUrlPattern = v) } }
                AioPatternRow(isTablet, Res.string.settings_aiometadata_pattern_logo, settings.customLogoUrlPattern) { v -> aioUpdate { it.copy(customLogoUrlPattern = v) } }
                AioPatternRow(isTablet, Res.string.settings_aiometadata_pattern_thumbnail, settings.customThumbnailUrlPattern) { v -> aioUpdate { it.copy(customThumbnailUrlPattern = v) } }
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_search), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_aiometadata_search),
                    description = stringResource(Res.string.settings_aiometadata_search_description),
                    checked = settings.searchEnabled,
                    isTablet = isTablet,
                    onCheckedChange = { value -> aioUpdate { it.copy(searchEnabled = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                // LumiereDB is offered once its address is set, as AIOMetadata hides it without one.
                val searchOptions = AioSearchProvider.entries
                    .filter { it != AioSearchProvider.LUMIERE || settings.lumiereApiBase.isNotBlank() }
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_movie_search),
                    description = stringResource(Res.string.settings_aiometadata_search_provider_description),
                    options = searchOptions.filter { it != AioSearchProvider.TVMAZE },
                    selected = settings.movieSearch.takeIf { it in searchOptions } ?: AioSearchProvider.TMDB,
                    enabled = settings.searchEnabled,
                    label = { providerLabel(it.name) },
                    onSelect = { value -> aioUpdate { it.copy(movieSearch = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_series_search),
                    description = stringResource(Res.string.settings_aiometadata_search_provider_description),
                    options = searchOptions,
                    selected = settings.seriesSearch.takeIf { it in searchOptions } ?: AioSearchProvider.TMDB,
                    enabled = settings.searchEnabled,
                    label = { providerLabel(it.name) },
                    onSelect = { value -> aioUpdate { it.copy(seriesSearch = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                // Simkl needs the client id the app is built with; without one it is not offered.
                val animeSearchOptions = AioAnimeSearchProvider.entries
                    .filter { it != AioAnimeSearchProvider.SIMKL || AioSimklSearch.available() }
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_anime_series_search),
                    description = stringResource(Res.string.settings_aiometadata_anime_search_provider_description),
                    options = animeSearchOptions,
                    selected = settings.animeSeriesSearchProvider.takeIf { it in animeSearchOptions } ?: AioAnimeSearchProvider.MAL,
                    enabled = settings.searchEnabled && settings.animeMetadata,
                    label = { providerLabel(it.name) },
                    onSelect = { value -> aioUpdate { it.copy(animeSeriesSearch = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_anime_movie_search),
                    description = stringResource(Res.string.settings_aiometadata_anime_search_provider_description),
                    options = animeSearchOptions,
                    selected = settings.animeMovieSearchProvider.takeIf { it in animeSearchOptions } ?: AioAnimeSearchProvider.MAL,
                    enabled = settings.searchEnabled && settings.animeMetadata,
                    label = { providerLabel(it.name) },
                    onSelect = { value -> aioUpdate { it.copy(animeMovieSearch = value) } },
                )
                AioSwitch(isTablet, Res.string.settings_aiometadata_people_search, Res.string.settings_aiometadata_people_search_description,
                    settings.peopleSearch, settings.searchEnabled) { v -> aioUpdate { it.copy(peopleSearch = v) } }
                if (settings.lumiereApiBase.isNotBlank()) {
                    SettingsGroupDivider(isTablet = isTablet)
                    AioChoiceRow(
                        isTablet = isTablet,
                        title = stringResource(Res.string.settings_aiometadata_people_search_provider),
                        description = stringResource(Res.string.settings_aiometadata_people_search_provider_description),
                        options = AioPeopleSearchProvider.entries,
                        selected = settings.peopleSearchProvider,
                        enabled = settings.searchEnabled && settings.peopleSearch,
                        label = { providerLabel(it.name) },
                        onSelect = { value -> aioUpdate { it.copy(peopleSearchProvider = value) } },
                    )
                }
                AioSwitch(isTablet, Res.string.settings_aiometadata_ai_search, Res.string.settings_aiometadata_ai_search_description,
                    settings.aiSearch, settings.searchEnabled) { v -> aioUpdate { it.copy(aiSearch = v) } }
                SettingsGroupDivider(isTablet = isTablet)
                AioTextSettingRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_ai_model),
                    description = stringResource(Res.string.settings_aiometadata_ai_model_description),
                    value = settings.aiModel,
                    secret = false,
                    onCommit = { value -> aioUpdate { it.copy(aiModel = value) } },
                )
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_section_api_keys), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                AioKeyRow(isTablet, Res.string.settings_aiometadata_tmdb_key, Res.string.settings_aiometadata_tmdb_key_description, settings.tmdbApiKey, first = true) { v -> aioUpdate { it.copy(tmdbApiKey = v) } }
                AioKeyRow(isTablet, Res.string.settings_aiometadata_tvdb_key, Res.string.settings_aiometadata_tvdb_key_description, settings.tvdbApiKey) { v -> aioUpdate { it.copy(tvdbApiKey = v) } }
                AioKeyRow(isTablet, Res.string.settings_aiometadata_fanart_key, Res.string.settings_aiometadata_fanart_key_description, settings.fanartApiKey) { v -> aioUpdate { it.copy(fanartApiKey = v) } }
                AioKeyRow(isTablet, Res.string.settings_aiometadata_rpdb_key, Res.string.settings_aiometadata_rpdb_key_description, settings.rpdbApiKey) { v -> aioUpdate { it.copy(rpdbApiKey = v) } }
                AioKeyRow(isTablet, Res.string.settings_aiometadata_top_key, Res.string.settings_aiometadata_top_key_description, settings.topPosterApiKey) { v -> aioUpdate { it.copy(topPosterApiKey = v) } }
                AioKeyRow(isTablet, Res.string.settings_aiometadata_mdblist_key, Res.string.settings_aiometadata_mdblist_key_description, settings.mdblistApiKey) { v -> aioUpdate { it.copy(mdblistApiKey = v) } }
                AioKeyRow(isTablet, Res.string.settings_aiometadata_gemini_key, Res.string.settings_aiometadata_gemini_key_description, settings.geminiApiKey) { v -> aioUpdate { it.copy(geminiApiKey = v) } }
                SettingsGroupDivider(isTablet = isTablet)
                AioTextSettingRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_lumiere_url),
                    description = stringResource(Res.string.settings_aiometadata_lumiere_url_description),
                    value = settings.lumiereApiBase,
                    secret = false,
                    onCommit = { v -> aioUpdate { it.copy(lumiereApiBase = v) } },
                )
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_section_catalogs), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                AioNote(isTablet, stringResource(Res.string.settings_aiometadata_section_catalogs_description))
                AioCatalogs.all.forEach { catalog ->
                    val missingKey = !settings.hasKeyFor(catalog.needsKey)
                    val unavailable = (catalog.type == "anime" && !settings.animeMetadata) || missingKey
                    val kindLabel = when (catalog.type) {
                        "movie" -> stringResource(Res.string.settings_aiometadata_kind_movies)
                        "series" -> stringResource(Res.string.settings_aiometadata_kind_series)
                        else -> stringResource(Res.string.settings_aiometadata_kind_anime)
                    }
                    SettingsGroupDivider(isTablet = isTablet)
                    AioChoiceRow(
                        isTablet = isTablet,
                        title = settings.catalogNames[catalog.key] ?: catalog.name,
                        description = if (missingKey) {
                            "$kindLabel · " + when (catalog.needsKey) {
                                AioKeyKind.LUMIERE -> stringResource(Res.string.settings_aiometadata_needs_lumiere)
                                else -> stringResource(Res.string.settings_aiometadata_needs_tvdb)
                            }
                        } else {
                            kindLabel
                        },
                        options = listOf(true, false),
                        selected = catalog.key in settings.enabledCatalogs,
                        enabled = settings.enabled && !unavailable,
                        label = { onHome ->
                            stringResource(
                                if (onHome) Res.string.settings_aiometadata_catalog_show_on_home
                                else Res.string.settings_aiometadata_catalog_discover_only,
                            )
                        },
                        onSelect = { onHome -> AioMetadataRepository.setCatalogOnHome(catalog.key, onHome) },
                    )
                }
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_section_catalog_refresh), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                AioNote(isTablet, stringResource(Res.string.settings_aiometadata_section_catalog_refresh_description))
                SettingsGroupDivider(isTablet = isTablet)
                AioChoiceRow(
                    isTablet = isTablet,
                    title = stringResource(Res.string.settings_aiometadata_catalog_refresh_interval),
                    description = stringResource(Res.string.settings_aiometadata_catalog_refresh_interval_description),
                    options = AioCatalogs.refreshHourOptions,
                    selected = settings.catalogRefreshHours,
                    enabled = settings.enabled,
                    label = { hours -> stringResource(Res.string.settings_aiometadata_catalog_refresh_hours, hours) },
                    onSelect = { value -> aioUpdate { it.copy(catalogRefreshHours = value) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                val refreshingKeys by HomeRepository.refreshingSectionKeys.collectAsStateWithLifecycle()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(Res.string.settings_aiometadata_catalog_refresh_all_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { HomeRepository.refreshAllBuiltInCatalogs() },
                        enabled = settings.enabled && refreshingKeys.isEmpty(),
                    ) {
                        Text(stringResource(Res.string.settings_aiometadata_catalog_refresh_all))
                    }
                }
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_section_catalog_names), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                AioNote(isTablet, stringResource(Res.string.settings_aiometadata_section_catalog_names_description))
                AioMetadataAddon.defaultCatalogs(settings)
                    .distinctBy { AioCatalogs.nameKey(it.id, it.type) }
                    .forEach { catalog ->
                        val key = AioCatalogs.nameKey(catalog.id, catalog.type)
                        SettingsGroupDivider(isTablet = isTablet)
                        AioCatalogNameRow(
                            isTablet = isTablet,
                            defaultName = catalog.name,
                            type = catalog.type,
                            customName = settings.catalogNames[key],
                            enabled = settings.enabled,
                            // Search catalogs answer a query; there is nothing to refresh.
                            onRefresh = if (catalog.extra.any { it.name == "search" && it.isRequired }) {
                                null
                            } else {
                                { HomeRepository.refreshBuiltInCatalog(catalog.type, catalog.id) }
                            },
                            refreshSectionKey = HomeRepository.builtInSectionKey(catalog.type, catalog.id),
                            onRename = { name ->
                                aioUpdate {
                                    val trimmed = name.trim()
                                    it.copy(
                                        catalogNames = if (trimmed.isEmpty() || trimmed == catalog.name) {
                                            it.catalogNames - key
                                        } else {
                                            it.catalogNames + (key to trimmed)
                                        },
                                    )
                                }
                            },
                        )
                    }
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_section_streaming), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                AioNote(isTablet, stringResource(Res.string.settings_aiometadata_section_streaming_description))
                AioStreamingServices.all.forEach { service ->
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSwitchRow(
                        title = service.name,
                        description = service.country.ifBlank { stringResource(Res.string.settings_aiometadata_any_region) },
                        checked = service.id in settings.streamingServices,
                        enabled = settings.enabled,
                        isTablet = isTablet,
                        onCheckedChange = { value ->
                            aioUpdate {
                                it.copy(
                                    streamingServices = if (value) it.streamingServices + service.id else it.streamingServices - service.id,
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    item {
        val settings = rememberAioMetadataSettings()
        SettingsSection(title = stringResource(Res.string.settings_aiometadata_section_lists), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                AioNote(isTablet, stringResource(Res.string.settings_aiometadata_section_lists_description))
                settings.customLists.forEach { list ->
                    SettingsGroupDivider(isTablet = isTablet)
                    AioCustomListRow(isTablet, list)
                }
                SettingsGroupDivider(isTablet = isTablet)
                AioAddListForm(isTablet)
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

private fun providerLabel(name: String): String = when (name) {
    "TMDB" -> "TMDB"
    "TVDB" -> "TVDB"
    "TVMAZE" -> "TVmaze"
    "IMDB" -> "IMDb"
    "MAL" -> "MyAnimeList"
    "KITSU" -> "Kitsu"
    "SIMKL" -> "Simkl"
    "LUMIERE" -> "LumiereDB"
    else -> name
}

private fun tvdbOrderLabel(order: AioTvdbSeasonType): String = when (order) {
    AioTvdbSeasonType.DEFAULT -> "Aired order (default)"
    AioTvdbSeasonType.OFFICIAL -> "Official order"
    AioTvdbSeasonType.DVD -> "DVD order"
    AioTvdbSeasonType.ABSOLUTE -> "Absolute order"
    AioTvdbSeasonType.ALTERNATE -> "Alternate order"
    AioTvdbSeasonType.REGIONAL -> "Regional order"
    AioTvdbSeasonType.ALTERNATE_TWO -> "Alternate order 2"
    AioTvdbSeasonType.ALTERNATE_DVD -> "Alternate DVD order"
}

private fun artLabel(source: AioArtSource): String = when (source) {
    AioArtSource.META -> "Meta provider"
    AioArtSource.TMDB -> "TMDB"
    AioArtSource.TVDB -> "TVDB"
    AioArtSource.FANART -> "Fanart.tv"
    AioArtSource.IMDB -> "IMDb"
    AioArtSource.MAL -> "MyAnimeList"
    AioArtSource.ANILIST -> "AniList"
    AioArtSource.KITSU -> "Kitsu"
}

@Composable
private fun <T> AioChoiceRow(
    isTablet: Boolean,
    title: String,
    description: String,
    options: List<T>,
    selected: T,
    enabled: Boolean = true,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    SettingsChipRow(title = title, description = description, isTablet = isTablet) {
        options.forEach { option ->
            Chip(
                label = label(option),
                selected = selected == option,
                onClick = { if (enabled) onSelect(option) },
            )
        }
    }
}

@Composable
private fun AioSwitch(
    isTablet: Boolean,
    title: StringResource,
    description: StringResource,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    SettingsGroupDivider(isTablet = isTablet)
    SettingsSwitchRow(
        title = stringResource(title),
        description = stringResource(description),
        checked = checked,
        enabled = enabled,
        isTablet = isTablet,
        onCheckedChange = onChange,
    )
}

@Composable
private fun AioNote(isTablet: Boolean, text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(
            horizontal = if (isTablet) 20.dp else 16.dp,
            vertical = if (isTablet) 16.dp else 14.dp,
        ),
    )
}

@Composable
private fun AioKeyRow(
    isTablet: Boolean,
    title: StringResource,
    description: StringResource,
    value: String,
    first: Boolean = false,
    onCommit: (String) -> Unit,
) {
    if (!first) SettingsGroupDivider(isTablet = isTablet)
    AioTextSettingRow(
        isTablet = isTablet,
        title = stringResource(title),
        description = stringResource(description),
        value = value,
        secret = true,
        onCommit = onCommit,
    )
}

@Composable
private fun AioPatternRow(
    isTablet: Boolean,
    title: StringResource,
    value: String,
    onCommit: (String) -> Unit,
) {
    SettingsGroupDivider(isTablet = isTablet)
    AioTextSettingRow(
        isTablet = isTablet,
        title = stringResource(title),
        description = stringResource(Res.string.settings_aiometadata_pattern_description),
        value = value,
        secret = false,
        onCommit = onCommit,
    )
}

/** One catalog's name: shown as it appears, with a field to rename it or go back to the default. */
@Composable
private fun AioCatalogNameRow(
    isTablet: Boolean,
    defaultName: String,
    type: String,
    customName: String?,
    enabled: Boolean,
    onRefresh: (() -> Unit)? = null,
    refreshSectionKey: String? = null,
    onRename: (String) -> Unit,
) {
    val refreshingKeys by HomeRepository.refreshingSectionKeys.collectAsStateWithLifecycle()
    val isRefreshing = refreshSectionKey != null && refreshSectionKey in refreshingKeys
    var editing by rememberSaveable(defaultName, type) { mutableStateOf(false) }
    var draft by rememberSaveable(defaultName, type, customName) { mutableStateOf(customName ?: defaultName) }
    val typeLabel = when (type) {
        "movie" -> stringResource(Res.string.settings_aiometadata_kind_movies)
        "series" -> stringResource(Res.string.settings_aiometadata_kind_series)
        else -> stringResource(Res.string.settings_aiometadata_kind_anime)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    customName ?: defaultName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    if (customName != null) {
                        "$typeLabel · ${stringResource(Res.string.settings_aiometadata_catalog_default_name, defaultName)}"
                    } else {
                        typeLabel
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (onRefresh != null) {
                if (isRefreshing) {
                    CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = onRefresh, enabled = enabled) {
                        Icon(Icons.Rounded.Refresh, contentDescription = stringResource(Res.string.catalog_refresh))
                    }
                }
            }
            if (!editing) {
                TextButton(onClick = { draft = customName ?: defaultName; editing = true }, enabled = enabled) {
                    Text(stringResource(Res.string.settings_aiometadata_catalog_rename))
                }
            }
        }
        if (editing) {
            AioPlainField(draft, { draft = it.take(AioCatalogs.MAX_NAME_LENGTH) }, stringResource(Res.string.settings_aiometadata_catalog_name))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { onRename(draft); editing = false },
                    enabled = draft.isNotBlank() && draft.trim() != (customName ?: defaultName),
                ) {
                    Text(stringResource(Res.string.action_save))
                }
                if (customName != null) {
                    TextButton(onClick = { onRename(""); editing = false }) {
                        Text(stringResource(Res.string.action_reset))
                    }
                }
                TextButton(onClick = { editing = false }) {
                    Text(stringResource(Res.string.action_cancel))
                }
            }
        }
    }
}

@Composable
private fun AioCustomListRow(isTablet: Boolean, list: AioCustomList) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(list.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "${listSourceLabel(list.source)} · ${list.reference}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = {
            aioUpdate { settings ->
                settings.copy(customLists = settings.customLists.map { if (it.id == list.id) it.copy(enabled = !it.enabled) else it })
            }
        }) {
            Text(
                if (list.enabled) {
                    stringResource(Res.string.settings_aiometadata_list_disable)
                } else {
                    stringResource(Res.string.settings_aiometadata_list_enable)
                },
            )
        }
        TextButton(onClick = {
            aioUpdate { settings -> settings.copy(customLists = settings.customLists.filterNot { it.id == list.id }) }
        }) {
            Text(stringResource(Res.string.settings_aiometadata_list_remove))
        }
    }
}

private fun listSourceLabel(source: AioListSource): String = when (source) {
    AioListSource.MDBLIST -> "MDBList"
    AioListSource.TMDB -> "TMDB"
    AioListSource.TRAKT -> "Trakt"
    AioListSource.LETTERBOXD -> "Letterboxd"
}

@Composable
private fun AioAddListForm(isTablet: Boolean) {
    var source by rememberSaveable { mutableStateOf(AioListSource.MDBLIST) }
    var reference by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("all") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(Res.string.settings_aiometadata_list_add),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        AioChoiceRow(
            isTablet = isTablet,
            title = stringResource(Res.string.settings_aiometadata_list_source),
            description = stringResource(Res.string.settings_aiometadata_list_source_description),
            options = AioListSource.entries,
            selected = source,
            label = { listSourceLabel(it) },
            onSelect = { source = it },
        )
        AioChoiceRow(
            isTablet = isTablet,
            title = stringResource(Res.string.settings_aiometadata_list_type),
            description = stringResource(Res.string.settings_aiometadata_list_type_description),
            options = listOf("all", "movie", "series"),
            selected = type,
            label = {
                when (it) {
                    "movie" -> stringResource(Res.string.settings_aiometadata_kind_movies)
                    "series" -> stringResource(Res.string.settings_aiometadata_kind_series)
                    else -> stringResource(Res.string.settings_aiometadata_list_type_all)
                }
            },
            onSelect = { type = it },
        )
        AioPlainField(reference, { reference = it }, stringResource(Res.string.settings_aiometadata_list_reference))
        AioPlainField(name, { name = it }, stringResource(Res.string.settings_aiometadata_list_name))
        Button(
            enabled = reference.isNotBlank() && name.isNotBlank(),
            onClick = {
                val entry = AioCustomList(
                    id = (source.name + reference.trim()).hashCode().toUInt().toString(16),
                    source = source,
                    reference = reference.trim(),
                    name = name.trim(),
                    type = type,
                )
                aioUpdate { settings ->
                    settings.copy(customLists = settings.customLists.filterNot { it.id == entry.id } + entry)
                }
                reference = ""
                name = ""
            },
        ) {
            Text(stringResource(Res.string.settings_aiometadata_list_add_button))
        }
    }
}

@Composable
private fun AioPlainField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(label) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            disabledContainerColor = MaterialTheme.colorScheme.surface,
        ),
    )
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
            AioPlainField(draft, { draft = it }, title)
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

/** AIOMetadata's per-show TVDB settings: a show's own episode order or season numbering. */
@Composable
private fun AioTvdbShowSettings(isTablet: Boolean, settings: AioMetadataSettings) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var showId by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<AioTvdbShowInfo?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var importText by rememberSaveable { mutableStateOf("") }
    var importOpen by rememberSaveable { mutableStateOf(false) }
    val known = remember { mutableStateMapOf<String, AioTvdbShowInfo>() }
    val notFound = stringResource(Res.string.settings_aiometadata_tvdb_not_found)
    val exported = stringResource(Res.string.settings_aiometadata_tvdb_exported)
    val importResult = stringResource(Res.string.settings_aiometadata_tvdb_import_result)
    val importFailed = stringResource(Res.string.settings_aiometadata_tvdb_import_failed)
    val hasKey = settings.tvdbApiKey.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(Res.string.settings_aiometadata_tvdb_per_show),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            stringResource(Res.string.settings_aiometadata_tvdb_per_show_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        AioTvdbShows.shows(settings).forEach { id ->
            val info = known[id]
            LaunchedEffect(id, hasKey) {
                if (hasKey && known[id] == null) AioTvdbShows.lookup(id)?.let { known[id] = it }
            }
            AioTvdbShowRow(
                isTablet = isTablet,
                title = info?.displayName ?: settings.tvdbShowNames[id] ?: "TVDB $id",
                orders = info?.orders ?: AioTvdbSeasonType.entries,
                yearSeasons = info?.yearSeasons ?: (id in settings.tvdbShowSeasonNumbering),
                order = settings.tvdbEpisodeOrders[id],
                numbering = settings.tvdbShowSeasonNumbering[id],
                onOrder = { AioTvdbShows.setOrder(id, it) },
                onNumbering = { AioTvdbShows.setNumbering(id, it) },
                onRemove = { AioTvdbShows.remove(id) },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                AioPlainField(
                    value = showId,
                    onChange = { showId = it.filter(Char::isDigit) },
                    label = stringResource(Res.string.settings_aiometadata_tvdb_show_id),
                )
            }
            TextButton(
                enabled = hasKey && showId.isNotBlank(),
                onClick = {
                    message = null
                    scope.launch {
                        val info = AioTvdbShows.lookup(showId)
                        found = info
                        if (info == null) message = notFound else known[info.tvdbId] = info
                    }
                },
            ) { Text(stringResource(Res.string.settings_aiometadata_tvdb_lookup)) }
        }

        found?.let { info ->
            AioTvdbShowRow(
                isTablet = isTablet,
                title = info.displayName,
                orders = info.orders,
                yearSeasons = info.yearSeasons,
                order = settings.tvdbEpisodeOrders[info.tvdbId],
                numbering = settings.tvdbShowSeasonNumbering[info.tvdbId],
                onOrder = { order ->
                    AioTvdbShows.setOrder(info.tvdbId, order, info.displayName)
                    if (order != null) {
                        found = null
                        showId = ""
                    }
                },
                onNumbering = { numbering ->
                    AioTvdbShows.setNumbering(info.tvdbId, numbering, info.displayName)
                    if (numbering != null) {
                        found = null
                        showId = ""
                    }
                },
                onRemove = { found = null },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                enabled = AioTvdbShows.shows(settings).isNotEmpty(),
                onClick = {
                    clipboard.setText(AnnotatedString(AioTvdbShows.exportJson(settings)))
                    message = exported
                },
            ) { Text(stringResource(Res.string.settings_aiometadata_tvdb_export)) }
            TextButton(enabled = hasKey, onClick = { importOpen = !importOpen }) {
                Text(stringResource(Res.string.settings_aiometadata_tvdb_import))
            }
        }
        if (importOpen) {
            OutlinedTextField(
                value = importText,
                onValueChange = { importText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(Res.string.settings_aiometadata_tvdb_import_hint)) },
                minLines = 3,
            )
            Button(
                enabled = importText.isNotBlank(),
                onClick = {
                    scope.launch {
                        message = try {
                            val result = AioTvdbShows.importJson(importText)
                            importOpen = false
                            importText = ""
                            val skipped = result.skipped.take(5).joinToString(", ")
                            importResult.replace("%1\$d", result.applied.toString()).replace("%2\$d", result.skipped.size.toString()) +
                                if (skipped.isNotEmpty()) " $skipped" else ""
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Throwable) {
                            importFailed.replace("%1\$s", error.message ?: "unreadable JSON")
                        }
                    }
                },
            ) { Text(stringResource(Res.string.settings_aiometadata_tvdb_import)) }
        }
        message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AioTvdbShowRow(
    isTablet: Boolean,
    title: String,
    orders: List<AioTvdbSeasonType>,
    yearSeasons: Boolean,
    order: AioTvdbSeasonType?,
    numbering: AioSeasonNumbering?,
    onOrder: (AioTvdbSeasonType?) -> Unit,
    onNumbering: (AioSeasonNumbering?) -> Unit,
    onRemove: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            TextButton(onClick = onRemove) { Text(stringResource(Res.string.settings_aiometadata_tvdb_remove_show)) }
        }
        val defaultLabel = stringResource(Res.string.settings_aiometadata_tvdb_default)
        AioChoiceRow(
            isTablet = isTablet,
            title = stringResource(Res.string.settings_aiometadata_tvdb_episode_order),
            description = "",
            options = listOf<AioTvdbSeasonType?>(null) + orders,
            selected = order,
            label = { it?.let(::tvdbOrderLabel) ?: defaultLabel },
            onSelect = onOrder,
        )
        if (yearSeasons) {
            AioChoiceRow(
                isTablet = isTablet,
                title = stringResource(Res.string.settings_aiometadata_tvdb_season_numbering),
                description = "",
                options = listOf<AioSeasonNumbering?>(null) + AioSeasonNumbering.entries,
                selected = numbering,
                label = {
                    when (it) {
                        null -> defaultLabel
                        AioSeasonNumbering.SEQUENTIAL -> stringResource(Res.string.settings_aiometadata_tvdb_numbering_sequential)
                        AioSeasonNumbering.YEARS -> stringResource(Res.string.settings_aiometadata_tvdb_numbering_years)
                    }
                },
                onSelect = onNumbering,
            )
        }
    }
}
