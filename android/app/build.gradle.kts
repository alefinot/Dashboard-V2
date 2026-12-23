plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.alefinot.dashboardpp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.alefinot.dashboardpp"
        minSdk = 26
        targetSdk = 35
        versionCode = 259
        versionName = "2.1.6"
    }

    // Distribution decision (see Dashboard-Android-App-Implementation-Plan.md §15):
    // we ship the DEBUG build sideloaded — no signingConfigs. The debug keystore
    // is machine-local; keep building from the same machine and bump versionCode
    // on every shared APK.
    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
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
    // Compose (pinned via BOM → ui 1.7.5, material3 1.3.1)
    implementation(platform("androidx.compose:compose-bom:2024.11.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-tooling-preview")

    implementation("androidx.core:core:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.datastore:datastore-preferences:1.1.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")

    // Installs a baseline profile (baseline-prof.txt) into the runtime at first
    // launch when one is packaged; a no-op until a profile is generated. Capture
    // needs API 33+ (or a rooted API 28+ device), so the Mi 9 Lite bench phone
    // (API 29) cannot generate one — generate on a newer device and commit the
    // result under src/main/generated/baselineProfiles.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    // The one HTTP client in the app, and it belongs to weather/: a unit has no radio of
    // its own, so the phone asks Open-Meteo for the forecast and the place-name services
    // for the label under it, then hands the result over with `weather.set`. This is not a
    // way to reach a unit - everything read FROM a unit still arrives over GATT - and the
    // only other network user in the app is osmdroid's OSM tile fetcher below. The client
    // is pinned to that one file by `SettingsTabReplacesTheWebPageTest`, which is what
    // keeps this lane from widening the way the old Wi-Fi one did.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Coroutines are pulled in by Compose and lifecycle, but the service and the
    // pollers depend on them directly, so the version is stated rather than
    // inherited.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Route map on the Trips screens (trip recording plan §5). osmdroid draws the
    // logged track over OSM raster tiles and caches them in our external files
    // dir; pinned to the current 6.1.x release on Maven Central.
    implementation("org.osmdroid:osmdroid-android:6.1.20")

    // JVM unit tests: trip session state machine, CSV summary, GPX writer.
    testImplementation("junit:junit:4.13.2")
}
