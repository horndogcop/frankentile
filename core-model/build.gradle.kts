// SPDX-License-Identifier: Apache-2.0 OR Unlicense

plugins {
    alias(libs.plugins.frankentile.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
