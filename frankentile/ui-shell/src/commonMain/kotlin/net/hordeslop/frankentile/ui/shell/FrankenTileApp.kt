// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.ui.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.mohamedrejeb.calf.picker.FilePickerFileType
import com.mohamedrejeb.calf.picker.FilePickerSelectionMode
import com.mohamedrejeb.calf.picker.rememberFilePickerLauncher
import net.hordeslop.frankentile.core.model.ThemeMode
import net.hordeslop.frankentile.feature.editor.EditorScreen
import net.hordeslop.frankentile.feature.history.HistoryScreen
import net.hordeslop.frankentile.feature.settings.SettingsScreen
import net.hordeslop.frankentile.ui.design.FrankenTileTheme

enum class FrankenTileDestination(val label: String) {
    EDITOR("Editor"),
    HISTORY("History"),
    SETTINGS("Settings"),
}

/**
 * Root Compose Multiplatform shell using commonMain navigation across all targets
 * (calf-navigation is intentionally excluded for best-effort iOS reliability).
 */
@Composable
fun FrankenTileApp(
    container: AppContainer = remember { AppContainer() },
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    systemDark: Boolean = true,
) {
    var destination by remember { mutableStateOf(FrankenTileDestination.EDITOR) }
    val imagePicker = rememberFilePickerLauncher(
        type = FilePickerFileType.Image,
        selectionMode = FilePickerSelectionMode.Single,
        onResult = { files ->
            if (files.isNotEmpty()) {
                container.logger.debug("FrankenTileApp", "Selected ${files.size} image(s)")
            }
        },
    )

    FrankenTileTheme(themeMode = themeMode, systemDark = systemDark) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    FrankenTileDestination.entries.forEach { target ->
                        NavigationBarItem(
                            selected = destination == target,
                            onClick = { destination = target },
                            icon = { Text(target.label.first().toString()) },
                            label = { Text(target.label) },
                        )
                    }
                }
            },
        ) { innerPadding ->
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                when (destination) {
                    FrankenTileDestination.EDITOR -> EditorScreen(
                        onPickImage = { imagePicker.launch() },
                    )
                    FrankenTileDestination.HISTORY -> HistoryScreen()
                    FrankenTileDestination.SETTINGS -> SettingsScreen()
                }
            }
        }
    }
}
