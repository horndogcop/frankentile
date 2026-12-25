// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile

import android.app.Application
import net.hordeslop.frankentile.core.platform.AndroidPlatformContext

class FrankenTileApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidPlatformContext.init(this)
    }
}
