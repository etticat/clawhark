import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Same gitignored upload keystore as the watch app: the Wear Data Layer only connects
// a phone app and a watch app that share an applicationId AND a signing key.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}
val hasReleaseKeystore = keystorePropertiesFile.exists() &&
    keystoreProperties.getProperty("storeFile") != null

android {
    namespace = "ai.etti.clawhark.companion"
    compileSdk = 36

    defaultConfig {
        // Must equal the watch app's applicationId (Data Layer + Play Store pairing).
        applicationId = "ai.etti.clawhark"
        minSdk = 26
        targetSdk = 36
        // Play requires unique versionCodes across the phone and watch artifacts of one
        // package. Phone = 1_000_000 + the watch versionCode it ships alongside (+1 for a
        // phone-only rebuild of the same release, as 1.4.0 needed).
        versionCode = 1_000_028
        versionName = "1.4.0"
    }

    // The phone reuses the watch's OAuth client: `drive.file` access is per client, so a
    // different client could not see the ClawHark/ folder. One gitignored file, no copy.
    sourceSets["main"].assets.srcDir(rootProject.file("app/src/main/assets"))

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Instant watch-face updates through a connected-device foreground service.
            buildConfigField("boolean", "FACE_WATCH_SERVICE", "true")
        }
        release {
            // Play builds rely on the 15-minute FaceWatchWorker instead: a service that polls
            // Drive does not fit Play's connectedDevice foreground-service definition.
            buildConfigField("boolean", "FACE_WATCH_SERVICE", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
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
    implementation(project(":link"))

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.security:security-crypto:1.0.0")
    // Google approval opens in a Custom Tab inside the app instead of kicking out to a browser.
    implementation("androidx.browser:browser:1.8.0")

    // Device-to-device link to the watch. No Firebase, analytics, or crash SDKs: no backend.
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
    // Android's own Google sign-in sheet (account picker + Allow). Talks to Google only.
    implementation("com.google.android.gms:play-services-auth:21.2.0")
    implementation("androidx.wear:wear-remote-interactions:1.1.0")
    implementation("androidx.concurrent:concurrent-futures-ktx:1.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")

    // Phone recorder: deferred Drive uploads that survive process death and reboot.
    implementation("androidx.work:work-runtime-ktx:2.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
