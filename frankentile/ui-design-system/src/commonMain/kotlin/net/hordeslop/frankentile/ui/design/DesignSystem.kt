// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.ui.design

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.mohamedrejeb.calf.ui.toggle.AdaptiveSwitch
import net.hordeslop.frankentile.core.model.ThemeMode

object FrankenTileColors {
    val DarkCanvas = Color(0xFF111316)
    val DarkSurface = Color(0xFF181B20)
    val DarkHairline = Color(0xFF2A2F38)
    val DarkInk = Color(0xFFECEFF4)
    val DarkSecondaryInk = Color(0xFF9BA3B2)
    val DarkAccent = Color(0xFF2DD4BF)

    val LightCanvas = Color(0xFFF3F4F6)
    val LightSurface = Color(0xFFFFFFFF)
    val LightHairline = Color(0xFFE0E4EA)
    val LightInk = Color(0xFF14171C)
    val LightSecondaryInk = Color(0xFF5A6373)
    val LightAccent = Color(0xFF0F766E)

    val Queued = Color(0xFF64748B)
    val InFlight = Color(0xFF38BDF8)
    val Ready = Color(0xFF22C55E)
    val Warning = Color(0xFFF59E0B)
    val Failed = Color(0xFFEF4444)
}

private val DarkPalette = darkColorScheme(
    primary = FrankenTileColors.DarkAccent,
    background = FrankenTileColors.DarkCanvas,
    surface = FrankenTileColors.DarkSurface,
    outline = FrankenTileColors.DarkHairline,
    onBackground = FrankenTileColors.DarkInk,
    onSurface = FrankenTileColors.DarkInk,
    onSurfaceVariant = FrankenTileColors.DarkSecondaryInk,
)

private val LightPalette = lightColorScheme(
    primary = FrankenTileColors.LightAccent,
    background = FrankenTileColors.LightCanvas,
    surface = FrankenTileColors.LightSurface,
    outline = FrankenTileColors.LightHairline,
    onBackground = FrankenTileColors.LightInk,
    onSurface = FrankenTileColors.LightInk,
    onSurfaceVariant = FrankenTileColors.LightSecondaryInk,
)

@Composable
fun FrankenTileTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    systemDark: Boolean = true,
    content: @Composable () -> Unit,
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    MaterialTheme(
        colorScheme = if (useDark) DarkPalette else LightPalette,
        content = content,
    )
}

@Composable
fun FtButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
    ) {
        Text(text = label)
    }
}

@Composable
fun FtSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    AdaptiveSwitch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
    )
}
