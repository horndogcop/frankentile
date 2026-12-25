// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.ui.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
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
    onPrimary = Color(0xFF08201D),
    background = FrankenTileColors.DarkCanvas,
    surface = FrankenTileColors.DarkSurface,
    surfaceVariant = Color(0xFF1F242C),
    outline = FrankenTileColors.DarkHairline,
    onBackground = FrankenTileColors.DarkInk,
    onSurface = FrankenTileColors.DarkInk,
    onSurfaceVariant = FrankenTileColors.DarkSecondaryInk,
    error = FrankenTileColors.Failed,
)

private val LightPalette = lightColorScheme(
    primary = FrankenTileColors.LightAccent,
    onPrimary = Color(0xFFFFFFFF),
    background = FrankenTileColors.LightCanvas,
    surface = FrankenTileColors.LightSurface,
    surfaceVariant = Color(0xFFE8ECF1),
    outline = FrankenTileColors.LightHairline,
    onBackground = FrankenTileColors.LightInk,
    onSurface = FrankenTileColors.LightInk,
    onSurfaceVariant = FrankenTileColors.LightSecondaryInk,
    error = Color(0xFFDC2626),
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
        shape = RoundedCornerShape(8.dp),
        modifier = modifier,
    ) {
        Text(text = label)
    }
}

@Composable
fun FtOutlinedButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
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

@Composable
fun FtSurfaceCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
fun FtSectionHeader(
    title: String,
    subtitle: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun FtBanner(
    message: String,
    isError: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val border = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = border.copy(alpha = 0.12f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, border.copy(alpha = 0.55f)),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Composable
fun <T> FtOptionRow(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                OutlinedButton(
                    onClick = { onSelect(option) },
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isSelected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        } else {
                            Color.Transparent
                        },
                        contentColor = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    ),
                ) {
                    Text(text = optionLabel(option), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
fun FtLabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    isPassword: Boolean = false,
    singleLine: Boolean = true,
) {
    var passwordVisible by remember(isPassword) { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = placeholder?.let { p -> { Text(p) } },
        singleLine = singleLine,
        visualTransformation = if (isPassword && !passwordVisible) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        keyboardOptions = if (isPassword) {
            KeyboardOptions(keyboardType = KeyboardType.Password)
        } else {
            KeyboardOptions.Default
        },
        trailingIcon = if (isPassword) {
            {
                TextButton(onClick = { passwordVisible = !passwordVisible }) {
                    Text(if (passwordVisible) "Hide" else "Show")
                }
            }
        } else {
            null
        },
        modifier = modifier.fillMaxWidth(),
    )
}
