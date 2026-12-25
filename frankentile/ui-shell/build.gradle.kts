// SPDX-License-Identifier: Apache-2.0 OR Unlicense

plugins {
    alias(libs.plugins.frankentile.compose.library)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.featureEditor)
            api(projects.featureHistory)
            api(projects.featureSettings)
            api(projects.uiDesignSystem)
            api(projects.coreOrchestrator)
            api(projects.corePlatform)
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(libs.calf.file.picker)
            implementation(libs.androidx.lifecycle.runtime.compose)
        }
    }
}
