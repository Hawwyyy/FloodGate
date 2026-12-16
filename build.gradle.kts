// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.jetbrainsKotlinAndroid) apply false
    id("com.google.gms.google-services") version "4.5.0" apply false
    // KSP must match the Kotlin version (1.9.0).
    id("com.google.devtools.ksp") version "1.9.0-1.0.13" apply false
}