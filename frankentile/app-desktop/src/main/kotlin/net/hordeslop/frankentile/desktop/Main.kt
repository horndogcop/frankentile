// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import net.hordeslop.frankentile.ui.shell.FrankenTileApp

fun main() = application {
    val windowState = rememberWindowState(width = 1280.dp, height = 820.dp)
    Window(
        onCloseRequest = ::exitApplication,
        state = windowState,
        title = "FrankenTile",
    ) {
        FrankenTileApp()
    }
}
