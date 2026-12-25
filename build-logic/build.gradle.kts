// SPDX-License-Identifier: Apache-2.0 OR Unlicense

plugins {
    `kotlin-dsl`
}

dependencies {
    compileOnly(libs.kotlin.gradle.plugin)
    compileOnly(libs.android.gradle.plugin)
    compileOnly(libs.compose.gradle.plugin)
    compileOnly(libs.compose.compiler.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("kmpLibrary") {
            id = "frankentile.kmp.library"
            implementationClass = "net.hordeslop.frankentile.buildlogic.FrankenTileKmpLibraryPlugin"
        }
        register("composeLibrary") {
            id = "frankentile.compose.library"
            implementationClass = "net.hordeslop.frankentile.buildlogic.FrankenTileComposeLibraryPlugin"
        }
    }
}
