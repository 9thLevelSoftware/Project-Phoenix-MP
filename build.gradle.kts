// Top-level build file for Project Phoenix - Multiplatform
plugins {
    // Android plugins - apply false to configure in submodules
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false

    // Kotlin plugins
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.parcelize) apply false

    // Compose Multiplatform
    alias(libs.plugins.compose.multiplatform) apply false

    // SQLDelight
    alias(libs.plugins.sqldelight) apply false
}

allprojects {
    // Common configuration for all projects
    tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
        systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
    }

    configurations.all {
        resolutionStrategy.dependencySubstitution {
            substitute(module("com.juul.kable:kable-core-android"))
                .using(project(":third_party:kable-core-android-patched"))
                .because("Phoenix #333: keep Kable's Android queue/callback path but use the machine's legacy GATT write shape")
            substitute(module("com.juul.kable:kable-core-android-debug"))
                .using(project(":third_party:kable-core-android-patched"))
                .because("Phoenix #333: debug Android variant must use the same patched Kable write path")
        }
    }
}
