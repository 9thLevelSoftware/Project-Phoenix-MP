plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "org.example.simulatedset"
    compileSdk = 37
    defaultConfig {
        applicationId = "org.example.simulatedset"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
    buildFeatures { compose = true }
}
dependencies {
    implementation(project(":shared"))
    implementation("org.jetbrains.compose.foundation:foundation:1.12.2")
    implementation("androidx.activity:activity-compose:1.13.0")
}
