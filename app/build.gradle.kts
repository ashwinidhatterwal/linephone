plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.bsnlvoip.dialer"
    compileSdk = 34

    defaultConfig {
        // Keep com.bsnlvoip.dialer so v3 updates cleanly over v2 without losing SIP credentials.
        // Change to e.g. "com.landlinefi.dialer" before publishing to Google Play.
        applicationId = "com.bsnlvoip.dialer"
        minSdk = 24
        targetSdk = 34
        versionCode = 3
        versionName = "3.0"

        // Lite APK: package only ARM native libraries used by real Android phones
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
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

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("org.linphone:linphone-sdk-android:5.3.100")
}
