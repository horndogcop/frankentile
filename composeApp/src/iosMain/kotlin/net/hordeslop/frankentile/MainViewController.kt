// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile

import androidx.compose.ui.window.ComposeUIViewController
import net.hordeslop.frankentile.ui.shell.FrankenTileApp
import platform.UIKit.UIViewController

/** Best-effort iOS entry controller compiled via macos-latest CI. */
fun MainViewController(): UIViewController = ComposeUIViewController {
    FrankenTileApp()
}
