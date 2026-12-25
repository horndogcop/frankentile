// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.feature.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.hordeslop.frankentile.core.model.AppSettings
import net.hordeslop.frankentile.core.model.ExportFormat
import net.hordeslop.frankentile.core.model.ThemeMode
import net.hordeslop.frankentile.core.model.UploadFormat
import net.hordeslop.frankentile.core.model.UserQuota
import net.hordeslop.frankentile.ui.design.FtBanner
import net.hordeslop.frankentile.ui.design.FtButton
import net.hordeslop.frankentile.ui.design.FtKeyValueRow
import net.hordeslop.frankentile.ui.design.FtLabeledField
import net.hordeslop.frankentile.ui.design.FtOptionRow
import net.hordeslop.frankentile.ui.design.FtOutlinedButton
import net.hordeslop.frankentile.ui.design.FtSectionHeader
import net.hordeslop.frankentile.ui.design.FtSurfaceCard
import net.hordeslop.frankentile.ui.design.FtSwitchRow
import net.hordeslop.frankentile.ui.design.formatBytes
import net.hordeslop.frankentile.ui.design.formatDecimal

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val apiKeyInput: String = "",
    val hasStoredApiKey: Boolean = false,
    val verifiedQuota: UserQuota? = null,
    val cacheBytes: Long = 0L,
    val isVerifying: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onSaveApiKey: (String) -> Unit,
    onVerifyApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onSaveBaseUrl: (String) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onRefreshCacheSize: () -> Unit,
    onPurgeUnusedCache: () -> Unit,
    onClearAllCache: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = state.settings
    var keyDraft by remember(state.apiKeyInput) { mutableStateOf(state.apiKeyInput) }
    var baseUrlDraft by remember(s.hordeBaseUrl) { mutableStateOf(s.hordeBaseUrl) }
    var minPollDraft by remember(s.minPollIntervalMs) { mutableStateOf(s.minPollIntervalMs.toString()) }
    var maxPollDraft by remember(s.maxPollIntervalMs) { mutableStateOf(s.maxPollIntervalMs.toString()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineSmall,
        )

        if (!state.statusMessage.isNullOrBlank()) {
            FtBanner(message = state.statusMessage)
        }
        if (!state.errorMessage.isNullOrBlank()) {
            FtBanner(message = state.errorMessage, isError = true)
        }

        // API Key Card
        FtSurfaceCard {
            FtSectionHeader(
                title = "AI Horde API Key",
                subtitle = "Leave blank to use anonymous access (0000000000). On Web/Wasm, keys are stored in browser localStorage; on Android/iOS/Desktop, platform secure storage is used.",
            )
            FtLabeledField(
                label = "API Key",
                value = keyDraft,
                onValueChange = { keyDraft = it },
                placeholder = if (state.hasStoredApiKey) "Stored key loaded" else AppSettings.ANONYMOUS_API_KEY,
                isPassword = true,
            )
            if (state.isVerifying) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FtButton(label = "Save Key", onClick = { onSaveApiKey(keyDraft) })
                FtOutlinedButton(
                    label = if (state.isVerifying) "Verifying…" else "Verify Key",
                    onClick = { onVerifyApiKey(keyDraft) },
                    enabled = !state.isVerifying,
                )
                FtOutlinedButton(label = "Clear Key", onClick = {
                    keyDraft = ""
                    onClearApiKey()
                })
            }
            state.verifiedQuota?.let { quota ->
                FtKeyValueRow("Account", quota.username ?: "anonymous")
                FtKeyValueRow("Kudos", formatDecimal(quota.kudos, 1))
                FtKeyValueRow("Concurrency", quota.concurrency.toString())
            }
        }

        // Endpoint Card
        FtSurfaceCard {
            FtSectionHeader(
                title = "AI Horde Endpoint",
                subtitle = "Must use https:// (http:// permitted only for localhost / 127.0.0.1).",
            )
            FtLabeledField(
                label = "Base URL",
                value = baseUrlDraft,
                onValueChange = { baseUrlDraft = it },
                placeholder = AppSettings.DEFAULT_HORDE_BASE_URL,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FtButton(label = "Save URL", onClick = { onSaveBaseUrl(baseUrlDraft) })
                FtOutlinedButton(
                    label = "Reset Default",
                    onClick = {
                        baseUrlDraft = AppSettings.DEFAULT_HORDE_BASE_URL
                        onSaveBaseUrl(AppSettings.DEFAULT_HORDE_BASE_URL)
                    },
                )
            }
        }

        // Concurrency & Polling Card
        FtSurfaceCard {
            FtSectionHeader(
                title = "Workers, Concurrency & Polling",
                subtitle = "User caps layer on top of live X-RateLimit-* and Retry-After pacing.",
            )
            FtSwitchRow(
                label = "Trusted workers only",
                checked = s.trustedWorkers,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(trustedWorkers = checked) } },
            )
            FtSwitchRow(
                label = "Allow slow workers",
                checked = s.slowWorkers,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(slowWorkers = checked) } },
            )
            FtOptionRow(
                label = "Max Concurrent Tiles",
                options = listOf(1, 2, 3, 4, 6),
                selected = s.maxConcurrentTiles,
                optionLabel = { it.toString() },
                onSelect = { cap -> onUpdateSettings { it.copy(maxConcurrentTiles = cap) } },
            )
            FtOptionRow(
                label = "Auto-Retry Count",
                options = (0..5).toList(),
                selected = s.autoRetryCount,
                optionLabel = { it.toString() },
                onSelect = { count -> onUpdateSettings { it.copy(autoRetryCount = count) } },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FtLabeledField(
                    label = "Min Poll (ms)",
                    value = minPollDraft,
                    onValueChange = { minPollDraft = it },
                    modifier = Modifier.weight(1f),
                )
                FtLabeledField(
                    label = "Max Poll (ms)",
                    value = maxPollDraft,
                    onValueChange = { maxPollDraft = it },
                    modifier = Modifier.weight(1f),
                )
            }
            FtOutlinedButton(
                label = "Apply Poll Intervals",
                onClick = {
                    val minMs = minPollDraft.toLongOrNull()?.coerceAtLeast(100L) ?: s.minPollIntervalMs
                    val maxMs = maxPollDraft.toLongOrNull()?.coerceAtLeast(minMs) ?: s.maxPollIntervalMs.coerceAtLeast(minMs)
                    minPollDraft = minMs.toString()
                    maxPollDraft = maxMs.toString()
                    onUpdateSettings { it.copy(minPollIntervalMs = minMs, maxPollIntervalMs = maxMs) }
                },
            )
        }

        // Defaults & Appearance Card
        FtSurfaceCard {
            FtSectionHeader(title = "Defaults & Appearance")
            FtOptionRow(
                label = "Theme",
                options = ThemeMode.entries,
                selected = s.themeMode,
                optionLabel = { it.name.lowercase().replaceFirstChar(Char::uppercase) },
                onSelect = { mode -> onUpdateSettings { it.copy(themeMode = mode) } },
            )
            FtSwitchRow(
                label = "Keep screen awake while running",
                checked = s.keepScreenAwake,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(keepScreenAwake = checked) } },
            )
            FtOptionRow(
                label = "Default Upload Format",
                options = UploadFormat.entries,
                selected = s.defaultTileConfig.uploadFormat,
                optionLabel = { it.name },
                onSelect = { fmt ->
                    onUpdateSettings { it.copy(defaultTileConfig = it.defaultTileConfig.copy(uploadFormat = fmt)) }
                },
            )
            FtOptionRow(
                label = "Default Export Format",
                options = ExportFormat.entries,
                selected = s.defaultExportConfig.format,
                optionLabel = { it.name.replace('_', ' ').lowercase() },
                onSelect = { fmt ->
                    onUpdateSettings { it.copy(defaultExportConfig = it.defaultExportConfig.copy(format = fmt)) }
                },
            )
            FtSwitchRow(
                label = "Strip RGB where alpha == 0 by default",
                checked = s.defaultTileConfig.stripTransparentRgb,
                onCheckedChange = { checked ->
                    onUpdateSettings { it.copy(defaultTileConfig = it.defaultTileConfig.copy(stripTransparentRgb = checked)) }
                },
            )
        }

        // Cache Management Card
        FtSurfaceCard {
            FtSectionHeader(
                title = "Artifact Cache",
                subtitle = "Stores source images, tile checkpoints, and stitched outputs locally (IndexedDB on Wasm).",
            )
            FtKeyValueRow("Stored Bytes", formatBytes(state.cacheBytes))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FtOutlinedButton(label = "Refresh Size", onClick = onRefreshCacheSize)
                FtOutlinedButton(label = "Purge Unused", onClick = onPurgeUnusedCache)
                FtOutlinedButton(label = "Clear All", onClick = onClearAllCache)
            }
        }

        // About Card
        FtSurfaceCard {
            FtSectionHeader(
                title = "About FrankenTile",
                subtitle = "100% client-side tiled image upscaler for AI Horde.",
            )
            FtKeyValueRow("License", "Apache-2.0 OR Unlicense")
            FtKeyValueRow("Client-Agent", "FrankenTile:0.1.0:https://github.com/horndogcop/frankentile")
            FtKeyValueRow("Source", "github.com/horndogcop/frankentile")
            Text(
                text = "No telemetry, no analytics, no accounts, and no backend proxy servers.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
