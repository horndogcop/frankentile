// SPDX-License-Identifier: Apache-2.0 OR Unlicense

plugins {
    alias(libs.plugins.frankentile.compose.library)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.uiDesignSystem)
            api(projects.corePersistence)
            api(projects.coreHorde)
            api(projects.corePlatform)
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
        }
    }
}
