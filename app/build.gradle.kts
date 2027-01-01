plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.beefdroid"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.beefdroid"
        minSdk = 26
        targetSdk = 35
        versionCode = 43
        versionName = "2.15.1"
    }

    signingConfigs {
        // Shared debug key, so that an APK from a new build installs over the previous one
        getByName("debug") { storeFile = file("debug.keystore") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // The app itself has no dependencies
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
