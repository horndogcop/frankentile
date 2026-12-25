// SPDX-License-Identifier: Apache-2.0 OR Unlicense

plugins {
    alias(libs.plugins.frankentile.kmp.library)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.coreModel)
            api(projects.corePlatform)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(projects.coreTesting)
        }
    }
}
