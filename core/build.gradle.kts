plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

tasks.test {
    // Live API tests read SF511_API_KEY and skip themselves when it is absent.
    environment("SF511_API_KEY", providers.environmentVariable("SF511_API_KEY").orElse("").get())
    environment("DOORBOARD_LIVE_TESTS", providers.environmentVariable("DOORBOARD_LIVE_TESTS").orElse("").get())
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
