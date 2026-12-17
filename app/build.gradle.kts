import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing: values come from k24-app/keystore.properties (gitignored)
// or from K24_RELEASE_* environment variables.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val releaseStoreFile = System.getenv("K24_RELEASE_STORE_FILE") ?: keystoreProps.getProperty("storeFile") ?: "k24-signing.jks"
val releaseStorePassword = System.getenv("K24_RELEASE_STORE_PASSWORD") ?: keystoreProps.getProperty("storePassword") ?: ""
val releaseKeyAlias = System.getenv("K24_RELEASE_KEY_ALIAS") ?: keystoreProps.getProperty("keyAlias") ?: "k24"
val releaseKeyPassword = System.getenv("K24_RELEASE_KEY_PASSWORD") ?: keystoreProps.getProperty("keyPassword") ?: ""

// Optional: when app/google-services.json exists, the Google Services plugin
// reads it and generates the Firebase resources. Without the file the module
// still builds and falls back to the manual values in AppConfig.kt.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "com.k24.rewards"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.k24.rewards"
        minSdk = 26
        targetSdk = 35
        versionCode = 29955582
        versionName = "2.261217.002"
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file(releaseStoreFile)
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.android.gms:play-services-auth:21.3.0")
    // Play Integrity standard requests (device + app recognition).
    implementation("com.google.android.play:integrity:1.6.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
}
