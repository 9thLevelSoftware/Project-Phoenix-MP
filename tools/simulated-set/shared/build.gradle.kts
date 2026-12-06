plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    android {
        namespace = "org.example.simulatedset.shared"
        compileSdk = 37
        minSdk = 26
        androidResources { enable = true }
        withHostTest { isIncludeAndroidResources = true }
    }
    iosSimulatorArm64 {
        binaries.framework {
            baseName = "SimulatedSetKit"
            isStatic = false
            binaryOption("bundleId", "org.example.simulatedset.kit")
        }
    }
    sourceSets {
        commonMain.dependencies {
            implementation("org.jetbrains.compose.runtime:runtime:1.12.2")
            implementation("org.jetbrains.compose.foundation:foundation:1.12.2")
            implementation("org.jetbrains.compose.ui:ui:1.12.2")
            implementation("org.jetbrains.compose.material3:material3:1.10.0-alpha05")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        getByName("androidHostTest").dependencies {
            implementation("org.robolectric:robolectric:4.17")
            implementation("org.jetbrains.compose.ui:ui-test-junit4:1.12.2")
            implementation("androidx.compose.ui:ui-test-manifest:1.12.1")
        }
    }
}
