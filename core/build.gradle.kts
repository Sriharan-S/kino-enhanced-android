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
    // Inputs, so changing the theatre or the protocol folder reruns the tests instead of "up to date".
    inputs.property("liveTheatre", System.getenv("KINO_LIVE_THEATRE") ?: "")
    inputs.property("protocolDir", System.getenv("KINO_PROTOCOL_DIR") ?: "")
    environment("KINO_PROTOCOL_DIR", System.getenv("KINO_PROTOCOL_DIR") ?: "")
    testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
