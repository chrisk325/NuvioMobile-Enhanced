package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.updater.AppUpdaterPlatform
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_advanced_optimize
import nuvio.composeapp.generated.resources.settings_advanced_optimize_description
import nuvio.composeapp.generated.resources.settings_advanced_optimize_done
import nuvio.composeapp.generated.resources.settings_advanced_optimize_failed
import nuvio.composeapp.generated.resources.settings_advanced_optimize_working
import nuvio.composeapp.generated.resources.settings_advanced_section_performance
import nuvio.composeapp.generated.resources.updates_message_allow_installs
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** Has Android compile all of the app, for installs that did not come from the app's own updater. */
@Composable
internal fun OptimizeInstallSection(isTablet: Boolean) {
    val scope = rememberCoroutineScope()
    var optimized by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { optimized = AppUpdaterPlatform.isInstallOptimized() }
    SettingsSection(
        title = stringResource(Res.string.settings_advanced_section_performance),
        isTablet = isTablet,
    ) {
        SettingsGroup(isTablet = isTablet) {
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_advanced_optimize),
                description = stringResource(
                    when {
                        working -> Res.string.settings_advanced_optimize_working
                        optimized -> Res.string.settings_advanced_optimize_done
                        else -> Res.string.settings_advanced_optimize_description
                    },
                ),
                enabled = !working,
                isTablet = isTablet,
                onClick = {
                    scope.launch {
                        if (!AppUpdaterPlatform.canRequestPackageInstalls()) {
                            NuvioToastController.show(getString(Res.string.updates_message_allow_installs))
                            AppUpdaterPlatform.openUnknownSourcesSettings()
                            return@launch
                        }
                        working = true
                        AppUpdaterPlatform.optimizeInstall().onFailure {
                            NuvioToastController.show(getString(Res.string.settings_advanced_optimize_failed))
                        }
                        working = false
                    }
                },
            )
        }
    }
}
