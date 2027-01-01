plugins { alias(libs.plugins.kotlin.jvm) }

// Plain Kotlin, no Android: chargers.json, live status, usage shards, grid cells and maps.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    api(project(":core:common"))
    testImplementation(libs.junit)
}
