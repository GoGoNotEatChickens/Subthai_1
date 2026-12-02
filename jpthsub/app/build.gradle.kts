plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.jpthsub"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.jpthsub"
        minSdk = 29          // AudioPlaybackCapture ต้องใช้ Android 10 ขึ้นไป
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.0")
    // ถอดเสียงออฟไลน์
    implementation("com.alphacephei:vosk-android:0.3.47")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    // แปลภาษาออนดีไวซ์ (ญี่ปุ่น -> ไทย)
    implementation("com.google.mlkit:translate:17.0.3")
}
