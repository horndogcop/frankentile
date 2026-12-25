// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.buildlogic

import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * Shared KMP library convention plugin targeting Android (AGP 9.x KMP library with minorApiLevel),
 * JVM, iOS (arm64 + simulatorArm64), and WasmJs with unified jvmTarget 17 bytecode.
 */
class FrankenTileKmpLibraryPlugin : Plugin<Project> {
    @OptIn(ExperimentalWasmDsl::class)
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.multiplatform")
        pluginManager.apply("com.android.kotlin.multiplatform.library")

        val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
        val compileSdkVersion = libs.findVersion("android-compileSdk").get().requiredVersion.toInt()
        val compileSdkMinorVersion = libs.findVersion("android-compileSdkMinor").get().requiredVersion.toInt()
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

            targets.withType(KotlinMultiplatformAndroidLibraryTarget::class.java).configureEach {
                namespace = moduleNamespace
                minSdk = minSdkVersion
                compileSdk {
                    version = release(compileSdkVersion) {
                        minorApiLevel = compileSdkMinorVersion
                    }
                }
            }
        }
    }
}
