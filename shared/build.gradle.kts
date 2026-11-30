// Code shared by the Android app and the iPhone app: pure logic with no Android or iOS calls in it.
// commonTest runs on the JVM here (testAndroidHostTest) and on the iPhone simulator on the Mac build (iosSimulatorArm64Test).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    android {
        namespace = "com.rishabh.clockdown.shared"
        compileSdk = 37
        minSdk = 26
        withHostTestBuilder {}
        androidResources.enable = true // the shared font (composeResources) has to reach the Android app
    }
    // iosX64: the iPhone simulator on Intel Macs, which is where the cloud check runs (GitHub's Apple Silicon Macs are often full).
    listOf(iosArm64(), iosSimulatorArm64(), iosX64()).forEach {
        it.binaries.framework { baseName = "Shared"; isStatic = true }
    }
    sourceSets {
        commonMain.dependencies {
            // Shared screens: Compose Multiplatform. On Android these resolve to the app's own (newer) androidx Compose.
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(libs.compose.lifecycle.runtime) // resume events (re-check Moodle after an upload); Compose Multiplatform 1.10.3's own version
            implementation(libs.compose.material.icons.core) // the same icons as the app's (androidx material-icons-core on Android)
            api(libs.kotlinx.datetime)
            implementation(libs.kotlinx.serialization.json) // reading Amizone's JSON (no compiler plugin needed)
            api(libs.androidx.room.common) // Room's annotations on Event; the Android database itself is in the app
        }
        androidMain.dependencies {
            // The app's own Material 3 (1.5 alpha), where the expressive motion is public; same version, nothing new for the app.
            implementation(libs.androidx.compose.material3)
            implementation(libs.androidx.activity.compose) // the back gesture (PlatformBack); the app's own version
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

compose.resources {
    packageOfResClass = "com.rishabh.clockdown.shared"
}
