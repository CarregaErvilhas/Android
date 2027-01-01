plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Same application id and signing key as the current Cabo Solto app: updates install over it.
// The one number to change for a release. The tag is cabosolto-v<this>.
// Kept below the released 0.9.0 on purpose: this skeleton has no trip service yet and must not
// install over the existing app. Raise it only in the PR that ports the trip radar (MIGRATION.md).
val appVersion = "0.0.1"

android {
    namespace = "com.ocarroeletrico.cabosolto"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "com.ocarroeletrico.cabosolto"
        minSdk = 29
        targetSdk = 37
        versionCode = appVersion.split(".").map(String::toInt).let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }
        versionName = appVersion
        manifestPlaceholders["cleartext"] = "false"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        debug { applicationIdSuffix = ".debug" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    implementation(project(":ui-kit"))
    implementation(project(":core:network"))
    implementation(project(":core:oop"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.compose)
}
