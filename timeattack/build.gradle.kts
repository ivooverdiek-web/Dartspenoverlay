plugins {
    id("com.android.application")
}

android {
    namespace = "nl.dartspen.timeattack"
    compileSdk = 35

    defaultConfig {
        // Separate install preserves the original 1.0 app and its recording;
        // the original 1.0 signing identity was not recoverable.
        applicationId = "nl.dartspen.timeattack.mini"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "2.1-animation-tolerance"
    }

    // Persist the same explicit CI key for all future Mini upgrades.
    // Debug-signing with AGP defaults did not consistently use the cached key.
    if (System.getenv("CI") == "true") {
        signingConfigs.getByName("debug") {
            storeFile = file(System.getProperty("user.home") + "/.android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
