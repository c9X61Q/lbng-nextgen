plugins {
    id("com.android.application") version "9.3.0"
}

android {
    namespace = "dev.lbng.companion"
    compileSdk = 36
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId = "dev.lbng.companion"
        minSdk = 28
        targetSdk = 36
        versionCode = 3
        versionName = "1.2"
    }
}

dependencies {
    // Match the LZ4 implementation bundled with Minecraft 26.3.
    implementation("at.yawk.lz4:lz4-java:1.10.1")
}
