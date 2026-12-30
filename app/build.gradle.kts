plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.dualhdlab.live"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dualhdlab.live"
        minSdk = 26
        targetSdk = 35
        versionCode = 19
        versionName = "1.0.0"
        // Pure Kotlin (no native .so libraries) -> universal APK for all ABIs:
        // arm64-v8a, armeabi-v7a, x86, x86_64
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
