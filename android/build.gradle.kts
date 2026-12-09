// Top-level build file. Kotlin is provided by AGP's built-in Kotlin support, so
// no org.jetbrains.kotlin.android plugin is applied here (see plan/D1-T2).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.compose.compiler) apply false
    // D8: applied conditionally by :app only when google-services.json exists.
    id("com.google.gms.google-services") version "4.4.2" apply false
}
