@file:OptIn(ExperimentalLayoutApi::class)

package com.nuvio.app.features.settings

import com.nuvio.app.core.ui.rememberOverlayGlassBackdrop
import com.nuvio.app.core.ui.nuvioOverlayGlass
import com.nuvio.app.core.ui.rememberNuvioDialogMotion
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.features.localaiostreams.AioStreamsOption
import com.nuvio.app.features.localaiostreams.AioStreamsPresetInfo
import com.nuvio.app.features.localaiostreams.AioStreamsServiceInfo
import com.nuvio.app.features.localaiostreams.LocalAioStreamsConfigRepository
import com.nuvio.app.features.localaiostreams.LocalAioStreamsConfigState
import com.nuvio.app.features.localaiostreams.LocalAioStreamsPlatform
import com.nuvio.app.features.localaiostreams.LocalAioStreamsState
import com.nuvio.app.features.localaiostreams.atPath
import com.nuvio.app.features.localaiostreams.bool
import com.nuvio.app.features.localaiostreams.defaultPresetOptions
import com.nuvio.app.features.localaiostreams.firstLink
import com.nuvio.app.features.localaiostreams.newPresetInstanceId
import com.nuvio.app.features.localaiostreams.plainDescription
import com.nuvio.app.features.localaiostreams.string
import com.nuvio.app.features.localaiostreams.stringArray
import com.nuvio.app.features.localaiostreams.stringList
import com.nuvio.app.features.localaiostreams.text
import com.nuvio.app.features.localaiostreams.withKey
import com.nuvio.app.features.localaiostreams.withPath
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Settings → Integrations → AIOStreams (On device) → AIOStreams configuration: the on-device
 * server's configuration edited natively, as AIOMetadata's is. Addons and services are drawn from
 * the option lists the server publishes, so new ones appear without an app update. What the app
 * does not show stays as the configure page left it.
 */
internal fun LazyListScope.localAioStreamsConfigContent(isTablet: Boolean) {
    item(key = "aiostreams_config_changes") { ConfigChangesSection(isTablet) }
    item(key = "aiostreams_config_general") { ReadyOnly { ready -> GeneralSection(isTablet, ready) } }
    item(key = "aiostreams_config_services") { ReadyOnly { ready -> ServicesSection(isTablet, ready) } }
    item(key = "aiostreams_config_addons") { ReadyOnly { ready -> AddonsSection(isTablet, ready) } }
    item(key = "aiostreams_config_filters") { ReadyOnly { ready -> FiltersSection(isTablet, ready) } }
    item(key = "aiostreams_config_sorting") { ReadyOnly { ready -> SortingSection(isTablet, ready) } }
    item(key = "aiostreams_config_formatter") { ReadyOnly { ready -> FormatterSection(isTablet, ready) } }
    item(key = "aiostreams_config_more") { ReadyOnly { MoreSection(isTablet) } }
}

private fun edit(transform: (JsonObject) -> JsonObject) = LocalAioStreamsConfigRepository.edit(transform)

@Composable
private fun ReadyOnly(content: @Composable (LocalAioStreamsConfigState.Ready) -> Unit) {
    val state by LocalAioStreamsConfigRepository.state.collectAsStateWithLifecycle()
    (state as? LocalAioStreamsConfigState.Ready)?.let { content(it) }
}

// Load, save and discard.

@Composable
private fun ConfigChangesSection(isTablet: Boolean) {
    val server by LocalAioStreamsPlatform.state.collectAsStateWithLifecycle()
    val account by LocalAioStreamsPlatform.account.collectAsStateWithLifecycle()
    val state by LocalAioStreamsConfigRepository.state.collectAsStateWithLifecycle()
    val port = (server as? LocalAioStreamsState.Running)?.port
    LaunchedEffect(port, account?.uuid) { LocalAioStreamsConfigRepository.load() }

    SettingsSection(title = stringResource(Res.string.aiostreams_config_section_changes), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            when (val current = state) {
                LocalAioStreamsConfigState.NotRunning -> Note(isTablet, stringResource(Res.string.aiostreams_config_not_running))
                LocalAioStreamsConfigState.Loading -> Row(
                    modifier = Modifier.fillMaxWidth().padding(rowPadding(isTablet)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(Res.string.aiostreams_config_loading), style = MaterialTheme.typography.bodyMedium)
                }
                is LocalAioStreamsConfigState.Failed -> Column(
                    modifier = Modifier.fillMaxWidth().padding(rowPadding(isTablet)),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        stringResource(Res.string.aiostreams_config_failed, current.message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedButton(onClick = { LocalAioStreamsConfigRepository.load(force = true) }) {
                        Text(stringResource(Res.string.aiostreams_config_retry))
                    }
                }
                is LocalAioStreamsConfigState.Ready -> Column(
                    modifier = Modifier.fillMaxWidth().padding(rowPadding(isTablet)),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val message = when {
                        current.error != null -> stringResource(Res.string.aiostreams_config_save_failed, current.error)
                        current.saving -> stringResource(Res.string.aiostreams_config_saving)
                        current.dirty -> stringResource(Res.string.aiostreams_config_unsaved)
                        current.savedOnce -> stringResource(Res.string.aiostreams_config_saved)
                        else -> stringResource(Res.string.aiostreams_config_up_to_date, current.catalog.version ?: "?")
                    }
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (current.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = LocalAioStreamsConfigRepository::save,
                            enabled = current.dirty && !current.saving,
                        ) { Text(stringResource(Res.string.aiostreams_config_save)) }
                        OutlinedButton(
                            onClick = LocalAioStreamsConfigRepository::discard,
                            enabled = current.dirty && !current.saving,
                        ) { Text(stringResource(Res.string.aiostreams_config_discard)) }
                        TextButton(
                            onClick = { LocalAioStreamsConfigRepository.load(force = true) },
                            enabled = !current.saving,
                        ) { Text(stringResource(Res.string.aiostreams_config_reload)) }
                    }
                }
            }
        }
    }
}

// General.

@Composable
private fun GeneralSection(isTablet: Boolean, ready: LocalAioStreamsConfigState.Ready) {
    val config = ready.draft
    SettingsSection(title = stringResource(Res.string.aiostreams_config_section_general), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            ConfigTextRow(
                isTablet = isTablet,
                title = stringResource(Res.string.aiostreams_config_addon_name),
                description = stringResource(Res.string.aiostreams_config_addon_name_description),
                value = config.string("addonName").orEmpty(),
                resetKey = ready.generation,
                onChange = { value -> edit { it.withKey("addonName", value.ifBlank { null }?.let { JsonPrimitive(it) }) } },
            )
            ConfigSwitch(isTablet, Res.string.aiostreams_config_hide_errors, Res.string.aiostreams_config_hide_errors_description,
                config.bool("hideErrors") == true) { v -> edit { it.withKey("hideErrors", JsonPrimitive(v)) } }
            ConfigSwitch(isTablet, Res.string.aiostreams_config_statistics, Res.string.aiostreams_config_statistics_description,
                config.pathBool("statistics", "enabled")) { v -> edit { it.withPath(listOf("statistics", "enabled"), JsonPrimitive(v)) } }
            ConfigSwitch(isTablet, Res.string.aiostreams_config_precache, Res.string.aiostreams_config_precache_description,
                config.bool("precacheNextEpisode") == true) { v -> edit { it.withKey("precacheNextEpisode", JsonPrimitive(v)) } }
            SettingsGroupDivider(isTablet = isTablet)
            ConfigTextRow(
                isTablet = isTablet,
                title = stringResource(Res.string.aiostreams_config_tmdb_token),
                description = stringResource(Res.string.aiostreams_config_tmdb_token_description),
                value = config.string("tmdbAccessToken").orEmpty(),
                secret = true,
                resetKey = ready.generation,
                onChange = { value -> edit { it.withKey("tmdbAccessToken", value.ifBlank { null }?.let { JsonPrimitive(it) }) } },
            )
            SettingsGroupDivider(isTablet = isTablet)
            ConfigTextRow(
                isTablet = isTablet,
                title = stringResource(Res.string.aiostreams_config_tvdb_key),
                description = stringResource(Res.string.aiostreams_config_tvdb_key_description),
                value = config.string("tvdbApiKey").orEmpty(),
                secret = true,
                resetKey = ready.generation,
                onChange = { value -> edit { it.withKey("tvdbApiKey", value.ifBlank { null }?.let { JsonPrimitive(it) }) } },
            )
        }
    }
}

// Services.

@Composable
private fun ServicesSection(isTablet: Boolean, ready: LocalAioStreamsConfigState.Ready) {
    val services = ready.catalog.services
    if (services.isEmpty()) return
    val configured = (ready.draft["services"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    SettingsSection(title = stringResource(Res.string.aiostreams_config_section_services), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            Note(isTablet, stringResource(Res.string.aiostreams_config_services_note))
            services.forEach { service ->
                SettingsGroupDivider(isTablet = isTablet)
                ServiceRow(isTablet, service, configured.firstOrNull { it.string("id") == service.id }, ready.generation)
            }
        }
    }
}

@Composable
private fun ServiceRow(isTablet: Boolean, service: AioStreamsServiceInfo, entry: JsonObject?, resetKey: Int) {
    var expanded by rememberSaveable(service.id) { mutableStateOf(false) }
    val enabled = entry != null && entry.bool("enabled") != false
    val credentials = entry?.get("credentials") as? JsonObject ?: JsonObject(emptyMap())
    val status = when {
        entry == null -> stringResource(Res.string.aiostreams_config_service_unset)
        enabled -> stringResource(Res.string.aiostreams_config_service_on)
        else -> stringResource(Res.string.aiostreams_config_service_off)
    }
    ExpandableHeader(
        isTablet = isTablet,
        title = service.name,
        description = status,
        expanded = expanded,
        onToggleExpanded = { expanded = !expanded },
        checked = enabled,
        onCheckedChange = { value -> edit { config -> updateService(config, service.id) { it.withKey("enabled", JsonPrimitive(value)) } } },
    )
    if (expanded) {
        Column(modifier = Modifier.padding(start = 8.dp)) {
            service.signUpText?.takeIf { it.isNotBlank() }?.let { NoteWithLink(isTablet, it) }
            OptionEditors(
                isTablet = isTablet,
                options = service.credentials,
                values = credentials,
                showAdvanced = true,
                resetKey = resetKey,
                keyPrefix = "service:${service.id}",
                onChange = { id, value ->
                    edit { config ->
                        updateService(config, service.id) { current ->
                            val creds = current["credentials"] as? JsonObject ?: JsonObject(emptyMap())
                            current.withKey("credentials", creds.withKey(id, value))
                        }
                    }
                },
            )
        }
    }
}

/** Changes one service's entry, adding it (switched on) if the configuration has none yet. */
private fun updateService(config: JsonObject, id: String, transform: (JsonObject) -> JsonObject): JsonObject {
    val services = (config["services"] as? JsonArray).orEmpty().toMutableList()
    val index = services.indexOfFirst { (it as? JsonObject)?.string("id") == id }
    if (index >= 0) {
        services[index] = transform(services[index] as JsonObject)
    } else {
        val fresh = JsonObject(
            mapOf("id" to JsonPrimitive(id), "enabled" to JsonPrimitive(true), "credentials" to JsonObject(emptyMap())),
        )
        services += transform(fresh)
    }
    return config.withKey("services", JsonArray(services))
}

// Addons.

@Composable
private fun AddonsSection(isTablet: Boolean, ready: LocalAioStreamsConfigState.Ready) {
    val presets = (ready.draft["presets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    val available = ready.catalog.presets.filter { !it.removed }
    var picking by rememberSaveable { mutableStateOf(false) }
    var justAdded by rememberSaveable { mutableStateOf<String?>(null) }

    SettingsSection(title = stringResource(Res.string.aiostreams_config_section_addons), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            if (presets.isEmpty()) Note(isTablet, stringResource(Res.string.aiostreams_config_addons_empty))
            presets.forEachIndexed { index, preset ->
                if (index > 0) SettingsGroupDivider(isTablet = isTablet)
                PresetRow(
                    isTablet = isTablet,
                    preset = preset,
                    info = ready.catalog.preset(preset.string("type").orEmpty()),
                    index = index,
                    count = presets.size,
                    startExpanded = preset.string("instanceId") == justAdded,
                    resetKey = ready.generation,
                )
            }
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = stringResource(Res.string.aiostreams_config_add_addon),
                description = stringResource(Res.string.aiostreams_config_add_addon_description, available.size),
                isTablet = isTablet,
                onClick = { picking = true },
            )
        }
    }

    if (picking) {
        AddonPickerDialog(
            catalog = available,
            onDismiss = { picking = false },
            onPick = { info ->
                picking = false
                var added: String? = null
                edit { config ->
                    val instanceId = newPresetInstanceId(config)
                    added = instanceId
                    val entry = JsonObject(
                        mapOf(
                            "type" to JsonPrimitive(info.id),
                            "instanceId" to JsonPrimitive(instanceId),
                            "enabled" to JsonPrimitive(true),
                            "options" to defaultPresetOptions(info),
                        ),
                    )
                    config.withKey("presets", JsonArray((config["presets"] as? JsonArray).orEmpty() + entry))
                }
                justAdded = added
            },
        )
    }
}

@Composable
private fun PresetRow(
    isTablet: Boolean,
    preset: JsonObject,
    info: AioStreamsPresetInfo?,
    index: Int,
    count: Int,
    startExpanded: Boolean,
    resetKey: Int,
) {
    val instanceId = preset.string("instanceId").orEmpty()
    val type = preset.string("type").orEmpty()
    var expanded by rememberSaveable(instanceId) { mutableStateOf(startExpanded) }
    var showAdvanced by rememberSaveable(instanceId + ":advanced") { mutableStateOf(false) }
    val options = preset["options"] as? JsonObject ?: JsonObject(emptyMap())
    val name = options.string("name")?.takeIf { it.isNotBlank() } ?: info?.name
        ?: stringResource(Res.string.aiostreams_config_unknown_addon, type)
    val description = when {
        info?.disabledReason != null -> stringResource(Res.string.aiostreams_config_unavailable, info.disabledReason)
        info != null && info.name != name -> info.name
        else -> info?.description?.let(::plainDescription)?.lineSequence()?.firstOrNull()
    }

    ExpandableHeader(
        isTablet = isTablet,
        title = name,
        description = description,
        expanded = expanded,
        onToggleExpanded = { expanded = !expanded },
        checked = preset.bool("enabled") != false,
        onCheckedChange = { value -> edit { updatePreset(it, instanceId) { p -> p.withKey("enabled", JsonPrimitive(value)) } } },
    )
    if (!expanded) return
    Column(modifier = Modifier.padding(start = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = if (isTablet) 12.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { edit { movePreset(it, index, -1) } }, enabled = index > 0) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(Res.string.aiostreams_config_move_up))
            }
            IconButton(onClick = { edit { movePreset(it, index, 1) } }, enabled = index < count - 1) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(Res.string.aiostreams_config_move_down))
            }
            IconButton(onClick = { edit { removePreset(it, instanceId) } }) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(Res.string.aiostreams_config_remove))
            }
            if (info?.options?.any { it.advanced } == true) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(Res.string.aiostreams_config_show_advanced),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Switch(checked = showAdvanced, onCheckedChange = { showAdvanced = it })
                }
            }
        }
        if (info != null) {
            OptionEditors(
                isTablet = isTablet,
                options = info.options,
                values = options,
                showAdvanced = showAdvanced,
                resetKey = resetKey,
                keyPrefix = "preset:$instanceId",
                onChange = { id, value ->
                    edit { config ->
                        updatePreset(config, instanceId) { p ->
                            val current = p["options"] as? JsonObject ?: JsonObject(emptyMap())
                            p.withKey("options", current.withKey(id, value))
                        }
                    }
                },
            )
        }
    }
}

private fun presetList(config: JsonObject): MutableList<JsonElement> =
    (config["presets"] as? JsonArray).orEmpty().toMutableList()

private fun updatePreset(config: JsonObject, instanceId: String, transform: (JsonObject) -> JsonObject): JsonObject {
    val presets = presetList(config)
    val index = presets.indexOfFirst { (it as? JsonObject)?.string("instanceId") == instanceId }
    if (index < 0) return config
    presets[index] = transform(presets[index] as JsonObject)
    return config.withKey("presets", JsonArray(presets))
}

private fun movePreset(config: JsonObject, index: Int, by: Int): JsonObject {
    val presets = presetList(config)
    val target = index + by
    if (index !in presets.indices || target !in presets.indices) return config
    presets.add(target, presets.removeAt(index))
    return config.withKey("presets", JsonArray(presets))
}

private fun removePreset(config: JsonObject, instanceId: String): JsonObject =
    config.withKey("presets", JsonArray(presetList(config).filterNot { (it as? JsonObject)?.string("instanceId") == instanceId }))

@Composable
private fun AddonPickerDialog(
    catalog: List<AioStreamsPresetInfo>,
    onDismiss: () -> Unit,
    onPick: (AioStreamsPresetInfo) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val categories = remember(catalog) { catalog.mapNotNull { it.category }.distinct() }
    val shown = catalog.filter { preset ->
        (category == null || preset.category == category) &&
            (query.isBlank() || preset.name.contains(query, ignoreCase = true) ||
                preset.description.contains(query, ignoreCase = true))
    }
    val glassBackdrop = rememberOverlayGlassBackdrop()
    val motion = rememberNuvioDialogMotion(onDismiss)
    AlertDialog(
        modifier = motion.modifier.nuvioOverlayGlass(glassBackdrop, AlertDialogDefaults.shape, AlertDialogDefaults.containerColor),
        containerColor = if (glassBackdrop != null) Color.Transparent else AlertDialogDefaults.containerColor,
        onDismissRequest = motion.onDismissRequest,
        title = { Text(stringResource(Res.string.aiostreams_config_add_addon)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PlainField(query, { query = it }, stringResource(Res.string.aiostreams_config_search_addons))
                if (categories.size > 1) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Chip(
                            label = stringResource(Res.string.aiostreams_config_all_categories),
                            selected = category == null,
                            onClick = { category = null },
                        )
                        categories.forEach { value ->
                            Chip(label = categoryLabel(value), selected = category == value, onClick = { category = value })
                        }
                    }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(shown, key = { it.id }) { preset ->
                        val disabled = preset.disabledReason != null
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !disabled) { motion.dismissThen { onPick(preset) } }
                                .padding(vertical = 10.dp),
                        ) {
                            Text(
                                preset.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = if (disabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            )
                            val line = preset.disabledReason?.let { stringResource(Res.string.aiostreams_config_unavailable, it) }
                                ?: plainDescription(preset.description)
                            if (line.isNotBlank()) {
                                Text(
                                    line,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = motion.onDismissRequest) { Text(stringResource(Res.string.aiostreams_config_close)) } },
    )
}

private fun categoryLabel(value: String): String =
    value.split('_', '-', ' ').filter { it.isNotBlank() }.joinToString(" ") { part ->
        part.lowercase().replaceFirstChar { it.uppercase() }
    }

// Options, drawn from the server's descriptions.

@Composable
private fun OptionEditors(
    isTablet: Boolean,
    options: List<AioStreamsOption>,
    values: JsonObject,
    showAdvanced: Boolean,
    resetKey: Int,
    keyPrefix: String,
    onChange: (String, JsonElement?) -> Unit,
) {
    options
        .filter { it.forced == null && (showAdvanced || !it.advanced) }
        .forEach { option ->
            OptionEditor(
                isTablet = isTablet,
                option = option,
                value = values[option.id],
                showAdvanced = showAdvanced,
                resetKey = resetKey,
                key = "$keyPrefix:${option.id}",
                onChange = { onChange(option.id, it) },
            )
        }
}

@Composable
private fun OptionEditor(
    isTablet: Boolean,
    option: AioStreamsOption,
    value: JsonElement?,
    showAdvanced: Boolean,
    resetKey: Int,
    key: String,
    onChange: (JsonElement?) -> Unit,
) {
    val current = value ?: option.default
    val title = option.name.ifBlank { option.id }
    val description = plainDescription(option.description)
    when (option.type) {
        "alert" -> if (option.description.isNotBlank()) NoteWithLink(isTablet, option.description)
        "boolean" -> SettingsSwitchRow(
            title = title,
            description = description.ifBlank { null },
            checked = (current as? JsonPrimitive)?.booleanOrNull == true,
            isTablet = isTablet,
            onCheckedChange = { onChange(JsonPrimitive(it)) },
        )
        "select" -> SettingsChipRow(title = title, description = description, isTablet = isTablet) {
            option.choices.forEach { (choice, label) ->
                Chip(label = label, selected = current == choice, onClick = { onChange(choice) })
            }
        }
        "multi-select" -> {
            val selected = (current as? JsonArray).orEmpty()
            SettingsChipRow(title = title, description = description, isTablet = isTablet) {
                option.choices.forEach { (choice, label) ->
                    Chip(
                        label = label,
                        selected = choice in selected,
                        onClick = {
                            val next = if (choice in selected) selected - choice else selected + choice
                            onChange(JsonArray(next))
                        },
                    )
                }
            }
        }
        "select-with-custom" -> Column {
            val known = option.choices.any { it.first == current }
            SettingsChipRow(title = title, description = description, isTablet = isTablet) {
                option.choices.forEach { (choice, label) ->
                    Chip(label = label, selected = current == choice, onClick = { onChange(choice) })
                }
            }
            ConfigTextRow(
                isTablet = isTablet,
                title = null,
                description = null,
                value = if (known) "" else current.text().orEmpty(),
                resetKey = resetKey,
                stateKey = key,
                onChange = { text -> onChange(text.ifBlank { null }?.let { JsonPrimitive(it) }) },
            )
        }
        "number" -> ConfigTextRow(
            isTablet = isTablet,
            title = title,
            description = description,
            value = (current as? JsonPrimitive)?.let { it.longOrNull?.toString() ?: it.doubleOrNull?.toString() }.orEmpty(),
            keyboardType = KeyboardType.Number,
            resetKey = resetKey,
            stateKey = key,
            onChange = { text ->
                val trimmed = text.trim()
                onChange(trimmed.toLongOrNull()?.let { JsonPrimitive(it) } ?: trimmed.toDoubleOrNull()?.let { JsonPrimitive(it) })
            },
        )
        "string", "password", "url", "oauth" -> ConfigTextRow(
            isTablet = isTablet,
            title = title,
            description = description,
            value = current.text().orEmpty(),
            secret = option.type == "password",
            keyboardType = if (option.type == "url") KeyboardType.Uri else KeyboardType.Text,
            resetKey = resetKey,
            stateKey = key,
            onChange = { text -> onChange(text.ifBlank { null }?.let { JsonPrimitive(it) }) },
        )
        "subsection" -> Column {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = 8.dp),
            )
            if (description.isNotBlank()) Note(isTablet, description)
            val inner = current as? JsonObject ?: JsonObject(emptyMap())
            Column(modifier = Modifier.padding(start = 8.dp)) {
                OptionEditors(
                    isTablet = isTablet,
                    options = option.subOptions,
                    values = inner,
                    showAdvanced = showAdvanced,
                    resetKey = resetKey,
                    keyPrefix = key,
                    onChange = { id, sub -> onChange(inner.withKey(id, sub)) },
                )
            }
        }
        // Socials are links only; server lists and endpoints need the configure page's editors.
        "socials" -> Unit
        else -> Note(isTablet, stringResource(Res.string.aiostreams_config_web_only, title))
    }
}

// Filters.

private data class FilterKind(val label: StringResource, val suffix: String, val values: List<String>)

private val AIOSTREAMS_LANGUAGES = listOf(
    "English", "Japanese", "Chinese", "Russian", "Arabic", "Portuguese", "Portuguese (Brazil)", "Spanish", "French",
    "German", "Italian", "Korean", "Hindi", "Bengali", "Punjabi", "Marathi", "Gujarati", "Tamil", "Telugu", "Kannada",
    "Malayalam", "Thai", "Vietnamese", "Indonesian", "Turkish", "Hebrew", "Persian", "Ukrainian", "Greek", "Lithuanian",
    "Latvian", "Estonian", "Polish", "Czech", "Slovak", "Hungarian", "Romanian", "Bulgarian", "Serbian", "Croatian",
    "Slovenian", "Dutch", "Danish", "Finnish", "Swedish", "Norwegian", "Malay", "Latino", "Dual Audio", "Dubbed",
    "Multi", "Original", "Unknown",
)

private val FILTER_KINDS = listOf(
    FilterKind(Res.string.aiostreams_config_resolutions, "Resolutions",
        listOf("2160p", "1440p", "1080p", "720p", "576p", "480p", "360p", "240p", "144p", "Unknown")),
    FilterKind(Res.string.aiostreams_config_qualities, "Qualities",
        listOf("BluRay REMUX", "BluRay", "WEB-DL", "WEBRip", "HDRip", "HC HD-Rip", "DVD REMUX", "DVDRip", "HDTV",
            "CAM", "TS", "TC", "SCR", "Unknown")),
    FilterKind(Res.string.aiostreams_config_languages, "Languages", AIOSTREAMS_LANGUAGES),
    FilterKind(Res.string.aiostreams_config_subtitles, "Subtitles", AIOSTREAMS_LANGUAGES),
    FilterKind(Res.string.aiostreams_config_visual_tags, "VisualTags",
        listOf("HDR+DV", "DV Only", "HDR Only", "HDR10+", "HDR10", "DV", "HDR", "HLG", "10bit", "3D", "IMAX", "AI",
            "Upscaled", "SDR", "H-OU", "H-SBS", "Unknown")),
    FilterKind(Res.string.aiostreams_config_audio_tags, "AudioTags",
        listOf("Atmos", "DD+", "DD", "DTS:X", "DTS-HD MA", "DTS-HD", "DTS-ES", "DTS", "TrueHD", "PCM", "OPUS", "FLAC",
            "AAC", "Unknown")),
    FilterKind(Res.string.aiostreams_config_audio_channels, "AudioChannels", listOf("2.0", "5.1", "6.1", "7.1", "Unknown")),
    FilterKind(Res.string.aiostreams_config_encodes, "Encodes",
        listOf("AV1", "HEVC", "AVC", "VC-1", "XviD", "DivX", "MPEG-4", "Unknown")),
    FilterKind(Res.string.aiostreams_config_stream_types, "StreamTypes",
        listOf("p2p", "live", "stremio-usenet", "archive", "usenet", "debrid", "http", "external", "youtube", "error",
            "statistic", "info")),
)

/** The filter lists, in the order the modes are offered. */
private enum class FilterMode(val prefix: String, val label: StringResource) {
    PREFERRED("preferred", Res.string.aiostreams_config_filter_preferred),
    REQUIRED("required", Res.string.aiostreams_config_filter_required),
    EXCLUDED("excluded", Res.string.aiostreams_config_filter_excluded),
    INCLUDED("included", Res.string.aiostreams_config_filter_included),
}

@Composable
private fun FiltersSection(isTablet: Boolean, ready: LocalAioStreamsConfigState.Ready) {
    val config = ready.draft
    SettingsSection(title = stringResource(Res.string.aiostreams_config_section_filters), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            Note(isTablet, stringResource(Res.string.aiostreams_config_filters_note))
            FILTER_KINDS.forEach { kind ->
                SettingsGroupDivider(isTablet = isTablet)
                FilterRow(isTablet, kind, config)
            }
            listOf(
                Res.string.aiostreams_config_keywords to "Keywords",
                Res.string.aiostreams_config_release_groups to "ReleaseGroups",
            ).forEach { (label, suffix) ->
                SettingsGroupDivider(isTablet = isTablet)
                TextListFilterRow(isTablet, label, suffix, config, ready.generation)
            }
            SettingsGroupDivider(isTablet = isTablet)
            SizeRow(isTablet, config, ready.generation)
            ConfigSwitch(isTablet, Res.string.aiostreams_config_exclude_uncached, Res.string.aiostreams_config_exclude_uncached_description,
                config.bool("excludeUncached") == true) { v -> edit { it.withKey("excludeUncached", JsonPrimitive(v)) } }
            ConfigSwitch(isTablet, Res.string.aiostreams_config_exclude_cached, Res.string.aiostreams_config_exclude_cached_description,
                config.bool("excludeCached") == true) { v -> edit { it.withKey("excludeCached", JsonPrimitive(v)) } }
            ConfigSwitch(isTablet, Res.string.aiostreams_config_exclude_season_packs, Res.string.aiostreams_config_exclude_season_packs_description,
                config.bool("excludeSeasonPacks") == true) { v -> edit { it.withKey("excludeSeasonPacks", JsonPrimitive(v)) } }
            ConfigSwitch(isTablet, Res.string.aiostreams_config_title_matching, Res.string.aiostreams_config_title_matching_description,
                config.pathBool("titleMatching", "enabled")) { v -> edit { it.withPath(listOf("titleMatching", "enabled"), JsonPrimitive(v)) } }
            ConfigSwitch(isTablet, Res.string.aiostreams_config_year_matching, Res.string.aiostreams_config_year_matching_description,
                config.pathBool("yearMatching", "enabled")) { v -> edit { it.withPath(listOf("yearMatching", "enabled"), JsonPrimitive(v)) } }
            ConfigSwitch(isTablet, Res.string.aiostreams_config_episode_matching, Res.string.aiostreams_config_episode_matching_description,
                config.pathBool("seasonEpisodeMatching", "enabled")) { v ->
                edit { it.withPath(listOf("seasonEpisodeMatching", "enabled"), JsonPrimitive(v)) }
            }
            ConfigSwitch(isTablet, Res.string.aiostreams_config_deduplicate, Res.string.aiostreams_config_deduplicate_description,
                config.pathBool("deduplicator", "enabled")) { v -> edit { it.withPath(listOf("deduplicator", "enabled"), JsonPrimitive(v)) } }
        }
    }
}

@Composable
private fun FilterRow(isTablet: Boolean, kind: FilterKind, config: JsonObject) {
    var expanded by rememberSaveable(kind.suffix) { mutableStateOf(false) }
    var mode by rememberSaveable(kind.suffix + ":mode") { mutableStateOf(FilterMode.PREFERRED) }
    val lists = FilterMode.entries.associateWith { config.stringList(it.prefix + kind.suffix) }
    val summary = FilterMode.entries
        .filter { lists[it].orEmpty().isNotEmpty() }
        .map { "${stringResource(it.label)}: ${lists[it].orEmpty().joinToString(", ")}" }
    ExpandableHeader(
        isTablet = isTablet,
        title = stringResource(kind.label),
        description = summary.joinToString(" · ").ifBlank { stringResource(Res.string.aiostreams_config_filter_none) },
        expanded = expanded,
        onToggleExpanded = { expanded = !expanded },
    )
    if (!expanded) return
    Column(
        modifier = Modifier.fillMaxWidth().padding(rowPadding(isTablet)),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterMode.entries.forEach { entry ->
                val count = lists[entry].orEmpty().size
                Chip(
                    label = stringResource(entry.label) + if (count > 0) " ($count)" else "",
                    selected = mode == entry,
                    onClick = { mode = entry },
                )
            }
        }
        val field = mode.prefix + kind.suffix
        val selected = lists[mode].orEmpty()
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Preferred ones rank in the order chosen, so the chosen ones come first, in order.
            val ordered = if (mode == FilterMode.PREFERRED) selected + (kind.values - selected.toSet()) else kind.values
            ordered.forEach { value ->
                val position = selected.indexOf(value)
                Chip(
                    label = if (mode == FilterMode.PREFERRED && position >= 0) "${position + 1}. $value" else value,
                    selected = position >= 0,
                    onClick = {
                        val next = if (position >= 0) selected - value else selected + value
                        edit { it.withKey(field, stringArray(next)) }
                    },
                )
            }
        }
    }
}

@Composable
private fun TextListFilterRow(isTablet: Boolean, label: StringResource, suffix: String, config: JsonObject, resetKey: Int) {
    var expanded by rememberSaveable(suffix) { mutableStateOf(false) }
    val modes = listOf(FilterMode.PREFERRED, FilterMode.REQUIRED, FilterMode.EXCLUDED, FilterMode.INCLUDED)
    val summary = modes
        .filter { config.stringList(it.prefix + suffix).isNotEmpty() }
        .map { "${stringResource(it.label)}: ${config.stringList(it.prefix + suffix).joinToString(", ")}" }
    ExpandableHeader(
        isTablet = isTablet,
        title = stringResource(label),
        description = summary.joinToString(" · ").ifBlank { stringResource(Res.string.aiostreams_config_filter_none) },
        expanded = expanded,
        onToggleExpanded = { expanded = !expanded },
    )
    if (!expanded) return
    modes.forEach { mode ->
        val field = mode.prefix + suffix
        ConfigTextRow(
            isTablet = isTablet,
            title = stringResource(mode.label),
            description = stringResource(Res.string.aiostreams_config_keywords_description),
            value = config.stringList(field).joinToString(", "),
            resetKey = resetKey,
            stateKey = field,
            onChange = { text ->
                val values = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                edit { it.withKey(field, stringArray(values)) }
            },
        )
    }
}

private const val BYTES_PER_GB = 1_000_000_000.0

@Composable
private fun SizeRow(isTablet: Boolean, config: JsonObject, resetKey: Int) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(rowPadding(isTablet)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(Res.string.aiostreams_config_size), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Text(
            stringResource(Res.string.aiostreams_config_size_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        listOf("movies" to Res.string.aiostreams_config_size_movies, "series" to Res.string.aiostreams_config_size_series)
            .forEach { (kind, label) ->
                val path = listOf("size", "global", kind)
                val range = (config.atPath(path) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
                val min = range?.getOrNull(0)?.takeIf { it > 0 }
                val max = range?.getOrNull(1)?.takeIf { it > 0 }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(label), modifier = Modifier.width(80.dp), style = MaterialTheme.typography.bodyMedium)
                    listOf(0, 1).forEach { end ->
                        val gb = (if (end == 0) min else max)?.let { formatGb(it / BYTES_PER_GB) }.orEmpty()
                        var text by remember(resetKey, kind, end) { mutableStateOf(gb) }
                        OutlinedTextField(
                            value = text,
                            onValueChange = { input ->
                                text = input
                                val bytes = input.trim().replace(',', '.').toDoubleOrNull()?.let { it * BYTES_PER_GB }
                                val newMin = if (end == 0) bytes else min
                                val newMax = if (end == 1) bytes else max
                                edit { config ->
                                    val value = if (newMin == null && newMax == null) {
                                        null
                                    } else {
                                        // The server reads [min, max]; 0 as max means no limit there too.
                                        JsonArray(listOf(JsonPrimitive((newMin ?: 0.0).toLong()), JsonPrimitive((newMax ?: 0.0).toLong())))
                                    }
                                    config.withPath(path, value)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = {
                                Text(stringResource(if (end == 0) Res.string.aiostreams_config_size_min else Res.string.aiostreams_config_size_max))
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            colors = fieldColors(),
                        )
                    }
                }
            }
    }
}

private fun formatGb(value: Double): String {
    val rounded = kotlin.math.round(value * 100) / 100
    return if (rounded == kotlin.math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
}

// Sorting.

private val SORT_KEYS = listOf(
    "cached", "library", "resolution", "quality", "streamExpressionScore", "streamExpressionMatched", "regexScore",
    "regexPatterns", "language", "subtitle", "visualTag", "audioTag", "audioChannel", "streamType", "encode", "size",
    "bitrate", "service", "seeders", "private", "age", "addon", "keyword", "seadex", "releaseGroup",
)

private fun sortKeyLabel(key: String): String = when (key) {
    "streamExpressionScore" -> "Stream expression score"
    "streamExpressionMatched" -> "Stream expression matched"
    "regexScore" -> "Regex score"
    "regexPatterns" -> "Regex patterns"
    "visualTag" -> "Visual tag"
    "audioTag" -> "Audio tag"
    "audioChannel" -> "Audio channels"
    "streamType" -> "Stream type"
    "releaseGroup" -> "Release group"
    "seadex" -> "SeaDex"
    else -> key.replaceFirstChar { it.uppercase() }
}

@Composable
private fun SortingSection(isTablet: Boolean, ready: LocalAioStreamsConfigState.Ready) {
    val path = listOf("sortCriteria", "global")
    val criteria = (ready.draft.atPath(path) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    val used = criteria.mapNotNull { it.string("key") }.toSet()
    fun write(next: List<JsonElement>) = edit { it.withPath(path, JsonArray(next)) }

    SettingsSection(title = stringResource(Res.string.aiostreams_config_section_sorting), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            Note(isTablet, stringResource(if (criteria.isEmpty()) Res.string.aiostreams_config_sorting_empty else Res.string.aiostreams_config_sorting_note))
            criteria.forEachIndexed { index, criterion ->
                val key = criterion.string("key").orEmpty()
                val descending = criterion.string("direction") != "asc"
                SettingsGroupDivider(isTablet = isTablet)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${index + 1}. ${sortKeyLabel(key)}",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Chip(
                        label = stringResource(if (descending) Res.string.aiostreams_config_sort_desc else Res.string.aiostreams_config_sort_asc),
                        selected = true,
                        onClick = {
                            val next = criteria.toMutableList<JsonElement>()
                            next[index] = criterion.withKey("direction", JsonPrimitive(if (descending) "asc" else "desc"))
                            write(next)
                        },
                    )
                    IconButton(onClick = {
                        val next = criteria.toMutableList<JsonElement>()
                        next.add(index - 1, next.removeAt(index))
                        write(next)
                    }, enabled = index > 0) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(Res.string.aiostreams_config_move_up))
                    }
                    IconButton(onClick = {
                        val next = criteria.toMutableList<JsonElement>()
                        next.add(index + 1, next.removeAt(index))
                        write(next)
                    }, enabled = index < criteria.size - 1) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(Res.string.aiostreams_config_move_down))
                    }
                    IconButton(onClick = { write(criteria.filterIndexed { i, _ -> i != index }) }) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(Res.string.aiostreams_config_remove))
                    }
                }
            }
            val unused = SORT_KEYS.filter { it !in used }
            if (unused.isNotEmpty()) {
                SettingsGroupDivider(isTablet = isTablet)
                SettingsChipRow(
                    title = stringResource(Res.string.aiostreams_config_sort_add),
                    description = "",
                    isTablet = isTablet,
                ) {
                    unused.forEach { key ->
                        Chip(label = sortKeyLabel(key), selected = false, onClick = {
                            val entry = JsonObject(mapOf("key" to JsonPrimitive(key), "direction" to JsonPrimitive("desc")))
                            write(criteria + entry)
                        })
                    }
                }
            }
        }
    }
}

// Formatting.

private val FORMATTERS = listOf(
    "gdrive" to "Google Drive",
    "prism" to "Prism",
    "tamtaro" to "Tamtaro",
    "lightgdrive" to "Light Google Drive",
    "minimalisticgdrive" to "Minimalistic Google Drive",
    "torrentio" to "Torrentio",
    "torbox" to "TorBox",
)

@Composable
private fun FormatterSection(isTablet: Boolean, ready: LocalAioStreamsConfigState.Ready) {
    val current = ready.draft.atPath(listOf("formatter", "id")).text()
    SettingsSection(title = stringResource(Res.string.aiostreams_config_section_formatter), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            SettingsChipRow(
                title = stringResource(Res.string.aiostreams_config_formatter),
                description = stringResource(Res.string.aiostreams_config_formatter_description),
                isTablet = isTablet,
                footer = if (current == "custom") stringResource(Res.string.aiostreams_config_formatter_custom) else null,
            ) {
                FORMATTERS.forEach { (id, label) ->
                    Chip(label = label, selected = current == id, onClick = {
                        // Only the id changes, so a custom template stays for switching back.
                        edit { it.withPath(listOf("formatter", "id"), JsonPrimitive(id)) }
                    })
                }
                if (current == "custom") Chip(label = "Custom", selected = true, onClick = {})
            }
        }
    }
}

@Composable
private fun MoreSection(isTablet: Boolean) {
    val uriHandler = LocalUriHandler.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val account by LocalAioStreamsPlatform.account.collectAsStateWithLifecycle()
    SettingsSection(title = stringResource(Res.string.aiostreams_config_section_more), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            SettingsNavigationRow(
                title = stringResource(Res.string.aiostreams_config_more_title),
                description = stringResource(Res.string.aiostreams_config_more_description),
                isTablet = isTablet,
                onClick = {
                    account?.let { clipboard.setText(androidx.compose.ui.text.AnnotatedString(it.password)) }
                    LocalAioStreamsPlatform.configureUrl()?.let { runCatching { uriHandler.openUri(it) } }
                },
            )
        }
    }
}

// Building blocks.

private fun JsonObject.pathBool(vararg path: String): Boolean =
    (atPath(path.toList()) as? JsonPrimitive)?.booleanOrNull == true

private fun rowPadding(isTablet: Boolean) = androidx.compose.foundation.layout.PaddingValues(
    horizontal = if (isTablet) 20.dp else 16.dp,
    vertical = if (isTablet) 16.dp else 14.dp,
)

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    disabledContainerColor = MaterialTheme.colorScheme.surface,
)

@Composable
private fun ConfigSwitch(
    isTablet: Boolean,
    title: StringResource,
    description: StringResource,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    SettingsGroupDivider(isTablet = isTablet)
    SettingsSwitchRow(
        title = stringResource(title),
        description = stringResource(description),
        checked = checked,
        isTablet = isTablet,
        onCheckedChange = onChange,
    )
}

@Composable
private fun Note(isTablet: Boolean, text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(rowPadding(isTablet)),
    )
}

/** A note written for the configure page, with its first link openable. */
@Composable
private fun NoteWithLink(isTablet: Boolean, markdown: String) {
    val uriHandler = LocalUriHandler.current
    val link = firstLink(markdown)
    Column {
        Note(isTablet, plainDescription(markdown))
        if (link != null) {
            TextButton(
                onClick = { runCatching { uriHandler.openUri(link) } },
                modifier = Modifier.padding(start = if (isTablet) 12.dp else 8.dp),
            ) { Text(stringResource(Res.string.aiostreams_config_open_link)) }
        }
    }
}

@Composable
private fun ExpandableHeader(
    isTablet: Boolean,
    title: String,
    description: String?,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    checked: Boolean? = null,
    onCheckedChange: (Boolean) -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpanded)
            .padding(rowPadding(isTablet)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            modifier = Modifier.padding(end = 12.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (!description.isNullOrBlank()) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
        if (checked != null) Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PlainField(
    value: String,
    onChange: (String) -> Unit,
    label: String?,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = label?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = fieldColors(),
    )
}

/**
 * A text setting that edits the draft as it is typed. It keeps its own text, read again when the
 * draft is replaced ([resetKey]), so typing is never interrupted by the round trip.
 */
@Composable
private fun ConfigTextRow(
    isTablet: Boolean,
    title: String?,
    description: String?,
    value: String,
    resetKey: Int,
    secret: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    stateKey: String = title.orEmpty(),
    onChange: (String) -> Unit,
) {
    var text by remember(resetKey, stateKey) { mutableStateOf(value) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(rowPadding(isTablet)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!title.isNullOrBlank()) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        }
        if (!description.isNullOrBlank()) {
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val update: (String) -> Unit = { input ->
            text = input
            onChange(input)
        }
        if (secret) {
            SettingsSecretTextField(value = text, onValueChange = update, label = title.orEmpty(), modifier = Modifier.fillMaxWidth())
        } else {
            PlainField(text, update, title, keyboardType)
        }
    }
}
