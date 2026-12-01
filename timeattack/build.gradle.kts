plugins {
    id("com.android.application")
}

android {
    namespace = "nl.dartspen.timeattack"
    compileSdk = 35

    defaultConfig {
        applicationId = "nl.dartspen.timeattack"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0-delay-jitter"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
