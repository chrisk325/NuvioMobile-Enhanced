package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.network.LastPlayedStreamRepository
import com.nuvio.app.core.network.NetworkTestsRepository
import com.nuvio.app.core.network.SpeedTestPhase
import com.nuvio.app.core.network.StreamTestPhase
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_network_tests_average_bitrate
import nuvio.composeapp.generated.resources.settings_network_tests_download
import nuvio.composeapp.generated.resources.settings_network_tests_failed
import nuvio.composeapp.generated.resources.settings_network_tests_latency
import nuvio.composeapp.generated.resources.settings_network_tests_mbps
import nuvio.composeapp.generated.resources.settings_network_tests_ms
import nuvio.composeapp.generated.resources.settings_network_tests_powered_by_fast
import nuvio.composeapp.generated.resources.settings_network_tests_results
import nuvio.composeapp.generated.resources.settings_network_tests_run_speed_test
import nuvio.composeapp.generated.resources.settings_network_tests_run_speed_test_description
import nuvio.composeapp.generated.resources.settings_network_tests_run_stream_test
import nuvio.composeapp.generated.resources.settings_network_tests_section
import nuvio.composeapp.generated.resources.settings_network_tests_stream_failed
import nuvio.composeapp.generated.resources.settings_network_tests_stream_none
import nuvio.composeapp.generated.resources.settings_network_tests_stream_results
import nuvio.composeapp.generated.resources.settings_network_tests_stream_server
import nuvio.composeapp.generated.resources.settings_network_tests_stream_speed
import nuvio.composeapp.generated.resources.settings_network_tests_testing_download
import nuvio.composeapp.generated.resources.settings_network_tests_testing_latency
import nuvio.composeapp.generated.resources.settings_network_tests_testing_stream
import nuvio.composeapp.generated.resources.settings_network_tests_unknown
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToLong

/**
 * Network tests in Advanced settings: a fast.com speed test and one for the last played stream.
 * One list item holds the result sections too, so they appear without leaving an empty gap.
 */
internal fun LazyListScope.networkTestsSettingsContent(isTablet: Boolean) {
    item(key = "network_tests") {
        val speedTest by NetworkTestsRepository.speedTest.collectAsStateWithLifecycle()
        val streamTest by NetworkTestsRepository.streamTest.collectAsStateWithLifecycle()
        val lastStream by remember {
            LastPlayedStreamRepository.ensureLoaded()
            LastPlayedStreamRepository.stream
        }.collectAsStateWithLifecycle()

        Column(
            verticalArrangement = Arrangement.spacedBy(
                if (isTablet) 18.dp else MaterialTheme.nuvio.spacing.listGap,
            ),
        ) {
            SettingsSection(
                title = stringResource(Res.string.settings_network_tests_section),
                isTablet = isTablet,
            ) {
                SettingsGroup(isTablet = isTablet) {
                    SettingsNavigationRow(
                        title = stringResource(Res.string.settings_network_tests_run_speed_test),
                        description = stringResource(
                            when (speedTest.phase) {
                                SpeedTestPhase.TestingLatency -> Res.string.settings_network_tests_testing_latency
                                SpeedTestPhase.TestingDownload -> Res.string.settings_network_tests_testing_download
                                else -> Res.string.settings_network_tests_run_speed_test_description
                            },
                        ),
                        enabled = !speedTest.isRunning,
                        isTablet = isTablet,
                        trailingContent = {
                            if (speedTest.isRunning) TestProgressIndicator()
                        },
                        onClick = NetworkTestsRepository::runSpeedTest,
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                    val stream = lastStream
                    val testingHost = streamTest.host
                    SettingsNavigationRow(
                        title = stringResource(Res.string.settings_network_tests_run_stream_test),
                        description = when {
                            streamTest.isRunning && testingHost != null ->
                                stringResource(Res.string.settings_network_tests_testing_stream, testingHost)
                            stream != null -> stringResource(Res.string.settings_network_tests_stream_server, stream.host)
                            else -> stringResource(Res.string.settings_network_tests_stream_none)
                        },
                        enabled = stream != null && !streamTest.isRunning,
                        isTablet = isTablet,
                        trailingContent = {
                            if (streamTest.isRunning) TestProgressIndicator()
                        },
                        onClick = { stream?.let(NetworkTestsRepository::runStreamTest) },
                    )
                }
            }

            if (speedTest.phase != SpeedTestPhase.Idle) {
                SettingsSection(
                    title = stringResource(Res.string.settings_network_tests_results),
                    isTablet = isTablet,
                ) {
                    SettingsGroup(isTablet = isTablet) {
                        NetworkTestResultRow(
                            icon = Icons.Rounded.Timer,
                            label = stringResource(Res.string.settings_network_tests_latency),
                            value = speedTest.latencyMs?.let {
                                stringResource(Res.string.settings_network_tests_ms, it.toString())
                            },
                            loading = speedTest.phase == SpeedTestPhase.TestingLatency,
                            isTablet = isTablet,
                        )
                        SettingsGroupDivider(isTablet = isTablet)
                        NetworkTestResultRow(
                            icon = Icons.Rounded.Speed,
                            label = stringResource(Res.string.settings_network_tests_download),
                            value = speedTest.downloadMbps?.let { mbpsText(it) },
                            loading = speedTest.isRunning,
                            isTablet = isTablet,
                        )
                        if (speedTest.phase == SpeedTestPhase.Error) {
                            NetworkTestNote(
                                text = stringResource(Res.string.settings_network_tests_failed),
                                isError = true,
                                isTablet = isTablet,
                            )
                        }
                        NetworkTestNote(
                            text = stringResource(Res.string.settings_network_tests_powered_by_fast),
                            alignEnd = true,
                            isTablet = isTablet,
                        )
                    }
                }
            }

            if (streamTest.phase != StreamTestPhase.Idle) {
                SettingsSection(
                    title = stringResource(Res.string.settings_network_tests_stream_results),
                    isTablet = isTablet,
                ) {
                    SettingsGroup(isTablet = isTablet) {
                        NetworkTestResultRow(
                            icon = Icons.Rounded.Speed,
                            label = stringResource(Res.string.settings_network_tests_average_bitrate),
                            value = streamTest.averageBitrateMbps?.let { mbpsText(it) }
                                ?: stringResource(Res.string.settings_network_tests_unknown)
                                    .takeIf { streamTest.phase != StreamTestPhase.MeasuringBitrate },
                            loading = streamTest.phase == StreamTestPhase.MeasuringBitrate,
                            isTablet = isTablet,
                        )
                        SettingsGroupDivider(isTablet = isTablet)
                        NetworkTestResultRow(
                            icon = Icons.Rounded.Speed,
                            label = stringResource(Res.string.settings_network_tests_stream_speed),
                            value = streamTest.streamMbps?.let { mbpsText(it) },
                            loading = streamTest.isRunning,
                            isTablet = isTablet,
                        )
                        if (streamTest.phase == StreamTestPhase.Error) {
                            NetworkTestNote(
                                text = stringResource(Res.string.settings_network_tests_stream_failed),
                                isError = true,
                                isTablet = isTablet,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun mbpsText(mbps: Double): String =
    stringResource(Res.string.settings_network_tests_mbps, formatOneDecimal(mbps))

/** One decimal place, as in "110.9"; the same in every locale, like the units next to it. */
internal fun formatOneDecimal(value: Double): String {
    val tenths = (value.coerceAtLeast(0.0) * 10).roundToLong()
    return "${tenths / 10}.${tenths % 10}"
}

@Composable
private fun TestProgressIndicator() {
    CircularProgressIndicator(
        modifier = Modifier.size(20.dp),
        strokeWidth = 2.dp,
        color = MaterialTheme.nuvio.colors.accent,
    )
}

@Composable
private fun NetworkTestResultRow(
    icon: ImageVector,
    label: String,
    value: String?,
    loading: Boolean,
    isTablet: Boolean,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (isTablet) 20.dp else 16.dp,
                vertical = if (isTablet) 16.dp else 14.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tokens.colors.textMuted,
            modifier = Modifier.size(if (isTablet) 28.dp else 24.dp),
        )
        Spacer(modifier = Modifier.width(if (isTablet) 16.dp else 14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textMuted,
            )
            when {
                value != null -> Text(
                    text = value,
                    style = MaterialTheme.typography.titleLarge,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
                loading -> {
                    Spacer(modifier = Modifier.height(4.dp))
                    TestProgressIndicator()
                }
                else -> Text(
                    text = "—",
                    style = MaterialTheme.typography.titleLarge,
                    color = tokens.colors.textMuted,
                )
            }
        }
    }
}

@Composable
private fun NetworkTestNote(
    text: String,
    isTablet: Boolean,
    isError: Boolean = false,
    alignEnd: Boolean = false,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (isTablet) 20.dp else 16.dp,
                end = if (isTablet) 20.dp else 16.dp,
                bottom = if (isTablet) 16.dp else 14.dp,
            ),
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (isError) MaterialTheme.colorScheme.error else tokens.colors.textMuted,
        )
    }
}
