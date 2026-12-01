plugins {
    id("com.android.application")
}

android {
    namespace = "nl.dartspen.timeattack"
    compileSdk = 35

    defaultConfig {
        applicationId = "nl.dartspen.timeattack.remote"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0-time-attack"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
