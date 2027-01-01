plugins { alias(libs.plugins.kotlin.jvm) }

// Plain Kotlin, no Android: the garage, the wallet and the ohmigo / CEME HTTP clients.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    api(project(":core:common"))
    implementation(project(":core:voltaria"))
    testImplementation(libs.junit)
}
