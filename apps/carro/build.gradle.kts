plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The one number to change for a release. The tag is carro-v<this>.
val appVersion = "0.1.0"

android {
    namespace = "com.ocarroeletrico.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "com.ocarroeletrico.app"
        minSdk = 29
        targetSdk = 37
        // 1.2.3 is 10203: Android only installs an update with a higher number.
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
    packaging {
        jniLibs.useLegacyPackaging = true
        jniLibs.excludes += listOf("lib/x86/**", "lib/x86_64/**")
    }
}

dependencies {
    implementation(project(":ui-kit"))
    implementation(project(":core:voltaria"))
    implementation(project(":core:network"))
    implementation(project(":core:pricing"))
    implementation(project(":core:oop"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.compose)
    // Offline face and plate checks before a photo goes to olh'o'posto. No Google Play Services.
    implementation(libs.litert)
}
