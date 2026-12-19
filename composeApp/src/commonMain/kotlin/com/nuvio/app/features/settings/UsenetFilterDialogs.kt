package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.features.usenet.USENET_LANGUAGES
import com.nuvio.app.features.usenet.UsenetCriterion
import com.nuvio.app.features.usenet.UsenetFilterRules
import com.nuvio.app.features.usenet.UsenetIndexerVariable
import com.nuvio.app.features.usenet.UsenetSourceConfiguration
import com.nuvio.app.features.usenet.formatUsenetAddonName
import com.nuvio.app.features.usenet.normalizeUsenetAddonNameFormat
import com.nuvio.app.features.usenet.usenetIndexerPreviewMetadata
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_done
import nuvio.composeapp.generated.resources.action_remove
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.usenet_addon_name_format
import nuvio.composeapp.generated.resources.usenet_addon_name_format_hint
import nuvio.composeapp.generated.resources.usenet_addon_name_insert_variable
import nuvio.composeapp.generated.resources.usenet_addon_name_preview
import nuvio.composeapp.generated.resources.usenet_addon_name_template
import nuvio.composeapp.generated.resources.usenet_audio_languages
import nuvio.composeapp.generated.resources.usenet_custom_addon_name
import nuvio.composeapp.generated.resources.usenet_custom_addon_name_hint
import nuvio.composeapp.generated.resources.usenet_filter_age
import nuvio.composeapp.generated.resources.usenet_filter_audio
import nuvio.composeapp.generated.resources.usenet_filter_channel
import nuvio.composeapp.generated.resources.usenet_filter_configured
import nuvio.composeapp.generated.resources.usenet_filter_encode
import nuvio.composeapp.generated.resources.usenet_filter_excluded
import nuvio.composeapp.generated.resources.usenet_filter_excluded_hint
import nuvio.composeapp.generated.resources.usenet_filter_included
import nuvio.composeapp.generated.resources.usenet_filter_included_hint
import nuvio.composeapp.generated.resources.usenet_filter_indexer
import nuvio.composeapp.generated.resources.usenet_filter_preferred
import nuvio.composeapp.generated.resources.usenet_filter_preferred_hint
import nuvio.composeapp.generated.resources.usenet_filter_quality
import nuvio.composeapp.generated.resources.usenet_filter_required
import nuvio.composeapp.generated.resources.usenet_filter_required_hint
import nuvio.composeapp.generated.resources.usenet_filter_resolution
import nuvio.composeapp.generated.resources.usenet_filter_size
import nuvio.composeapp.generated.resources.usenet_filter_visual
import nuvio.composeapp.generated.resources.usenet_filters
import nuvio.composeapp.generated.resources.usenet_indexer_variable_aggregator
import nuvio.composeapp.generated.resources.usenet_indexer_variable_custom_name
import nuvio.composeapp.generated.resources.usenet_indexer_variable_host
import nuvio.composeapp.generated.resources.usenet_indexer_variable_name
import nuvio.composeapp.generated.resources.usenet_indexer_variable_tagline
import nuvio.composeapp.generated.resources.usenet_indexer_variable_url
import nuvio.composeapp.generated.resources.usenet_indexer_example_tagline
import nuvio.composeapp.generated.resources.usenet_language_dual
import nuvio.composeapp.generated.resources.usenet_language_dubbed
import nuvio.composeapp.generated.resources.usenet_language_multi
import nuvio.composeapp.generated.resources.usenet_language_order
import nuvio.composeapp.generated.resources.usenet_language_original
import nuvio.composeapp.generated.resources.usenet_language_position
import nuvio.composeapp.generated.resources.usenet_languages_excluded_hint
import nuvio.composeapp.generated.resources.usenet_sort_criteria
import nuvio.composeapp.generated.resources.usenet_sort_criteria_hint
import nuvio.composeapp.generated.resources.usenet_sort_indexer
import nuvio.composeapp.generated.resources.usenet_sort_oldest
import nuvio.composeapp.generated.resources.usenet_sort_priority
import nuvio.composeapp.generated.resources.usenet_sort_smallest
import nuvio.composeapp.generated.resources.usenet_subtitle_languages
import nuvio.composeapp.generated.resources.usenet_value_none
import nuvio.composeapp.generated.resources.usenet_value_unknown
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** A value a filter list can hold, as the filter dialogs name it. */
internal data class UsenetFilterOption(val value: String, val title: String)

internal val UsenetCriterion.titleRes: StringResource
    get() = when (this) {
        UsenetCriterion.RESOLUTION -> Res.string.usenet_filter_resolution
        UsenetCriterion.QUALITY -> Res.string.usenet_filter_quality
        UsenetCriterion.ENCODE -> Res.string.usenet_filter_encode
        UsenetCriterion.VISUAL -> Res.string.usenet_filter_visual
        UsenetCriterion.AUDIO -> Res.string.usenet_filter_audio
        UsenetCriterion.CHANNEL -> Res.string.usenet_filter_channel
        UsenetCriterion.AUDIO_LANGUAGE -> Res.string.usenet_audio_languages
        UsenetCriterion.SUBTITLE_LANGUAGE -> Res.string.usenet_subtitle_languages
        UsenetCriterion.INDEXER -> Res.string.usenet_filter_indexer
        UsenetCriterion.SIZE -> Res.string.usenet_filter_size
        UsenetCriterion.AGE -> Res.string.usenet_filter_age
        UsenetCriterion.INDEXER_PRIORITY -> Res.string.usenet_sort_indexer
    }

private val UsenetIndexerVariable.descriptionRes: StringResource
    get() = when (this) {
        UsenetIndexerVariable.CUSTOM_NAME -> Res.string.usenet_indexer_variable_custom_name
        UsenetIndexerVariable.NAME -> Res.string.usenet_indexer_variable_name
        UsenetIndexerVariable.AGGREGATOR -> Res.string.usenet_indexer_variable_aggregator
        UsenetIndexerVariable.HOST -> Res.string.usenet_indexer_variable_host
        UsenetIndexerVariable.URL -> Res.string.usenet_indexer_variable_url
        UsenetIndexerVariable.TAGLINE -> Res.string.usenet_indexer_variable_tagline
    }

/** The values [key]'s lists can hold: its choices, the indexers, or the languages. */
@Composable
private fun filterOptions(key: UsenetCriterion, config: UsenetSourceConfiguration): List<UsenetFilterOption> {
    val unknown = stringResource(Res.string.usenet_value_unknown)
    if (key == UsenetCriterion.INDEXER) return config.indexers.map { UsenetFilterOption(it.id, it.name) }
    if (!key.language) return key.choices.map { UsenetFilterOption(it, if (it == "Unknown") unknown else it) }
    val special = listOf(
        UsenetFilterOption("dual", stringResource(Res.string.usenet_language_dual)),
        UsenetFilterOption("dubbed", stringResource(Res.string.usenet_language_dubbed)),
        UsenetFilterOption("multi", stringResource(Res.string.usenet_language_multi)),
        UsenetFilterOption("original", stringResource(Res.string.usenet_language_original)),
        UsenetFilterOption("unknown", unknown),
    )
    return special + remember { USENET_LANGUAGES.map { UsenetFilterOption(it.code, it.name) }.sortedBy { it.title } }
}

private enum class FilterField(val title: StringResource, val hint: StringResource) {
    REQUIRED(Res.string.usenet_filter_required, Res.string.usenet_filter_required_hint),
    EXCLUDED(Res.string.usenet_filter_excluded, Res.string.usenet_filter_excluded_hint),
    INCLUDED(Res.string.usenet_filter_included, Res.string.usenet_filter_included_hint),
    PREFERRED(Res.string.usenet_filter_preferred, Res.string.usenet_filter_preferred_hint);

    fun values(rules: UsenetFilterRules) = when (this) {
        REQUIRED -> rules.required
        EXCLUDED -> rules.excluded
        INCLUDED -> rules.included
        PREFERRED -> rules.preferred
    }

    fun update(rules: UsenetFilterRules, values: List<String>) = when (this) {
        REQUIRED -> rules.copy(required = values)
        EXCLUDED -> rules.copy(excluded = values)
        INCLUDED -> rules.copy(included = values)
        PREFERRED -> rules.copy(preferred = values)
    }
}

/** A row of a dialog that opens another: its [title] and current [value]. */
@Composable
private fun DialogRow(title: String, value: String?, enabled: Boolean = true, onClick: () -> Unit) {
    DialogOption(text = title, description = value, selected = false, enabled = enabled, role = Role.Button, onClick = onClick)
}

/** The categories filters apply to; each opens its Required, Excluded, Included and Preferred lists. */
@Composable
internal fun UsenetFiltersDialog(
    config: UsenetSourceConfiguration,
    onSources: ((UsenetSourceConfiguration) -> UsenetSourceConfiguration) -> Unit,
    onDismiss: () -> Unit,
) {
    var category by remember { mutableStateOf<UsenetCriterion?>(null) }
    category?.let { key ->
        FilterCategoryDialog(key, filterOptions(key, config), config.rules(key),
            onUpdate = { rules -> onSources { it.withRules(key, rules) } }, onDismiss = { category = null })
        return
    }
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.usenet_filters)) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(UsenetCriterion.entries.filter { it.categorical }) { item ->
                val rules = config.rules(item)
                val count = listOf(rules.required, rules.excluded, rules.included, rules.preferred).count { it.isNotEmpty() }
                DialogRow(
                    title = stringResource(item.titleRes),
                    value = if (count == 0) null else stringResource(Res.string.usenet_filter_configured, count),
                    enabled = item != UsenetCriterion.INDEXER || config.indexers.isNotEmpty(),
                    onClick = { category = item },
                )
            }
        }
        DialogButtons { DialogButton(text = stringResource(Res.string.action_done), onClick = onDismiss) }
    }
}

@Composable
private fun FilterCategoryDialog(
    key: UsenetCriterion,
    options: List<UsenetFilterOption>,
    rules: UsenetFilterRules,
    onUpdate: (UsenetFilterRules) -> Unit,
    onDismiss: () -> Unit,
) {
    val names = options.associate { it.value to it.title }
    var editing by remember { mutableStateOf<FilterField?>(null) }
    var ordering by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<String?>(null) }
    fun hint(field: FilterField) =
        if (key.language && field == FilterField.EXCLUDED) Res.string.usenet_languages_excluded_hint else field.hint
    val field = editing
    val item = moving
    when {
        field != null -> MultiChoiceDialog(
            title = stringResource(field.title),
            hint = stringResource(hint(field)),
            options = options,
            selected = field.values(rules),
            onDone = { onUpdate(field.update(rules, it)); editing = null },
            onDismiss = { editing = null },
        )
        item != null -> PositionDialog(names[item] ?: item, rules.preferred.map { names[it] ?: it },
            rules.preferred.indexOf(item)) { position ->
            val reordered = move(rules.preferred, item, position)
            onUpdate(rules.copy(preferred = reordered))
            moving = null
            ordering = reordered.isNotEmpty()
        }
        ordering -> SettingsChoiceDialog(
            title = stringResource(Res.string.usenet_language_order),
            options = rules.preferred,
            selected = "",
            label = { code -> "${rules.preferred.indexOf(code) + 1}. ${names[code] ?: code}" },
            onSelect = { moving = it },
            onDismiss = { ordering = false },
        )
        else -> DialogSurface(onDismissRequest = onDismiss, title = stringResource(key.titleRes)) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(FilterField.entries) { entry ->
                    val values = entry.values(rules)
                    DialogOption(
                        text = stringResource(entry.title),
                        description = stringResource(hint(entry)) + "\n" +
                            values.joinToString(", ") { names[it] ?: it }.ifEmpty { stringResource(Res.string.usenet_value_none) },
                        selected = false,
                        role = Role.Button,
                        onClick = { editing = entry },
                    )
                }
                item {
                    DialogRow(stringResource(Res.string.usenet_language_order), null, enabled = rules.preferred.isNotEmpty()) {
                        ordering = true
                    }
                }
            }
            DialogButtons { DialogButton(text = stringResource(Res.string.action_done), onClick = onDismiss) }
        }
    }
}

/** Picks values, in the order they were picked: that is a Preferred list's order. */
@Composable
private fun <T> MultiChoiceDialog(
    title: String,
    hint: String?,
    options: List<T>,
    selected: List<String>,
    onDone: (List<String>) -> Unit,
    onDismiss: () -> Unit,
    value: (T) -> String,
    label: @Composable (T) -> String,
) {
    var chosen by remember { mutableStateOf(selected) }
    DialogSurface(onDismissRequest = onDismiss, title = title, message = hint) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options) { option ->
                val key = value(option)
                val index = chosen.indexOf(key)
                DialogOption(
                    text = label(option),
                    description = if (index >= 0) "#${index + 1}" else null,
                    selected = index >= 0,
                    role = Role.Checkbox,
                    onClick = { chosen = if (index >= 0) chosen - key else chosen + key },
                )
            }
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(text = stringResource(Res.string.action_done), style = DialogButtonStyle.Primary,
                onClick = { onDone(chosen) },
                onClick = { onDone(chosen) }    dismissesDialog = true,
                onClick = { onDone(chosen) })
        }
    }
}

@Composable
private fun MultiChoiceDialog(
    title: String,
    hint: String?,
    options: List<UsenetFilterOption>,
    selected: List<String>,
    onDone: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) = MultiChoiceDialog(title, hint, options, selected, onDone, onDismiss, value = { it.value }, label = { it.title })

private fun <T> move(values: List<T>, item: T, position: Int): List<T> = values.toMutableList().apply {
    remove(item)
    if (position >= 0) add(position.coerceAtMost(size), item)
}

/** Moves [name] to a place among [labels], or off the list. */
@Composable
private fun PositionDialog(name: String, labels: List<String>, current: Int, onMove: (Int) -> Unit) {
    val remove = stringResource(Res.string.action_remove)
    SettingsChoiceDialog(
        title = stringResource(Res.string.usenet_language_position, name),
        options = labels.indices.toList() + -1,
        selected = current,
        label = { index -> if (index < 0) remove else "${index + 1}. ${labels[index]}" },
        onSelect = onMove,
        onDismiss = { onMove(current) },
    )
}

/** The order releases are compared in: the first criterion wins, each next one breaks ties. */
@Composable
internal fun UsenetSortPriorityDialog(
    config: UsenetSourceConfiguration,
    onSources: ((UsenetSourceConfiguration) -> UsenetSourceConfiguration) -> Unit,
    onDismiss: () -> Unit,
) {
    val order = config.effectivePriority
    var choosing by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<UsenetCriterion?>(null) }
    val key = moving
    when {
        choosing -> MultiChoiceDialog(
            title = stringResource(Res.string.usenet_sort_criteria),
            hint = stringResource(Res.string.usenet_sort_criteria_hint),
            options = UsenetCriterion.entries.filter { !it.categorical || config.rules(it).preferred.isNotEmpty() || it in order },
            selected = order.map { it.name },
            onDone = { names ->
                onSources { it.copy(sortPriority = names.map(UsenetCriterion::valueOf)) }
                choosing = false
            },
            onDismiss = { choosing = false },
            value = { it.name },
            label = { stringResource(it.titleRes) },
        )
        key != null -> {
            val labels = order.map { stringResource(it.titleRes) }
            PositionDialog(stringResource(key.titleRes), labels, order.indexOf(key)) { position ->
                onSources { it.copy(sortPriority = move(order, key, position)) }
                moving = null
            }
        }
        else -> DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.usenet_sort_priority)) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    DialogRow(stringResource(Res.string.usenet_sort_criteria), stringResource(Res.string.usenet_sort_criteria_hint)) {
                        choosing = true
                    }
                }
                items(order) { item ->
                    DialogRow("${order.indexOf(item) + 1}. ${stringResource(item.titleRes)}", null) { moving = item }
                }
                if (UsenetCriterion.SIZE in order) item {
                    DialogOption(text = stringResource(Res.string.usenet_sort_smallest), selected = config.smallestFirst,
                        role = Role.Checkbox, onClick = { onSources { it.copy(smallestFirst = !it.smallestFirst) } })
                }
                if (UsenetCriterion.AGE in order) item {
                    DialogOption(text = stringResource(Res.string.usenet_sort_oldest), selected = config.oldestFirst,
                        role = Role.Checkbox, onClick = { onSources { it.copy(oldestFirst = !it.oldestFirst) } })
                }
            }
            DialogButtons { DialogButton(text = stringResource(Res.string.action_done), onClick = onDismiss) }
        }
    }
}

/** The one name Usenet's results show under; blank groups them by their labels. */
@Composable
internal fun UsenetCustomAddonNameDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable(current) { mutableStateOf(current) }
    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.usenet_custom_addon_name),
        message = stringResource(Res.string.usenet_custom_addon_name_hint),
    ) {
        OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(text = stringResource(Res.string.action_save), style = DialogButtonStyle.Primary,
                onClick = { onSave(name.trim()); onDismiss() },
                onClick = { onSave(name.trim()); onDismiss() }    dismissesDialog = true,
                onClick = { onSave(name.trim()); onDismiss() })
        }
    }
}

/** Edits the result label format, with its variables to insert and an example of what it shows. */
@Composable
internal fun UsenetAddonNameFormatDialog(
    format: String,
    exampleCustomName: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by rememberSaveable(format) { mutableStateOf(format) }
    var choosingVariable by remember { mutableStateOf(false) }
    if (choosingVariable) {
        val variables = UsenetIndexerVariable.entries.associateBy { it.token }
        SettingsChoiceDialog(
            title = stringResource(Res.string.usenet_addon_name_insert_variable),
            options = variables.keys.toList(),
            selected = "",
            label = { it },
            description = { token -> variables[token]?.let { stringResource(it.descriptionRes) } },
            onSelect = { token ->
                draft = "${draft.trimEnd()} $token".trimStart()
                choosingVariable = false
            },
            onDismiss = { choosingVariable = false },
        )
        return
    }
    val example = usenetIndexerPreviewMetadata(stringResource(Res.string.usenet_indexer_example_tagline))
    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.usenet_addon_name_format),
        message = stringResource(Res.string.usenet_addon_name_format_hint),
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            label = { Text(stringResource(Res.string.usenet_addon_name_template)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(Res.string.usenet_addon_name_preview, formatUsenetAddonName(draft, exampleCustomName, example)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        DialogButtons {
            DialogButton(text = stringResource(Res.string.usenet_addon_name_insert_variable), onClick = { choosingVariable = true })
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(text = stringResource(Res.string.action_save), style = DialogButtonStyle.Primary,
                onClick = { onSave(normalizeUsenetAddonNameFormat(draft)); onDismiss() },
                onClick = { onSave(normalizeUsenetAddonNameFormat(draft)); onDismiss() }    dismissesDialog = true,
                onClick = { onSave(normalizeUsenetAddonNameFormat(draft)); onDismiss() })
        }
    }
}
