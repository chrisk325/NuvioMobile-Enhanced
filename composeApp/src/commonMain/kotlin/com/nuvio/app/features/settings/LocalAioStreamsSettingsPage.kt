package com.nuvio.app.features.settings

import com.nuvio.app.core.ui.rememberNuvioDialogMotion
import com.nuvio.app.core.ui.rememberOverlayGlassBackdrop
import com.nuvio.app.core.ui.nuvioOverlayGlass
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.localaiostreams.LocalAioStreamsAccount
import com.nuvio.app.features.localaiostreams.LocalAioStreamsConfigRepository
import com.nuvio.app.features.localaiostreams.LocalAioStreamsPlatform
import com.nuvio.app.features.localaiostreams.LocalAioStreamsState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.local_aiostreams_account_section
import nuvio.composeapp.generated.resources.local_aiostreams_cancel
import nuvio.composeapp.generated.resources.local_aiostreams_configure_description
import nuvio.composeapp.generated.resources.local_aiostreams_configure_title
import nuvio.composeapp.generated.resources.local_aiostreams_config_description
import nuvio.composeapp.generated.resources.local_aiostreams_config_title
import nuvio.composeapp.generated.resources.local_aiostreams_copy_description
import nuvio.composeapp.generated.resources.local_aiostreams_dashboard_description
import nuvio.composeapp.generated.resources.local_aiostreams_dashboard_title
import nuvio.composeapp.generated.resources.local_aiostreams_network_description
import nuvio.composeapp.generated.resources.local_aiostreams_network_title
import nuvio.composeapp.generated.resources.local_aiostreams_status_running_network
import nuvio.composeapp.generated.resources.local_aiostreams_enable_description
import nuvio.composeapp.generated.resources.local_aiostreams_enable_title
import nuvio.composeapp.generated.resources.local_aiostreams_log_section
import nuvio.composeapp.generated.resources.local_aiostreams_password_title
import nuvio.composeapp.generated.resources.local_aiostreams_refresh_description
import nuvio.composeapp.generated.resources.local_aiostreams_refresh_title
import nuvio.composeapp.generated.resources.local_aiostreams_reset_action
import nuvio.composeapp.generated.resources.local_aiostreams_reset_confirm
import nuvio.composeapp.generated.resources.local_aiostreams_reset_description
import nuvio.composeapp.generated.resources.local_aiostreams_reset_title
import nuvio.composeapp.generated.resources.local_aiostreams_section
import nuvio.composeapp.generated.resources.local_aiostreams_status_failed
import nuvio.composeapp.generated.resources.local_aiostreams_status_running
import nuvio.composeapp.generated.resources.local_aiostreams_status_stopped
import nuvio.composeapp.generated.resources.local_aiostreams_status_title
import nuvio.composeapp.generated.resources.local_aiostreams_status_unavailable
import nuvio.composeapp.generated.resources.local_aiostreams_uuid_title
import org.jetbrains.compose.resources.stringResource

/** Settings → Integrations → AIOStreams (On device). */
internal fun LazyListScope.localAioStreamsSettingsContent(isTablet: Boolean, onConfigureClick: () -> Unit = {}) {
    item { LocalAioStreamsSettingsBody(isTablet, onConfigureClick) }
}

@Composable
private fun LocalAioStreamsSettingsBody(isTablet: Boolean, onConfigureClick: () -> Unit) {
    val state by LocalAioStreamsPlatform.state.collectAsStateWithLifecycle()
    val enabled by LocalAioStreamsPlatform.enabled.collectAsStateWithLifecycle()
    val account by LocalAioStreamsPlatform.account.collectAsStateWithLifecycle()
    val log by LocalAioStreamsPlatform.log.collectAsStateWithLifecycle()
    val allowNetwork by LocalAioStreamsPlatform.allowNetwork.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    var showReset by remember { mutableStateOf(false) }
    val available = state !is LocalAioStreamsState.Unavailable
    val running = state is LocalAioStreamsState.Running

    val status = when (val current = state) {
        LocalAioStreamsState.Unavailable -> stringResource(Res.string.local_aiostreams_status_unavailable)
        LocalAioStreamsState.Stopped -> stringResource(Res.string.local_aiostreams_status_stopped)
        is LocalAioStreamsState.Starting -> current.step
        is LocalAioStreamsState.Running -> current.networkAddress?.let {
            stringResource(Res.string.local_aiostreams_status_running_network, it, current.port)
        } ?: stringResource(Res.string.local_aiostreams_status_running, current.port)
        is LocalAioStreamsState.Failed -> stringResource(Res.string.local_aiostreams_status_failed, current.message)
    }

    Column {
        SettingsSection(title = stringResource(Res.string.local_aiostreams_section), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.local_aiostreams_enable_title),
                    description = stringResource(Res.string.local_aiostreams_enable_description),
                    checked = enabled,
                    enabled = available,
                    isTablet = isTablet,
                    onCheckedChange = { LocalAioStreamsPlatform.setEnabled(it) },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.local_aiostreams_network_title),
                    description = stringResource(Res.string.local_aiostreams_network_description),
                    checked = allowNetwork,
                    enabled = available,
                    isTablet = isTablet,
                    onCheckedChange = { LocalAioStreamsPlatform.setAllowNetwork(it) },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = stringResource(Res.string.local_aiostreams_status_title),
                    description = status,
                    enabled = available && enabled,
                    isTablet = isTablet,
                    onClick = { LocalAioStreamsPlatform.restart() },
                )
            }
        }
        account?.let { current ->
            SettingsSection(title = stringResource(Res.string.local_aiostreams_account_section), isTablet = isTablet) {
                SettingsGroup(isTablet = isTablet) {
                    SettingsNavigationRow(
                        title = stringResource(Res.string.local_aiostreams_uuid_title),
                        description = stringResource(Res.string.local_aiostreams_copy_description, current.uuid),
                        isTablet = isTablet,
                        onClick = { clipboard.setText(AnnotatedString(current.uuid)) },
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        title = stringResource(Res.string.local_aiostreams_password_title),
                        description = stringResource(Res.string.local_aiostreams_copy_description, current.password),
                        isTablet = isTablet,
                        onClick = { clipboard.setText(AnnotatedString(current.password)) },
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        title = stringResource(Res.string.local_aiostreams_config_title),
                        description = stringResource(Res.string.local_aiostreams_config_description),
                        enabled = running,
                        isTablet = isTablet,
                        onClick = onConfigureClick,
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        title = stringResource(Res.string.local_aiostreams_configure_title),
                        description = stringResource(Res.string.local_aiostreams_configure_description),
                        enabled = running,
                        isTablet = isTablet,
                        onClick = {
                            clipboard.setText(AnnotatedString(current.password))
                            LocalAioStreamsPlatform.configureUrl()?.let { runCatching { uriHandler.openUri(it) } }
                        },
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        title = stringResource(Res.string.local_aiostreams_dashboard_title),
                        description = stringResource(
                            Res.string.local_aiostreams_dashboard_description,
                            LocalAioStreamsAccount.ADMIN_USER,
                        ),
                        enabled = running,
                        isTablet = isTablet,
                        onClick = {
                            clipboard.setText(AnnotatedString(current.password))
                            LocalAioStreamsPlatform.dashboardUrl()?.let { runCatching { uriHandler.openUri(it) } }
                        },
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        title = stringResource(Res.string.local_aiostreams_refresh_title),
                        description = stringResource(Res.string.local_aiostreams_refresh_description),
                        enabled = running,
                        isTablet = isTablet,
                        onClick = { LocalAioStreamsPlatform.refreshAddon() },
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        title = stringResource(Res.string.local_aiostreams_reset_title),
                        description = stringResource(Res.string.local_aiostreams_reset_description),
                        enabled = running,
                        isTablet = isTablet,
                        onClick = { showReset = true },
                    )
                }
            }
        }
        if (log.isNotEmpty()) {
            SettingsSection(title = stringResource(Res.string.local_aiostreams_log_section), isTablet = isTablet) {
                SettingsGroup(isTablet = isTablet) {
                    Text(
                        text = log.takeLast(40).joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }

    if (showReset) {
        val glassBackdrop = rememberOverlayGlassBackdrop()
        val motion = rememberNuvioDialogMotion(onDismissRequest = { showReset = false })
        AlertDialog(
            modifier = motion.modifier.nuvioOverlayGlass(glassBackdrop, AlertDialogDefaults.shape, AlertDialogDefaults.containerColor),
            containerColor = if (glassBackdrop != null) Color.Transparent else AlertDialogDefaults.containerColor,
            onDismissRequest = motion.onDismissRequest,
            title = { Text(stringResource(Res.string.local_aiostreams_reset_title)) },
            text = { Text(stringResource(Res.string.local_aiostreams_reset_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    motion.dismissThen {
                        showReset = false
                        LocalAioStreamsPlatform.resetConfiguration()
                        LocalAioStreamsConfigRepository.reset()
                    }
                }) { Text(stringResource(Res.string.local_aiostreams_reset_action)) }
            },
            dismissButton = {
                TextButton(onClick = motion.onDismissRequest) {
                    Text(stringResource(Res.string.local_aiostreams_cancel))
                }
            },
        )
    }
}
