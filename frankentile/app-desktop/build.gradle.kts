// SPDX-License-Identifier: Apache-2.0 OR Unlicense

import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(projects.uiShell)
    implementation(projects.corePlatform)
    implementation(compose.desktop.currentOs)
}

compose.desktop {
    application {
        mainClass = "net.hordeslop.frankentile.desktop.MainKt"
        nativeDistributions {
            packageName = "FrankenTile"
            packageVersion = "0.1.0"
            description = "100% client-side tiled image upscaler for AI Horde"
            vendor = "FrankenTile"
            licenseFile.set(rootProject.file("../LICENSE-APACHE"))
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            linux {
                packageName = "frankentile"
                shortcut = true
            }
            windows {
                menuGroup = "FrankenTile"
                shortcut = true
            }
            macOS {
                bundleID = "net.hordeslop.frankentile"
            }
        }
    }
}
