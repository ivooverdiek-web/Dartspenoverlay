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
        versionCode = 2
        versionName = "1.1-compact-unlimited"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
