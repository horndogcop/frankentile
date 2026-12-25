// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import net.hordeslop.frankentile.ui.shell.FrankenTileApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            FrankenTileApp(systemDark = isSystemInDarkTheme())
        }
    }
}
