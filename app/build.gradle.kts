plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.aukif.smartguardai"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aukif.smartguardai"
        minSdk = 28
        targetSdk = 32
        versionCode = 2
        versionName = "1.0-alpha02"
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
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("org.videolan.android:libvlc-all:3.6.5")
    implementation("com.google.mediapipe:tasks-vision:latest.release")
    implementation("com.github.am3n:rtsp-client-android:5.1.0")
}
