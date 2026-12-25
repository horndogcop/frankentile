// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import net.hordeslop.frankentile.core.platform.AndroidPlatformContext
import net.hordeslop.frankentile.ui.shell.FrankenTileApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        AndroidPlatformContext.attachActivity(this)
        setContent {
            FrankenTileApp(systemDark = isSystemInDarkTheme())
        }
    }

    override fun onResume() {
        super.onResume()
        AndroidPlatformContext.attachActivity(this)
    }

    override fun onPause() {
        AndroidPlatformContext.detachActivity(this)
        window.decorView.clearFocus()
        WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
        super.onPause()
    }
}
