// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * Shared Compose Multiplatform library convention plugin built atop [FrankenTileKmpLibraryPlugin].
 */
class FrankenTileComposeLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("frankentile.kmp.library")
        pluginManager.apply("org.jetbrains.compose")
        pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
    }
}
