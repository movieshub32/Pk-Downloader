plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
}
android {
    namespace = "com.pkdownloader.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.pkdownloader.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "1.2.5"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
chaquopy {
    defaultConfig {
        version = "3.11"
        pip {
            install("yt-dlp")
        }
        // Keep app-owned Python sources in the APK for deterministic module loading.
        pyc {
            src = false
        }
    }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.7")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
