plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The one number to change for a release. The tag is renovaveis-v<this>.
val appVersion = "0.1.0"

android {
    namespace = "net.renovaveis.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "net.renovaveis.app"
        minSdk = 29
        targetSdk = 37
        versionCode = appVersion.split(".").map(String::toInt).let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }
        versionName = appVersion
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        debug { applicationIdSuffix = ".debug" }
        // What testers install: minified and non-debuggable like release, under its own id so it
        // never blocks the signed release and does not trip Play Protect's debuggable-APK warning.
        create("prototipo") {
            initWith(getByName("release"))
            applicationIdSuffix = ".prototipo"
            versionNameSuffix = "-prototipo"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
}

// Ultraleve: no location, no LiteRT, no core:oop, no core:network, no core:pricing.
dependencies {
    implementation(project(":ui-kit"))
    implementation(project(":core:voltaria"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.compose)
}
