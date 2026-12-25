// SPDX-License-Identifier: Apache-2.0 OR Unlicense

plugins {
    alias(libs.plugins.frankentile.kmp.library)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.coreModel)
            api(projects.corePlatform)
            api(projects.coreHorde)
            api(projects.corePersistence)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlin.test)
        }
    }
}
