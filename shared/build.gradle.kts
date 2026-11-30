// Code shared by the Android app and the iPhone app: pure logic with no Android or iOS calls in it.
// commonTest runs on the JVM here (testAndroidHostTest) and on the iPhone simulator on the Mac build (iosSimulatorArm64Test).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
}

kotlin {
    androidLibrary {
        namespace = "com.rishabh.clockdown.shared"
        compileSdk = 37
        minSdk = 26
        withHostTestBuilder {}
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework { baseName = "Shared"; isStatic = true }
    }
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.datetime)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
