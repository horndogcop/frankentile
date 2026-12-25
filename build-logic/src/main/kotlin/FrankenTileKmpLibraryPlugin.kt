// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * Shared KMP library convention plugin targeting Android (AGP 9.x KMP library),
 * JVM, iOS (arm64 + simulatorArm64), and WasmJs with unified jvmTarget 17 bytecode.
 */
class FrankenTileKmpLibraryPlugin : Plugin<Project> {
    @OptIn(ExperimentalWasmDsl::class)
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.multiplatform")
        pluginManager.apply("com.android.kotlin.multiplatform.library")

        val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
        val compileSdkVersion = libs.findVersion("android-compileSdk").get().requiredVersion.toInt()
        val minSdkVersion = libs.findVersion("android-minSdk").get().requiredVersion.toInt()
        val moduleNamespace = "net.hordeslop.frankentile." + path
            .removePrefix(":")
            .replace(":", ".")
            .replace("-", "")

        extensions.configure<KotlinMultiplatformExtension> {
            jvm {
                compilerOptions {
                    jvmTarget.set(JvmTarget.JVM_17)
                }
            }

            iosArm64()
            iosSimulatorArm64()

            wasmJs {
                browser()
            }

            compilerOptions {
                freeCompilerArgs.add("-Xexpect-actual-classes")
            }

            // Configure AGP 9.x single-variant KMP Android library block on KotlinMultiplatformExtension
            // to stay compatible with both androidLibrary and android extension aliases.
            val kmpExtensions = (this as org.gradle.api.plugins.ExtensionAware).extensions
            val androidExt = kmpExtensions.findByName("androidLibrary") ?: kmpExtensions.findByName("android")
            if (androidExt != null) {
                val cls = androidExt.javaClass
                cls.methods.firstOrNull { it.name == "setNamespace" && it.parameterCount == 1 }
                    ?.invoke(androidExt, moduleNamespace)
                cls.methods.firstOrNull { it.name == "setCompileSdk" && it.parameterCount == 1 }
                    ?.invoke(androidExt, compileSdkVersion)
                cls.methods.firstOrNull { it.name == "setMinSdk" && it.parameterCount == 1 }
                    ?.invoke(androidExt, minSdkVersion)
            }
        }
    }
}
