plugins { alias(libs.plugins.kotlin.jvm) }

// Plain Kotlin, no Android: shared by the three apps and reusable from an iOS app later.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    api(libs.serialization.json)
    testImplementation(libs.junit)
}
