import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * Release signing comes from private/keystore.properties (git-ignored) or, on CI, from the
 * DOORBOARD_KEYSTORE / DOORBOARD_KEYSTORE_PASSWORD / DOORBOARD_KEY_ALIAS / DOORBOARD_KEY_PASSWORD
 * environment variables. Without either, release builds are left unsigned.
 */
val signingProps = Properties().apply {
    val f = rootProject.file("private/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(prop: String, env: String): String? = signingProps.getProperty(prop) ?: System.getenv(env)

android {
    namespace = "doorboard.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.biostatisticalmachinelearning.doorboard"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.2.3"
    }

    signingConfigs {
        val store = signingValue("storeFile", "DOORBOARD_KEYSTORE")
        if (store != null) {
            create("release") {
                storeFile = rootProject.file(store)
                storePassword = signingValue("storePassword", "DOORBOARD_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "DOORBOARD_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "DOORBOARD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // Dev builds install alongside the release: separate app, separate settings.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev"
            resValue("string", "app_name", "DoorBoard dev")
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            resValue("string", "app_name", "DoorBoard")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
