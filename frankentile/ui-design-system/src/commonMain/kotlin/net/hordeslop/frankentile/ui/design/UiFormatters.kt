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
import net.hordeslop.frankentile.core.model.NavigationLayoutMode
import net.hordeslop.frankentile.core.model.toReadableMessage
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

fun formatFrankenTileError(error: FrankenTileError): String = error.toReadableMessage()

fun formatScaleFactor(scale: Double): String {
    val trimmed = formatDecimal(scale, 3).trimEnd('0').trimEnd('.')
    return "${trimmed}×"
}

fun NavigationLayoutMode.displayLabel(): String = when (this) {
    NavigationLayoutMode.ADAPTIVE -> "Adaptive"
    NavigationLayoutMode.TOP_TABS -> "Top Tabs"
    NavigationLayoutMode.BOTTOM_BAR -> "Bottom Bar"
    NavigationLayoutMode.MENU_DRIVEN -> "Menu-Driven"
}
