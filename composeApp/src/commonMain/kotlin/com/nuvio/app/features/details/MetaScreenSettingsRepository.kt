package com.nuvio.app.features.details

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

enum class MetaScreenSectionKey {
    ACTIONS,
    OVERVIEW,
    PRODUCTION,
    CAST,
    COMMENTS,
    TRAILERS,
    EPISODES,
    /** On the glass page only; the classic one has it below everything else. */
    RATING_MAP,
    DETAILS,
    COLLECTION,
    MORE_LIKE_THIS,
    ;

    
    val canBeTabbed: Boolean
        get() = this != ACTIONS && this != OVERVIEW
}

data class MetaScreenSectionItem(
    val key: MetaScreenSectionKey,
    val title: String,
    val description: String,
    val enabled: Boolean,
    val order: Int,
    val tabGroup: Int? = null,
)

data class MetaScreenSettingsUiState(
    /** The glass page, or else the classic one. Sections, background, actions and episode cards are set for each. */
    val glassDesign: Boolean = true,
    val items: List<MetaScreenSectionItem> = emptyList(),
    val backgroundMode: MetaScreenBackgroundMode = MetaScreenBackgroundMode.Cinematic,
    val cinematicBackground: Boolean = true,
    val heroTrailerPlayback: Boolean = false,
    val heroTrailerStartDelaySeconds: Int = MetaScreenSettingsRepository.DEFAULT_HERO_TRAILER_START_DELAY_SECONDS,
    val heroTrailerStartUnmuted: Boolean = false,
    /** Classic: icons instead of a menu. Glass: the dock is open instead of folded away. */
    val iconActionRow: Boolean = true,
    val tabLayout: Boolean = false,
    val episodeCardStyle: MetaEpisodeCardStyle = MetaEpisodeCardStyle.Horizontal,
    val blurUnwatchedEpisodes: Boolean = false,
    val posterTransitionEnabled: Boolean = false,
    /** Titles open as a card that grows out of their poster, with the titles listed beside it on either side. */
    val cinemaLayoutEnabled: Boolean = false,
    val showOverallRatings: Boolean = true,
    val episodeRatingsVisibility: EpisodeRatingsVisibility = EpisodeRatingsVisibility.SHOW_ALL,
    val showRatingMap: Boolean = true,
    val themeMusic: Boolean = true,
)

enum class MetaScreenBackgroundMode {
    Normal,
    Cinematic,
    DominantColor,
    ;

    val usesBackdropBackground: Boolean
        get() = this != Normal

    companion object {
        fun parse(raw: String?): MetaScreenBackgroundMode? = when (raw?.lowercase()) {
            "normal" -> Normal
            "cinematic" -> Cinematic
            "dominant_color" -> DominantColor
            else -> null
        }

        fun persist(mode: MetaScreenBackgroundMode): String = when (mode) {
            Normal -> "normal"
            Cinematic -> "cinematic"
            DominantColor -> "dominant_color"
        }

        fun fromLegacyCinematic(enabled: Boolean): MetaScreenBackgroundMode =
            if (enabled) Cinematic else Normal
    }
}

enum class MetaEpisodeCardStyle {
    Horizontal,
    List,
    ;

    companion object {
        fun parse(raw: String?): MetaEpisodeCardStyle? = when (raw?.lowercase()) {
            "horizontal" -> Horizontal
            "list" -> List
            else -> null
        }

        fun persist(style: MetaEpisodeCardStyle): String = when (style) {
            Horizontal -> "horizontal"
            List -> "list"
        }
    }
}

internal fun MetaScreenSectionItem.tabGroupForRendering(
    episodeCardStyle: MetaEpisodeCardStyle,
): Int? = if (
    key == MetaScreenSectionKey.EPISODES && episodeCardStyle == MetaEpisodeCardStyle.List
) {
    null
} else {
    tabGroup
}

@Serializable
private data class StoredMetaScreenSectionPreference(
    val key: String,
    val enabled: Boolean = true,
    val order: Int = 0,
    val tabGroup: Int? = null,
)

@Serializable
private data class StoredMetaScreenSettingsPayload(
    val items: List<StoredMetaScreenSectionPreference> = emptyList(),
    @SerialName("background_mode")
    val backgroundMode: String? = null,
    val cinematicBackground: Boolean = false,
    @SerialName("hero_trailer_playback")
    val heroTrailerPlayback: Boolean = false,
    @SerialName("hero_trailer_start_delay_seconds")
    val heroTrailerStartDelaySeconds: Int = MetaScreenSettingsRepository.DEFAULT_HERO_TRAILER_START_DELAY_SECONDS,
    val heroTrailerStartUnmuted: Boolean = false,
    val iconActionRow: Boolean = true,
    @SerialName("tvStyleLayout")
    val tabLayout: Boolean = false,
    val episodeCardStyle: String = "horizontal",
    @SerialName("blur_unwatched_episodes")
    val blurUnwatchedEpisodes: Boolean = false,
    @SerialName("poster_transition_enabled")
    val posterTransitionEnabled: Boolean = false,
    @SerialName("cinema_layout_enabled")
    val cinemaLayoutEnabled: Boolean = false,
    @SerialName("show_overall_ratings")
    val showOverallRatings: Boolean = true,
    @SerialName("episode_ratings_visibility")
    val episodeRatingsVisibility: String = EpisodeRatingsVisibility.SHOW_ALL.name,
    @SerialName("show_rating_map")
    val showRatingMap: Boolean = true,
    @SerialName("theme_music")
    val themeMusic: Boolean = true,
    @SerialName("glass_design")
    val glassDesign: Boolean = true,
    /** What the glass page has of its own; the same settings of the classic page are the ones above. */
    @SerialName("glass")
    val glass: StoredGlassDesignSettings? = null,
)

@Serializable
private data class StoredGlassDesignSettings(
    val items: List<StoredMetaScreenSectionPreference> = emptyList(),
    @SerialName("background_mode")
    val backgroundMode: String? = null,
    @SerialName("actions_shown")
    val actionsShown: Boolean = true,
    @SerialName("episode_card_style")
    val episodeCardStyle: String? = null,
)

/** The order the classic page has its sections in until they are arranged. */
private val classicSectionOrder = MetaScreenSectionKey.entries - MetaScreenSectionKey.RATING_MAP

/** The order the glass page has its sections in until they are arranged. */
internal val glassSectionOrder = listOf(
    MetaScreenSectionKey.ACTIONS,
    MetaScreenSectionKey.OVERVIEW,
    MetaScreenSectionKey.EPISODES,
    MetaScreenSectionKey.RATING_MAP,
    MetaScreenSectionKey.CAST,
    MetaScreenSectionKey.COMMENTS,
    MetaScreenSectionKey.TRAILERS,
    MetaScreenSectionKey.DETAILS,
    MetaScreenSectionKey.PRODUCTION,
    MetaScreenSectionKey.COLLECTION,
    MetaScreenSectionKey.MORE_LIKE_THIS,
)

/**
 * Every section in the order the glass page is to show it, given the [stored] order, which may be the
 * classic page's. A page that was never arranged gets the default order; otherwise the ratings map
 * joins below the episodes and any other section the stored order doesn't know yet goes last.
 */
internal fun completeSectionOrder(stored: List<MetaScreenSectionKey>): List<MetaScreenSectionKey> {
    if (stored.isEmpty() || stored == classicSectionOrder) return glassSectionOrder
    val order = stored.distinct().toMutableList()
    if (MetaScreenSectionKey.RATING_MAP !in order) {
        val episodes = order.indexOf(MetaScreenSectionKey.EPISODES)
        if (episodes >= 0) order.add(episodes + 1, MetaScreenSectionKey.RATING_MAP)
    }
    return order + glassSectionOrder.filter { it !in order }
}

/**
 * [all] with the sections in [shown] rearranged to that order. The other ones, which a title has
 * nothing for or which are turned off, keep the places they hold between them.
 */
internal fun rearrangedSectionOrder(
    all: List<MetaScreenSectionKey>,
    shown: List<MetaScreenSectionKey>,
): List<MetaScreenSectionKey> {
    val moved = shown.distinct().filter { it in all }
    val next = moved.iterator()
    val movedKeys = moved.toSet()
    return all.map { key -> if (key in movedKeys) next.next() else key }
}

/** What is set separately for the classic and the glass page. */
private class DesignSettings(
    private val defaultBackgroundMode: MetaScreenBackgroundMode,
    private val defaultEpisodeCardStyle: MetaEpisodeCardStyle,
) {
    var preferences: MutableMap<MetaScreenSectionKey, StoredMetaScreenSectionPreference> = mutableMapOf()
    var backgroundMode: MetaScreenBackgroundMode = defaultBackgroundMode
    var iconActionRow: Boolean = true
    var episodeCardStyle: MetaEpisodeCardStyle = defaultEpisodeCardStyle

    fun reset() {
        preferences = mutableMapOf()
        backgroundMode = defaultBackgroundMode
        iconActionRow = true
        episodeCardStyle = defaultEpisodeCardStyle
    }
}

private fun List<StoredMetaScreenSectionPreference>.byKey(): MutableMap<MetaScreenSectionKey, StoredMetaScreenSectionPreference> =
    mapNotNull { item ->
        val key = runCatching { MetaScreenSectionKey.valueOf(item.key) }.getOrNull() ?: return@mapNotNull null
        key to item
    }.toMap().toMutableMap()

private data class MetaScreenSectionDefinition(
    val key: MetaScreenSectionKey,
    val titleRes: StringResource,
    val descriptionRes: StringResource,
)

object MetaScreenSettingsRepository {
    /** Bounds for the "start hero trailer after N seconds" preference. */
    const val MIN_HERO_TRAILER_START_DELAY_SECONDS = 0
    const val MAX_HERO_TRAILER_START_DELAY_SECONDS = 10
    const val DEFAULT_HERO_TRAILER_START_DELAY_SECONDS = 0

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val definitions = listOf(
        MetaScreenSectionDefinition(
            key = MetaScreenSectionKey.ACTIONS,
            titleRes = Res.string.meta_section_actions_title,
            descriptionRes = Res.string.meta_section_actions_description,
        ),
        MetaScreenSectionDefinition(
            key = MetaScreenSectionKey.OVERVIEW,
            titleRes = Res.string.meta_section_overview_title,
            descriptionRes = Res.string.meta_section_overview_description,
        ),
        MetaScreenSectionDefinition(
            key = MetaScreenSectionKey.PRODUCTION,
            titleRes = Res.string.meta_section_production_title,
            descriptionRes = Res.string.meta_section_production_description,
        ),
        MetaScreenSectionDefinition(
            key = MetaScreenSectionKey.CAST,
            titleRes = Res.string.settings_meta_cast,
            descriptionRes = Res.string.meta_section_cast_description,
        ),
        MetaScreenSectionDefinition(
            key = MetaScreenSectionKey.COMMENTS,
            titleRes = Res.string.settings_meta_comments,
            descriptionRes = Res.string.meta_section_comments_description,
        ),
        MetaScreenSectionDefinition(
            key = MetaScreenSectionKey.TRAILERS,
            titleRes = Res.string.settings_meta_trailers,
            descriptionRes = Res.string.meta_section_trailers_description,
        ),
        MetaScreenSectionDefinition(
            key = MetaScreenSectionKey.EPISODES,
            titleRes = Res.string.settings_meta_episodes,
            descriptionRes = Res.string.meta_section_episodes_description,
        ),
        MetaScreenSectionDefinition(
            key = MetaScreenSectionKey.RATING_MAP,
            titleRes = Res.string.details_rating_map,
            descriptionRes = Res.string.meta_section_rating_map_description,
        ),
        MetaScreenSectionDefinition(
            key = MetaScreenSectionKey.DETAILS,
            titleRes = Res.string.meta_section_details_title,
            descriptionRes = Res.string.meta_section_details_description,
        ),
        MetaScreenSectionDefinition(
            key = MetaScreenSectionKey.COLLECTION,
            titleRes = Res.string.meta_section_collection_title,
            descriptionRes = Res.string.meta_section_collection_description,
        ),
        MetaScreenSectionDefinition(
            key = MetaScreenSectionKey.MORE_LIKE_THIS,
            titleRes = Res.string.meta_section_more_like_this_title,
            descriptionRes = Res.string.meta_section_more_like_this_description,
        ),
    )

    private val _uiState = MutableStateFlow(MetaScreenSettingsUiState())
    val uiState: StateFlow<MetaScreenSettingsUiState> = _uiState.asStateFlow()

    private var hasLoaded = false
    private val classic = DesignSettings(MetaScreenBackgroundMode.Normal, MetaEpisodeCardStyle.Horizontal)
    private val glass = DesignSettings(MetaScreenBackgroundMode.Cinematic, MetaEpisodeCardStyle.Horizontal)
    private var glassDesign: Boolean = true
    private val design: DesignSettings get() = if (glassDesign) glass else classic
    private var heroTrailerPlayback: Boolean = false
    private var heroTrailerStartDelaySeconds: Int = DEFAULT_HERO_TRAILER_START_DELAY_SECONDS
    private var heroTrailerStartUnmuted: Boolean = false
    private var tabLayout: Boolean = false
    private var blurUnwatchedEpisodes: Boolean = false
    private var showOverallRatings: Boolean = true
    private var episodeRatingsVisibility: EpisodeRatingsVisibility = EpisodeRatingsVisibility.SHOW_ALL
    private var showRatingMap: Boolean = true
    private var themeMusic: Boolean = true
    private var posterTransitionEnabled: Boolean = false
    private var cinemaLayoutEnabled: Boolean = false
    private fun localizedString(resource: StringResource): String = runBlocking { getString(resource) }

    fun ensureLoaded() {
        if (hasLoaded) return
        hasLoaded = true

        val payload = MetaScreenSettingsStorage.loadPayload().orEmpty().trim()
        if (payload.isNotEmpty()) {
            val parsed = runCatching {
                json.decodeFromString<StoredMetaScreenSettingsPayload>(payload)
            }.getOrNull()
            if (parsed != null) {
                glassDesign = parsed.glassDesign
                classic.backgroundMode = MetaScreenBackgroundMode.parse(parsed.backgroundMode)
                    ?: MetaScreenBackgroundMode.fromLegacyCinematic(parsed.cinematicBackground)
                heroTrailerPlayback = parsed.heroTrailerPlayback
                heroTrailerStartDelaySeconds = parsed.heroTrailerStartDelaySeconds.coerceIn(
                    MIN_HERO_TRAILER_START_DELAY_SECONDS,
                    MAX_HERO_TRAILER_START_DELAY_SECONDS,
                )
                heroTrailerStartUnmuted = parsed.heroTrailerStartUnmuted
                classic.iconActionRow = parsed.iconActionRow
                tabLayout = parsed.tabLayout
                classic.episodeCardStyle = MetaEpisodeCardStyle.parse(parsed.episodeCardStyle)
                    ?: MetaEpisodeCardStyle.Horizontal
                blurUnwatchedEpisodes = parsed.blurUnwatchedEpisodes
                posterTransitionEnabled = parsed.posterTransitionEnabled
                cinemaLayoutEnabled = parsed.cinemaLayoutEnabled
                showOverallRatings = parsed.showOverallRatings
                episodeRatingsVisibility = EpisodeRatingsVisibility.parse(parsed.episodeRatingsVisibility)
                showRatingMap = parsed.showRatingMap
                themeMusic = parsed.themeMusic
                classic.preferences = parsed.items.byKey()
                MetaScreenBackgroundMode.parse(parsed.glass?.backgroundMode)?.let { glass.backgroundMode = it }
                MetaEpisodeCardStyle.parse(parsed.glass?.episodeCardStyle)?.let { glass.episodeCardStyle = it }
                parsed.glass?.let { glass.iconActionRow = it.actionsShown }
                // Until it has sections of its own, the glass page has the ones the classic page was set up with.
                glass.preferences = (parsed.glass?.items?.takeIf { it.isNotEmpty() } ?: parsed.items).byKey()
            }
        }

        normalizePreferences()
        publish()
        persist()
    }

    fun onProfileChanged() {
        hasLoaded = false
        classic.reset()
        glass.reset()
        glassDesign = true
        heroTrailerPlayback = false
        heroTrailerStartDelaySeconds = DEFAULT_HERO_TRAILER_START_DELAY_SECONDS
        heroTrailerStartUnmuted = false
        tabLayout = false
        blurUnwatchedEpisodes = false
        posterTransitionEnabled = false
        cinemaLayoutEnabled = false
        showOverallRatings = true
        episodeRatingsVisibility = EpisodeRatingsVisibility.SHOW_ALL
        showRatingMap = true
        themeMusic = true
        // Publishes the profile's own settings; the defaults in between would flash on screen.
        ensureLoaded()
    }

    /** Whether details open as the glass page instead of the classic one. */
    fun setGlassDesign(enabled: Boolean) {
        ensureLoaded()
        if (glassDesign == enabled) return
        glassDesign = enabled
        publish()
        persist()
    }

    fun setCinematicBackground(enabled: Boolean) {
        setBackgroundMode(MetaScreenBackgroundMode.fromLegacyCinematic(enabled))
    }

    fun setBackgroundMode(mode: MetaScreenBackgroundMode) {
        ensureLoaded()
        design.backgroundMode = mode
        publish()
        persist()
    }

    fun setHeroTrailerPlayback(enabled: Boolean) {
        ensureLoaded()
        heroTrailerPlayback = enabled
        publish()
        persist()
    }

    /**
     * Whether the classic page's actions row shows icon buttons instead of the overflow menu, or the
     * glass page's dock is open.
     */
    fun setIconActionRow(enabled: Boolean) {
        ensureLoaded()
        if (design.iconActionRow == enabled) return
        design.iconActionRow = enabled
        // Changed from the page itself, so without publish() loading every section's name again.
        _uiState.value = _uiState.value.copy(iconActionRow = enabled)
        persist()
    }

    fun setHeroTrailerStartUnmuted(enabled: Boolean) {
        ensureLoaded()
        if (heroTrailerStartUnmuted == enabled) return
        heroTrailerStartUnmuted = enabled
        publish()
        persist()
    }

    /**
     * How long the detail hero waits, once the trailer candidate is known, before playback starts.
     * Clamped to [MIN_HERO_TRAILER_START_DELAY_SECONDS]..[MAX_HERO_TRAILER_START_DELAY_SECONDS].
     */
    fun setHeroTrailerStartDelaySeconds(seconds: Int) {
        ensureLoaded()
        val clamped = seconds.coerceIn(
            MIN_HERO_TRAILER_START_DELAY_SECONDS,
            MAX_HERO_TRAILER_START_DELAY_SECONDS,
        )
        if (heroTrailerStartDelaySeconds == clamped) return
        heroTrailerStartDelaySeconds = clamped
        publish()
        persist()
    }

    fun setTabLayout(enabled: Boolean) {
        ensureLoaded()
        tabLayout = enabled
        publish()
        persist()
    }

    fun setEpisodeCardStyle(style: MetaEpisodeCardStyle) {
        ensureLoaded()
        design.episodeCardStyle = style
        publish()
        persist()
    }

    fun setBlurUnwatchedEpisodes(enabled: Boolean) {
        ensureLoaded()
        blurUnwatchedEpisodes = enabled
        publish()
        persist()
    }

    fun setShowOverallRatings(enabled: Boolean) {
        ensureLoaded()
        showOverallRatings = enabled
        publish()
        persist()
    }

    fun setEpisodeRatingsVisibility(visibility: EpisodeRatingsVisibility) {
        ensureLoaded()
        episodeRatingsVisibility = visibility
        publish()
        persist()
    }

    fun setShowRatingMap(enabled: Boolean) {
        ensureLoaded()
        if (showRatingMap == enabled) return
        showRatingMap = enabled
        glass.preferences[MetaScreenSectionKey.RATING_MAP]?.let { preference ->
            glass.preferences[MetaScreenSectionKey.RATING_MAP] = preference.copy(enabled = enabled)
        }
        publish()
        persist()
    }

    /** Whether a title's theme or soundtrack plays when its details open. */
    fun setThemeMusic(enabled: Boolean) {
        ensureLoaded()
        if (themeMusic == enabled) return
        themeMusic = enabled
        publish()
        persist()
    }

    fun setPosterTransitionEnabled(enabled: Boolean) {
        ensureLoaded()
        posterTransitionEnabled = enabled
        publish()
        persist()
    }

    /** Set on the Layout page, so [resetToDefaults] (the details page's own reset) leaves it alone. */
    fun setCinemaLayoutEnabled(enabled: Boolean) {
        ensureLoaded()
        if (cinemaLayoutEnabled == enabled) return
        cinemaLayoutEnabled = enabled
        publish()
        persist()
    }

    fun setTabGroup(key: MetaScreenSectionKey, groupId: Int?) {
        ensureLoaded()
        if (!key.canBeTabbed) return
        if (groupId != null) {
            // Enforce max 3 sections per group
            val currentGroupCount = design.preferences.count { it.value.tabGroup == groupId && it.key != key }
            if (currentGroupCount >= 3) return
        }
        updatePreference(key) { preference ->
            preference.copy(tabGroup = groupId)
        }
    }

    fun clearLocalState() {
        hasLoaded = false
        classic.reset()
        glass.reset()
        glassDesign = true
        heroTrailerPlayback = false
        heroTrailerStartDelaySeconds = DEFAULT_HERO_TRAILER_START_DELAY_SECONDS
        heroTrailerStartUnmuted = false
        tabLayout = false
        blurUnwatchedEpisodes = false
        posterTransitionEnabled = false
        cinemaLayoutEnabled = false
        showOverallRatings = true
        episodeRatingsVisibility = EpisodeRatingsVisibility.SHOW_ALL
        showRatingMap = true
        themeMusic = true
        _uiState.value = MetaScreenSettingsUiState()
    }

    internal fun applyFromSync(
        items: List<MetaScreenSectionItem>,
        cinematicBackground: Boolean,
        heroTrailerPlayback: Boolean = false,
        heroTrailerStartDelaySeconds: Int = DEFAULT_HERO_TRAILER_START_DELAY_SECONDS,
        heroTrailerStartUnmuted: Boolean = false,
        iconActionRow: Boolean = true,
        tabLayout: Boolean,
        episodeCardStyle: MetaEpisodeCardStyle = MetaEpisodeCardStyle.Horizontal,
        blurUnwatchedEpisodes: Boolean = false,
        backgroundMode: MetaScreenBackgroundMode? = null,
        posterTransitionEnabled: Boolean = false,
        showOverallRatings: Boolean = true,
        episodeRatingsVisibility: EpisodeRatingsVisibility = EpisodeRatingsVisibility.SHOW_ALL,
        showRatingMap: Boolean = true,
        themeMusic: Boolean = true,
        cinemaLayoutEnabled: Boolean? = null,
    ) {
        ensureLoaded()
        design.backgroundMode = backgroundMode ?: MetaScreenBackgroundMode.fromLegacyCinematic(cinematicBackground)
        this.heroTrailerPlayback = heroTrailerPlayback
        this.heroTrailerStartDelaySeconds = heroTrailerStartDelaySeconds.coerceIn(
            MIN_HERO_TRAILER_START_DELAY_SECONDS,
            MAX_HERO_TRAILER_START_DELAY_SECONDS,
        )
        this.heroTrailerStartUnmuted = heroTrailerStartUnmuted
        design.iconActionRow = iconActionRow
        this.tabLayout = tabLayout
        design.episodeCardStyle = episodeCardStyle
        this.blurUnwatchedEpisodes = blurUnwatchedEpisodes
        this.posterTransitionEnabled = posterTransitionEnabled
        cinemaLayoutEnabled?.let { this.cinemaLayoutEnabled = it }
        this.showOverallRatings = showOverallRatings
        this.episodeRatingsVisibility = episodeRatingsVisibility
        this.showRatingMap = showRatingMap
        this.themeMusic = themeMusic
        design.preferences = items.associate { item ->
            item.key to StoredMetaScreenSectionPreference(
                key = item.key.name,
                enabled = item.enabled,
                order = item.order,
                tabGroup = item.tabGroup,
            )
        }.toMutableMap()
        normalizePreferences()
        publish()
        persist()
    }

    fun setEnabled(key: MetaScreenSectionKey, enabled: Boolean) {
        if (key == MetaScreenSectionKey.RATING_MAP) {
            // The ratings settings have a switch for it as well; the two are one setting.
            setShowRatingMap(enabled)
            return
        }
        updatePreference(key) { preference ->
            preference.copy(enabled = enabled)
        }
    }

    /** Resets the page as it looks now; the other design keeps what is set for it alone. */
    fun resetToDefaults() {
        ensureLoaded()
        design.reset()
        heroTrailerPlayback = false
        heroTrailerStartDelaySeconds = DEFAULT_HERO_TRAILER_START_DELAY_SECONDS
        heroTrailerStartUnmuted = false
        tabLayout = false
        blurUnwatchedEpisodes = false
        posterTransitionEnabled = false
        showOverallRatings = true
        episodeRatingsVisibility = EpisodeRatingsVisibility.SHOW_ALL
        showRatingMap = true
        themeMusic = true
        normalizePreferences()
        publish()
        persist()
    }

    fun moveByIndex(fromIndex: Int, toIndex: Int) {
        ensureLoaded()
        val orderedKeys = orderedKeys().toMutableList()
        if (fromIndex !in orderedKeys.indices || toIndex !in orderedKeys.indices) return
        if (fromIndex == toIndex) return
        orderedKeys.add(toIndex, orderedKeys.removeAt(fromIndex))
        applyOrder(orderedKeys)
    }

    /** Rearranges the sections a title's page shows, leaving the ones it doesn't where they are. */
    fun setShownOrder(shown: List<MetaScreenSectionKey>) {
        ensureLoaded()
        val current = orderedKeys()
        val rearranged = rearrangedSectionOrder(all = current, shown = shown)
        if (rearranged != current) applyOrder(rearranged)
    }

    private fun orderedKeys(): List<MetaScreenSectionKey> =
        design.preferences.entries.sortedBy { it.value.order }.map { it.key }

    private fun applyOrder(keys: List<MetaScreenSectionKey>) {
        keys.forEachIndexed { newIndex, sectionKey ->
            val current = design.preferences[sectionKey] ?: return@forEachIndexed
            design.preferences[sectionKey] = current.copy(order = newIndex)
        }
        publish()
        persist()
    }

    private fun updatePreference(
        key: MetaScreenSectionKey,
        transform: (StoredMetaScreenSectionPreference) -> StoredMetaScreenSectionPreference,
    ) {
        ensureLoaded()
        val current = design.preferences[key] ?: return
        design.preferences[key] = transform(current)
        publish()
        persist()
    }

    private fun normalizePreferences() {
        fun DesignSettings.normalize(order: List<MetaScreenSectionKey>) {
            preferences = order.withIndex().associateTo(mutableMapOf()) { (index, key) ->
                val stored = preferences[key]
                key to StoredMetaScreenSectionPreference(
                    key = key.name,
                    enabled = if (key == MetaScreenSectionKey.RATING_MAP) showRatingMap else stored?.enabled ?: true,
                    order = index,
                    tabGroup = stored?.tabGroup,
                )
            }
        }
        classic.normalize(classicSectionOrder.sortedBy { key -> classic.preferences[key]?.order ?: Int.MAX_VALUE })
        glass.normalize(completeSectionOrder(glass.preferences.entries.sortedBy { it.value.order }.map { it.key }))
    }

    private fun publish() {
        _uiState.value = MetaScreenSettingsUiState(
            glassDesign = glassDesign,
            items = definitions
                .filter { definition -> definition.key in design.preferences }
                .sortedBy { definition -> design.preferences[definition.key]?.order ?: Int.MAX_VALUE }
                .map { definition ->
                    val preference = design.preferences[definition.key]
                    MetaScreenSectionItem(
                        key = definition.key,
                        title = localizedString(definition.titleRes),
                        description = localizedString(definition.descriptionRes),
                        enabled = preference?.enabled ?: true,
                        order = preference?.order ?: 0,
                        tabGroup = preference?.tabGroup,
                    )
                },
            backgroundMode = design.backgroundMode,
            cinematicBackground = design.backgroundMode.usesBackdropBackground,
            heroTrailerPlayback = heroTrailerPlayback,
            heroTrailerStartDelaySeconds = heroTrailerStartDelaySeconds,
            heroTrailerStartUnmuted = heroTrailerStartUnmuted,
            iconActionRow = design.iconActionRow,
            tabLayout = tabLayout,
            episodeCardStyle = design.episodeCardStyle,
            blurUnwatchedEpisodes = blurUnwatchedEpisodes,
            posterTransitionEnabled = posterTransitionEnabled,
            cinemaLayoutEnabled = cinemaLayoutEnabled,
            showOverallRatings = showOverallRatings,
            episodeRatingsVisibility = episodeRatingsVisibility,
            showRatingMap = showRatingMap,
            themeMusic = themeMusic,
        )
    }

    private fun persist() {
        MetaScreenSettingsStorage.savePayload(
            json.encodeToString(
                StoredMetaScreenSettingsPayload(
                    items = classic.preferences.values.sortedBy { it.order },
                    backgroundMode = MetaScreenBackgroundMode.persist(classic.backgroundMode),
                    cinematicBackground = classic.backgroundMode.usesBackdropBackground,
                    heroTrailerPlayback = heroTrailerPlayback,
                    heroTrailerStartDelaySeconds = heroTrailerStartDelaySeconds,
                    heroTrailerStartUnmuted = heroTrailerStartUnmuted,
                    iconActionRow = classic.iconActionRow,
                    tabLayout = tabLayout,
                    episodeCardStyle = MetaEpisodeCardStyle.persist(classic.episodeCardStyle),
                    blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                    posterTransitionEnabled = posterTransitionEnabled,
                    cinemaLayoutEnabled = cinemaLayoutEnabled,
                    showOverallRatings = showOverallRatings,
                    episodeRatingsVisibility = episodeRatingsVisibility.name,
                    showRatingMap = showRatingMap,
                    themeMusic = themeMusic,
                    glassDesign = glassDesign,
                    glass = StoredGlassDesignSettings(
                        items = glass.preferences.values.sortedBy { it.order },
                        backgroundMode = MetaScreenBackgroundMode.persist(glass.backgroundMode),
                        actionsShown = glass.iconActionRow,
                        episodeCardStyle = MetaEpisodeCardStyle.persist(glass.episodeCardStyle),
                    ),
                ),
            ),
        )
    }
}

/** Whether a title's details are shown as the glass page instead of the classic one. */
@Composable
internal fun rememberGlassDetailsDesign(): Boolean {
    val settings by remember {
        MetaScreenSettingsRepository.ensureLoaded()
        MetaScreenSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    return settings.glassDesign
}
