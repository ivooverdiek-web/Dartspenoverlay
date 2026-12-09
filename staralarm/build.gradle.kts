plugins { id("com.android.application") }
android {
    namespace = "nl.staralarm.ldcloud"
    compileSdk = 35
    defaultConfig {
        applicationId = "nl.staralarm.ldcloud"
        minSdk = 28
        targetSdk = 35
        versionCode = 5
        versionName = "1.4"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
