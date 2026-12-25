# SPDX-License-Identifier: Apache-2.0 OR Unlicense
# Keep rules for kotlinx.serialization and Ktor client reflection paths.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keep,includedescriptorclasses class net.hordeslop.frankentile.**$$serializer { *; }
-keepclassmembers class net.hordeslop.frankentile.** {
    *** Companion;
}
-keepclasseswithmembers class net.hordeslop.frankentile.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class net.hordeslop.frankentile.core.model.** { *; }
-dontwarn io.ktor.**
-dontwarn javax.annotation.**
-dontwarn org.slf4j.**
