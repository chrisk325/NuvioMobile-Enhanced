package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToInt

private fun formatDelay(delayMs: Int): String {
    val sign = when {
        delayMs > 0 -> "+"
        delayMs < 0 -> "-"
        else -> ""
    }
    val absoluteMs = abs(delayMs)
    return "$sign${absoluteMs / 1000}.${(absoluteMs % 1000).toString().padStart(3, '0')}s"
}

private fun formatDb(db: Int) = if (db > 0) "+$db dB" else "$db dB"

@Composable
private fun onOff(on: Boolean) =
    stringResource(if (on) Res.string.cinematic_player_on else Res.string.cinematic_player_off)

/** Everything that has no round button of its own, with playback speed on a page of its own. */
@Composable
internal fun CinematicMoreMenu(
    open: Boolean,
    anchor: CinematicMenuAnchor,
    actions: CinematicPlayerActions,
    isLive: Boolean,
    playbackSnapshot: PlayerPlaybackSnapshot,
    chapters: List<PlayerChapter>,
    resizeMode: PlayerResizeMode,
    partyActive: Boolean,
    nightModeEnabled: Boolean,
    qualityLabel: String?,
    userRating: Int?,
    onDismiss: () -> Unit,
) {
    var speeds by remember { mutableStateOf(false) }
    LaunchedEffect(open) { if (open) speeds = false }

    val rows = mutableListOf<CinematicMenuRow>()
    // The menu goes first, so that a panel opening next does not have to share the screen with it.
    fun command(key: String, label: String, detail: String? = null, action: () -> Unit) {
        rows += CinematicMenuRow.Choice(key, label, detail = detail) {
            onDismiss()
            action()
        }
    }
    if (speeds) {
        PlayerPlaybackSpeedOptions.forEach { speed ->
            rows += CinematicMenuRow.Choice(
                "speed:$speed",
                formatPlaybackSpeedLabel(speed),
                speed == playbackSnapshot.playbackSpeed,
            ) {
                actions.setSpeed?.invoke(speed)
                speeds = false
            }
        }
    } else {
        if (!isLive) {
            command("start", stringResource(Res.string.cinematic_player_from_beginning)) {
                actions.scrubChange(0L)
                actions.scrubFinished(0L)
            }
        }
        actions.nextEpisode?.let { command("next", stringResource(Res.string.player_next_episode), action = it) }
        if (chapters.isNotEmpty() && !isLive) {
            actions.chapters?.let { command("chapters", stringResource(Res.string.player_chapters), action = it) }
        }
        actions.discTitles?.let { command("disc", stringResource(Res.string.player_disc_titles), action = it) }
        if (actions.setSpeed != null) {
            rows += CinematicMenuRow.Open(
                "speed",
                stringResource(Res.string.cinematic_player_speed),
                formatPlaybackSpeedLabel(playbackSnapshot.playbackSpeed),
            ) { speeds = true }
        }
        rows += CinematicMenuRow.Choice(
            key = "aspect",
            label = stringResource(Res.string.cinematic_player_picture_size),
            detail = stringResource(resizeMode.labelRes),
            onClick = actions.resize,
        )
        actions.quality?.let {
            command("quality", stringResource(Res.string.player_toolbar_button_quality), qualityLabel, it)
        }
        actions.nightMode?.let {
            rows += CinematicMenuRow.Choice(
                key = "night",
                label = stringResource(Res.string.player_night_mode),
                detail = onOff(nightModeEnabled),
                onClick = it,
            )
        }
        command("stream", stringResource(Res.string.cinematic_player_stream_details), action = actions.streamInfo)
        actions.party?.let {
            command("party", stringResource(Res.string.party_title), if (partyActive) onOff(true) else null, it)
        }
        rows += CinematicMenuRow.Divider("line")
        actions.switchEngine?.let { command("engine", stringResource(Res.string.cd_switch_player_engine), action = it) }
        actions.external?.let { command("external", stringResource(Res.string.streams_open_external_player), action = it) }
        actions.videoSettings?.let { command("video", stringResource(Res.string.player_action_video_settings), action = it) }
        actions.submitIntro?.let { command("intro", stringResource(Res.string.submit_intro_action), action = it) }
        actions.info?.let { command("info", stringResource(Res.string.compose_player_playback_info), action = it) }
        actions.rate?.let {
            command(
                "rate",
                stringResource(Res.string.user_rating_action_rate),
                userRating?.let { rating -> stringResource(Res.string.user_rating_action_rated, rating) },
                it,
            )
        }
    }
    CinematicPlayerMenu(
        title = stringResource(if (speeds) Res.string.cinematic_player_speed else Res.string.cinematic_player_more),
        page = speeds,
        rows = rows,
        open = open,
        onDismiss = onDismiss,
        fromEnd = cinematicMenuButtonFromEnd(CinematicMenu.More, hasAudio = true),
        anchor = anchor,
        onBack = if (speeds) ({ speeds = false }) else null,
        startKey = if (speeds) null else "start",
    )
}

/** Audio tracks, with delay, boost and centre level below them. */
@Composable
internal fun CinematicAudioMenu(
    open: Boolean,
    anchor: CinematicMenuAnchor,
    tracks: List<AudioTrack>,
    selectedIndex: Int,
    onTrackSelected: (Int) -> Unit,
    showAudioDelay: Boolean,
    audioDelayMs: Int,
    onAudioDelayChanged: (Int) -> Unit,
    showAudioAmplification: Boolean,
    audioAmplificationDb: Int,
    keepAudioAmplification: Boolean,
    onAudioAmplificationChanged: (Int) -> Unit,
    onKeepAudioAmplificationChanged: (Boolean) -> Unit,
    showCenterMix: Boolean,
    centerMixLevelDb: Int,
    onCenterMixLevelChanged: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val rows = mutableListOf<CinematicMenuRow>()
    tracks.forEach { track ->
        val name = localizedTrackDisplayName(track.label, track.language, track.index)
        val language = track.language?.takeIf { it.isNotBlank() && it != "und" }?.let { languageLabelForCode(it) }
        rows += CinematicMenuRow.Choice(
            key = "track:${track.index}:${track.id}",
            label = name,
            checked = track.index == selectedIndex,
            detail = language?.takeUnless { name.contains(it, ignoreCase = true) },
            onClick = { onTrackSelected(track.index) },
        )
    }
    if (tracks.isEmpty()) rows += CinematicMenuRow.Note("none", stringResource(Res.string.compose_player_none))
    if (showAudioDelay || showAudioAmplification || showCenterMix) rows += CinematicMenuRow.Divider("line")
    if (showAudioDelay) {
        rows += CinematicMenuRow.Stepper(
            "delay",
            stringResource(Res.string.compose_player_audio_delay),
            formatDelay(audioDelayMs),
        ) { side ->
            onAudioDelayChanged((audioDelayMs + side * AUDIO_DELAY_STEP_MS).coerceIn(AUDIO_DELAY_MIN_MS, AUDIO_DELAY_MAX_MS))
        }
    }
    if (showAudioAmplification) {
        rows += CinematicMenuRow.Stepper(
            "boost",
            stringResource(Res.string.compose_player_audio_amplification),
            formatDb(audioAmplificationDb),
        ) { side ->
            onAudioAmplificationChanged((audioAmplificationDb + side).coerceIn(AUDIO_AMPLIFICATION_MIN_DB, AUDIO_AMPLIFICATION_MAX_DB))
        }
    }
    if (showCenterMix) {
        rows += CinematicMenuRow.Stepper(
            "center",
            stringResource(Res.string.compose_player_center_mix),
            formatDb(centerMixLevelDb),
        ) { side ->
            onCenterMixLevelChanged((centerMixLevelDb + side).coerceIn(CENTER_MIX_LEVEL_MIN_DB, CENTER_MIX_LEVEL_MAX_DB))
        }
    }
    if (showAudioAmplification) {
        rows += CinematicMenuRow.Choice(
            key = "persist",
            label = stringResource(Res.string.compose_player_audio_amplification_keep),
            detail = onOff(keepAudioAmplification),
            onClick = { onKeepAudioAmplificationChanged(!keepAudioAmplification) },
        )
    }
    CinematicPlayerMenu(
        title = stringResource(Res.string.compose_player_audio_tracks),
        page = Unit,
        rows = rows,
        open = open,
        onDismiss = onDismiss,
        fromEnd = cinematicMenuButtonFromEnd(CinematicMenu.Audio, hasAudio = true),
        anchor = anchor,
        width = CinematicTokens.WideMenuWidth,
        wrapLabels = true,
    )
}

private enum class SubtitlePage { Root, Language, Track, Style }

/**
 * On or off first, then language, the subtitle itself, its look and its timing, each on its own
 * page. "Subtitle settings" opens the full subtitle panel for everything else (fonts, colours,
 * automatic sync and sync by ear).
 */
@Composable
internal fun CinematicSubtitleMenu(
    open: Boolean,
    anchor: CinematicMenuAnchor,
    hasAudioButton: Boolean,
    subtitleTracks: List<SubtitleTrack>,
    selectedSubtitleIndex: Int,
    addonSubtitles: List<AddonSubtitle>,
    selectedAddonSubtitle: AddonSubtitle?,
    isLoadingAddonSubtitles: Boolean,
    preferredSubtitleLanguage: String,
    secondaryPreferredSubtitleLanguage: String?,
    subtitleStyle: SubtitleStyleState,
    subtitleDelayMs: Int,
    onBuiltInTrackSelected: (Int) -> Unit,
    onAddonSubtitleSelected: (AddonSubtitle) -> Unit,
    onStyleChanged: (SubtitleStyleState) -> Unit,
    onSubtitleDelayChanged: (Int) -> Unit,
    onOpenFullSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val unknown = stringResource(Res.string.subtitle_language_unknown)
    val off = stringResource(Res.string.cinematic_player_off)
    val builtIn = stringResource(Res.string.compose_player_built_in)
    val addonLabel = stringResource(Res.string.addon_title)
    val forced = stringResource(Res.string.settings_playback_option_forced)
    val language = selectedSubtitleLanguageKey(subtitleTracks, selectedSubtitleIndex, selectedAddonSubtitle)
    val optionId = selectedSubtitleOptionId(subtitleTracks, selectedSubtitleIndex, selectedAddonSubtitle)
    val preferred = remember(preferredSubtitleLanguage, secondaryPreferredSubtitleLanguage) {
        preferredSubtitleTargets(preferredSubtitleLanguage, secondaryPreferredSubtitleLanguage)
    }
    val trackKey = subtitleTracksStructureKey(subtitleTracks)
    val addonKey = addonSubtitlesStructureKey(addonSubtitles)
    val languages = remember(trackKey, addonKey, preferred, subtitleStyle.showOnlyPreferredLanguages, language) {
        buildSubtitleLanguageItems(
            subtitleTracks = subtitleTracks,
            addonSubtitles = addonSubtitles,
            preferredLanguages = preferred,
            showOnlyPreferredLanguages = subtitleStyle.showOnlyPreferredLanguages && preferred.isNotEmpty(),
            selectedLanguageKey = language,
        ).filter { it.key != SubtitleOffLanguageKey }
    }
    var page by remember { mutableStateOf(SubtitlePage.Root) }
    var browsing by remember { mutableStateOf(language) }
    // The row to come back to when a page is left again.
    var cameFrom by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(open) {
        if (open) {
            page = SubtitlePage.Root
            cameFrom = null
        }
    }
    val isOn = language != SubtitleOffLanguageKey

    @Composable
    fun languageLabel(key: String): String = when (key) {
        SubtitleUnknownLanguageKey -> unknown
        SubtitleOffLanguageKey -> off
        else -> languageLabelForCode(key)
    }

    fun options(of: String) = buildSubtitleSelectionOptions(of, subtitleTracks, addonSubtitles)

    fun goTo(next: SubtitlePage, from: String) {
        cameFrom = from
        page = next
    }

    fun choose(option: SubtitleSelectionOption) {
        when (option) {
            is SubtitleSelectionOption.BuiltIn -> onBuiltInTrackSelected(option.track.index)
            is SubtitleSelectionOption.Addon -> onAddonSubtitleSelected(option.subtitle)
        }
        onDismiss()
    }

    val rows = mutableListOf<CinematicMenuRow>()
    when (page) {
        SubtitlePage.Root -> {
            rows += CinematicMenuRow.Choice("on", stringResource(Res.string.cinematic_player_on), isOn) {
                val first = if (isOn) null else languages.firstOrNull()?.let { options(it.key).firstOrNull() }
                if (first != null) choose(first) else onDismiss()
            }
            rows += CinematicMenuRow.Choice("off", off, !isOn) {
                onBuiltInTrackSelected(-1)
                onDismiss()
            }
            rows += CinematicMenuRow.Divider("line")
            val loading = isLoadingAddonSubtitles && languages.isEmpty()
            rows += CinematicMenuRow.Open(
                "language",
                stringResource(Res.string.cinematic_player_language),
                if (loading) stringResource(Res.string.player_loading_subtitles) else languageLabel(language),
            ) { goTo(SubtitlePage.Language, "language") }
            if (isOn) {
                val current = options(language).firstOrNull { it.id == optionId }
                rows += CinematicMenuRow.Open(
                    "track",
                    stringResource(Res.string.cinematic_player_subtitle),
                    current?.let { "${it.title(unknown)} · ${it.source(builtIn, addonLabel)}" },
                ) {
                    browsing = language
                    goTo(SubtitlePage.Track, "track")
                }
            }
            rows += CinematicMenuRow.Open(
                "style",
                stringResource(Res.string.compose_player_style),
                stringResource(Res.string.compose_player_font_size_value, subtitleStyle.fontSizeSp),
            ) { goTo(SubtitlePage.Style, "style") }
            rows += CinematicMenuRow.Stepper(
                "delay",
                stringResource(Res.string.compose_player_subtitle_delay),
                formatDelay(subtitleDelayMs),
            ) { side ->
                onSubtitleDelayChanged(
                    (subtitleDelayMs + side * SUBTITLE_DELAY_STEP_MS).coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS),
                )
            }
            rows += CinematicMenuRow.Open("full", stringResource(Res.string.cinematic_player_subtitle_settings)) {
                onOpenFullSettings()
            }
        }
        SubtitlePage.Language -> {
            languages.forEach { item ->
                rows += CinematicMenuRow.Choice(
                    key = "lang:${item.key}",
                    label = languageLabel(item.key),
                    checked = item.key == language,
                    detail = item.count.takeIf { it > 1 }?.toString(),
                    onClick = {
                        val found = options(item.key)
                        if (found.size == 1) {
                            choose(found.first())
                        } else {
                            browsing = item.key
                            goTo(SubtitlePage.Track, "language")
                        }
                    },
                )
            }
            if (isLoadingAddonSubtitles) {
                rows += CinematicMenuRow.Note("loading", stringResource(Res.string.player_loading_subtitles))
            }
            if (languages.isEmpty() && !isLoadingAddonSubtitles) {
                rows += CinematicMenuRow.Note("empty", stringResource(Res.string.compose_player_no_subtitles_found))
            }
        }
        SubtitlePage.Track -> options(browsing).distinctBy { it.id }.forEach { option ->
            rows += CinematicMenuRow.Choice(
                key = option.id,
                label = option.title(unknown),
                checked = option.id == optionId,
                detail = listOfNotNull(
                    option.source(builtIn, addonLabel),
                    option.badge(),
                    forced.takeIf { option is SubtitleSelectionOption.BuiltIn && option.track.isForced },
                ).joinToString(" · "),
                onClick = { choose(option) },
            )
        }
        SubtitlePage.Style -> {
            val style = subtitleStyle
            rows += CinematicMenuRow.Stepper(
                "size",
                stringResource(Res.string.compose_player_font_size),
                stringResource(Res.string.compose_player_font_size_value, style.fontSizeSp),
            ) { side -> onStyleChanged(style.copy(fontSizeSp = (style.fontSizeSp + side).coerceIn(subtitleFontSizeRangeSp))) }
            rows += CinematicMenuRow.Choice(
                "bold",
                stringResource(Res.string.compose_player_bold),
                detail = onOff(style.bold),
                onClick = { onStyleChanged(style.copy(bold = !style.bold)) },
            )
            rows += CinematicMenuRow.Choice(
                "outline",
                stringResource(Res.string.compose_player_outline),
                detail = onOff(style.outlineEnabled),
                onClick = { onStyleChanged(style.copy(outlineEnabled = !style.outlineEnabled)) },
            )
            rows += CinematicMenuRow.Choice(
                "shadow",
                stringResource(Res.string.subtitle_shadow),
                detail = onOff(style.appearance.shadowEnabled),
                onClick = {
                    onStyleChanged(style.copy(appearance = style.appearance.copy(shadowEnabled = !style.appearance.shadowEnabled)))
                },
            )
            val backgroundOpacity = (style.backgroundColor.alpha * 100).roundToInt()
            rows += CinematicMenuRow.Stepper(
                "background",
                stringResource(Res.string.subtitle_background_opacity),
                "$backgroundOpacity%",
                swatch = style.backgroundColor.copy(alpha = 1f),
            ) { side ->
                val next = ((backgroundOpacity + side * 10).coerceIn(0, 100)) / 100f
                onStyleChanged(style.copy(backgroundColor = style.backgroundColor.copy(alpha = next)))
            }
            rows += CinematicMenuRow.Stepper(
                "offset",
                stringResource(Res.string.compose_player_bottom_offset),
                style.bottomOffset.toString(),
            ) { side -> onStyleChanged(style.copy(bottomOffset = (style.bottomOffset + side * 5).coerceIn(0, 200))) }
        }
    }
    CinematicPlayerMenu(
        title = when (page) {
            SubtitlePage.Root -> stringResource(Res.string.compose_player_subtitles)
            SubtitlePage.Language -> stringResource(Res.string.cinematic_player_language)
            SubtitlePage.Track -> languageLabel(browsing)
            SubtitlePage.Style -> stringResource(Res.string.compose_player_style)
        },
        page = page,
        rows = rows,
        open = open,
        onDismiss = onDismiss,
        fromEnd = cinematicMenuButtonFromEnd(CinematicMenu.Subtitles, hasAudio = hasAudioButton),
        anchor = anchor,
        onBack = if (page != SubtitlePage.Root) ({ page = SubtitlePage.Root }) else null,
        startKey = cameFrom.takeIf { page == SubtitlePage.Root },
    )
}

@Composable
private fun SubtitleSelectionOption.title(unknown: String): String = when (this) {
    is SubtitleSelectionOption.BuiltIn -> localizedTrackDisplayName(track.label, track.language, track.index)
    is SubtitleSelectionOption.Addon -> subtitle.title
        ?: (subtitle.label ?: subtitle.display).takeIf { it.isNotBlank() }
        ?: languageLabelForCode(subtitle.language).ifBlank { unknown }
}

private fun SubtitleSelectionOption.source(builtIn: String, addonLabel: String): String = when (this) {
    is SubtitleSelectionOption.BuiltIn -> builtIn
    is SubtitleSelectionOption.Addon -> subtitle.addonName ?: addonLabel
}

private fun SubtitleSelectionOption.badge(): String? = when (this) {
    is SubtitleSelectionOption.BuiltIn -> track.formatBadge?.label
    is SubtitleSelectionOption.Addon -> subtitle.formatBadge?.label
}
