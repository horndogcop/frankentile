// SPDX-License-Identifier: Apache-2.0 OR Unlicense

plugins {
    alias(libs.plugins.frankentile.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.coreModel)
            api(projects.corePlatform)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(projects.coreTesting)
        }
    }
}
