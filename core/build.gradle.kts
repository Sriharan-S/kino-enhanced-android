// Kino's core without Android: protocol, clock sync, sync engine, theatre network and the screen session.
// Ported from the Windows client's Kino.Core; its tests run on the JVM.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

tasks.test {
    // Live tests run only with KINO_LIVE_THEATRE set (as on Windows); contract tests read KINO_PROTOCOL_DIR.
    environment("KINO_LIVE_THEATRE", System.getenv("KINO_LIVE_THEATRE") ?: "")
    environment("KINO_PROTOCOL_DIR", System.getenv("KINO_PROTOCOL_DIR") ?: "")
    testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
