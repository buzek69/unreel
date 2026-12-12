// Release signing comes from environment variables, set by the GitHub Actions workflow
// (.github/workflows/release.yml) from repository secrets. The keystore is never committed.
val releaseKeystore: String? = System.getenv("UNREEL_KEYSTORE")

plugins {
    // AGP 9 compiles Kotlin by itself, so no separate Kotlin plugin is needed.
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")  // Jetpack Compose for the native screens
}

android {
    namespace = "app.unreel"
    // Android 17 with its second minor update (needed by the newest Compose libraries).
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "app.unreel"
        minSdk = 26
        targetSdk = 37
        // Set by the release workflow from the git tag (v1.2.0 -> "1.2.0") and the run number.
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("VERSION_NAME") ?: "0.1.0-dev"
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("UNREEL_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("UNREEL_KEY_ALIAS")
                keyPassword = System.getenv("UNREEL_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without a keystore (e.g. building on your own PC) the release APK is unsigned.
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-ktx:1.13.0")
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.2.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.datastore:datastore-preferences:1.3.0")

    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
}
