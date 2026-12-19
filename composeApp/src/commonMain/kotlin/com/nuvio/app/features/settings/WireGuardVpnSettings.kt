package com.nuvio.app.features.settings

import com.nuvio.app.core.ui.closeThen
import com.nuvio.app.core.ui.LocalNuvioDialogMotion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.vpn.VpnStats
import com.nuvio.app.features.vpn.VpnStatus
import com.nuvio.app.features.vpn.WireGuardConfigText
import com.nuvio.app.features.vpn.WireGuardSaveResult
import com.nuvio.app.features.vpn.WireGuardVpn
import com.nuvio.app.features.vpn.WireGuardVpnUiState
import kotlin.time.Clock
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The app's own WireGuard tunnel, like the AIOStreams apps' VPN setting: a `.conf` file from a
 * VPN service, and a switch. Shown only in builds that can run it (Android, full build).
 */
@Composable
internal fun WireGuardVpnSettingsSection(
    isTablet: Boolean,
    leadingSpace: Boolean = false,
) {
    val state by WireGuardVpn.state.collectAsStateWithLifecycle()
    if (!state.supported) return
    var editing by remember { mutableStateOf(false) }

    LaunchedEffect(state.status) {
        while (state.status == VpnStatus.CONNECTED) {
            WireGuardVpn.refreshStats()
            delay(2_000)
        }
    }

    Column {
        if (leadingSpace) Spacer(modifier = Modifier.height(NuvioTokens.Space.s16))
        SettingsSection(title = stringResource(Res.string.settings_vpn_title), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_vpn_enable),
                    description = vpnStatusText(state),
                    checked = state.enabled,
                    enabled = state.summary != null,
                    isTablet = isTablet,
                    onCheckedChange = WireGuardVpn::setEnabled,
                )
                when {
                    state.enabled && state.status == VpnStatus.NEEDS_PERMISSION -> {
                        SettingsGroupDivider(isTablet = isTablet)
                        SettingsNavigationRow(
                            title = stringResource(Res.string.settings_vpn_allow),
                            description = stringResource(Res.string.settings_vpn_allow_description),
                            isTablet = isTablet,
                            onClick = WireGuardVpn::requestPermission,
                        )
                    }
                    state.enabled && state.status == VpnStatus.FAILED -> {
                        SettingsGroupDivider(isTablet = isTablet)
                        SettingsNavigationRow(
                            title = stringResource(Res.string.settings_vpn_retry),
                            description = null,
                            isTablet = isTablet,
                            onClick = WireGuardVpn::retry,
                        )
                    }
                }
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_vpn_file),
                    description = state.summary?.let { stringResource(Res.string.settings_vpn_file_saved, it.endpoint) }
                        ?: stringResource(Res.string.settings_vpn_file_missing),
                    isTablet = isTablet,
                    onClick = { editing = true },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_vpn_bypass_lan),
                    description = stringResource(Res.string.settings_vpn_bypass_lan_description),
                    checked = state.bypassLocalNetwork,
                    isTablet = isTablet,
                    onCheckedChange = WireGuardVpn::setBypassLocalNetwork,
                )
            }
        }
    }

    if (editing) {
        WireGuardConfigDialog(
            hasSavedFile = state.summary != null,
            onDismiss = { editing = false },
        )
    }
}

@Composable
private fun vpnStatusText(state: WireGuardVpnUiState): String {
    val status = when {
        state.summary == null -> stringResource(Res.string.settings_vpn_status_no_file)
        !state.enabled -> stringResource(Res.string.settings_vpn_status_off)
        else -> when (state.status) {
            VpnStatus.OFF, VpnStatus.CONNECTING -> stringResource(Res.string.settings_vpn_status_connecting)
            VpnStatus.NEEDS_PERMISSION -> stringResource(Res.string.settings_vpn_status_permission)
            VpnStatus.CONNECTED -> stringResource(Res.string.settings_vpn_status_connected)
            VpnStatus.FAILED -> stringResource(
                Res.string.settings_vpn_status_failed,
                when (state.failure) {
                    "lost" -> stringResource(Res.string.settings_vpn_failure_lost)
                    null -> "?"
                    else -> state.failure
                },
            )
        }
    }
    val stats = state.stats?.takeIf { state.status == VpnStatus.CONNECTED }?.let { vpnStatsText(it) }
    return if (stats == null) status else "$status\n$stats"
}

@Composable
private fun vpnStatsText(stats: VpnStats): String {
    val down = formatVpnBytes(stats.receivedBytes)
    val up = formatVpnBytes(stats.sentBytes)
    val handshake = stats.lastHandshakeEpochMs ?: return stringResource(Res.string.settings_vpn_stats_no_handshake, down, up)
    val seconds = ((Clock.System.now().toEpochMilliseconds() - handshake) / 1000L).coerceAtLeast(0L)
    val ago = if (seconds < 120) "${seconds}s" else "${seconds / 60}m"
    return stringResource(Res.string.settings_vpn_stats, ago, down, up)
}

private fun formatVpnBytes(bytes: Long): String {
    val kib = 1024.0
    val mib = kib * 1024.0
    val gib = mib * 1024.0
    fun oneDecimal(value: Double) = (kotlin.math.round(value * 10.0) / 10.0).toString()
    return when {
        bytes >= gib -> "${oneDecimal(bytes / gib)} GB"
        bytes >= mib -> "${oneDecimal(bytes / mib)} MB"
        else -> "${oneDecimal(bytes / kib)} KB"
    }
}

@Composable
private fun WireGuardConfigDialog(
    hasSavedFile: Boolean,
    onDismiss: () -> Unit,
) {
    // The saved file holds a private key, so it is never shown again: replacing it means a new paste.
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val importFailed = stringResource(Res.string.settings_vpn_dialog_import_failed)
    val problems = WireGuardConfigText.Problem.entries.associateWith { problemText(it) }
    val refusedTemplate = stringResource(Res.string.settings_vpn_problem_refused, "%s")
    val fileLauncher = rememberSettingsConfigFileLauncher(
        onSaved = {},
        onSaveFailed = {},
        onLoaded = { content ->
            text = content.take(WireGuardConfigText.MAX_LENGTH + 1)
            error = null
        },
        onLoadFailed = { error = importFailed },
    )

    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.settings_vpn_file),
    ) {
        Text(
            text = stringResource(Res.string.settings_vpn_dialog_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.nuvio.colors.textMuted,
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                error = null
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(Res.string.settings_vpn_dialog_field)) },
            placeholder = { Text("[Interface]\nPrivateKey = …\nAddress = …\n\n[Peer]\n…") },
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            minLines = 6,
            maxLines = 10,
            isError = error != null,
        )
        error?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(onClick = fileLauncher::pick) {
                Text(stringResource(Res.string.settings_vpn_dialog_import))
            }
            if (hasSavedFile) {
                TextButton(onClick = {
                    WireGuardVpn.removeConfig()
                    onDismiss()
                }) {
                    Text(
                        text = stringResource(Res.string.settings_vpn_dialog_remove),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        val dialogMotion = LocalNuvioDialogMotion.current
        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.action_cancel),
                onClick = onDismiss,
            )
            DialogButton(
                text = stringResource(Res.string.action_save),
                enabled = text.isNotBlank(),
                onClick = {
                    when (val result = WireGuardVpn.saveConfig(text)) {
                        WireGuardSaveResult.Saved -> dialogMotion.closeThen(onDismiss)
                        is WireGuardSaveResult.Invalid -> error = problems.getValue(result.problem)
                        is WireGuardSaveResult.Refused -> error = refusedTemplate.replace("%s", result.reason)
                    }
                },
                style = DialogButtonStyle.Primary,
            )
        }
    }
}

@Composable
private fun problemText(problem: WireGuardConfigText.Problem): String = stringResource(
    when (problem) {
        WireGuardConfigText.Problem.EMPTY -> Res.string.settings_vpn_problem_empty
        WireGuardConfigText.Problem.TOO_LONG -> Res.string.settings_vpn_problem_too_long
        WireGuardConfigText.Problem.NO_INTERFACE -> Res.string.settings_vpn_problem_no_interface
        WireGuardConfigText.Problem.NO_PRIVATE_KEY -> Res.string.settings_vpn_problem_no_private_key
        WireGuardConfigText.Problem.NO_ADDRESS -> Res.string.settings_vpn_problem_no_address
        WireGuardConfigText.Problem.NO_PEER -> Res.string.settings_vpn_problem_no_peer
        WireGuardConfigText.Problem.NO_PUBLIC_KEY -> Res.string.settings_vpn_problem_no_public_key
        WireGuardConfigText.Problem.NO_ENDPOINT -> Res.string.settings_vpn_problem_no_endpoint
        WireGuardConfigText.Problem.NO_ALLOWED_IPS -> Res.string.settings_vpn_problem_no_allowed_ips
    },
)
