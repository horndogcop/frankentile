// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.ui.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.hordeslop.frankentile.core.model.FrankenTileError
import kotlin.math.abs
import kotlin.math.roundToLong

@Composable
fun FtSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        FtSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

@Composable
fun FtKeyValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

fun formatBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1_024L -> "$safe B"
        safe < 1_024L * 1_024L -> "${formatDecimal(safe / 1_024.0, 1)} KB"
        safe < 1_024L * 1_024L * 1_024L -> "${formatDecimal(safe / (1_024.0 * 1_024.0), 2)} MB"
        else -> "${formatDecimal(safe / (1_024.0 * 1_024.0 * 1_024.0), 2)} GB"
    }
}

fun formatDecimal(value: Double, decimals: Int = 2): String {
    val clampedDecimals = decimals.coerceIn(0, 4)
    if (clampedDecimals == 0) return value.roundToLong().toString()
    var factor = 1L
    repeat(clampedDecimals) { factor *= 10L }
    val scaled = (value * factor).roundToLong()
    val sign = if (scaled < 0L) "-" else ""
    val absScaled = abs(scaled)
    val whole = absScaled / factor
    val frac = (absScaled % factor).toString().padStart(clampedDecimals, '0')
    return "$sign$whole.$frac"
}

fun formatFrankenTileError(error: FrankenTileError): String = when (error) {
    is FrankenTileError.Network -> "Network error: ${error.message}"
    is FrankenTileError.RateLimited -> "Rate limited. Waiting ${(error.retryAfterMs + 999L) / 1_000L}s before retrying."
    FrankenTileError.InvalidApiKey -> "Invalid API key. Check Settings or clear the key to use anonymous access."
    FrankenTileError.InsufficientKudos -> "Insufficient kudos for this request."
    is FrankenTileError.NoActiveWorkers -> "No active workers available for model '${error.model}'."
    is FrankenTileError.InvalidDimensions -> "Invalid tile dimensions: ${error.reason}"
    is FrankenTileError.InvalidEndpointUrl -> "Invalid endpoint URL: ${error.reason}"
    is FrankenTileError.WorkerFaulted -> "Worker faulted: ${error.message}"
    FrankenTileError.TaskExpired -> "The AI Horde task expired (20-minute TTL). Retry the tile."
    FrankenTileError.DecodeFailed -> "Could not decode image bytes."
    FrankenTileError.StorageFull -> "Local storage is full. Purge unused cache in Settings."
    FrankenTileError.CorsOrBlockedHint -> "Request blocked or CORS error. Check browser extensions or custom endpoint URL."
    FrankenTileError.Cancelled -> "Job cancelled. Any returned partial results were saved locally."
}
