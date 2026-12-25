// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.wasm

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document
import net.hordeslop.frankentile.ui.shell.FrankenTileApp

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val root = document.body ?: return
    ComposeViewport(root) {
        FrankenTileApp()
    }
}
