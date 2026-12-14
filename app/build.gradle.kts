import com.android.build.api.variant.FilterConfiguration

// The one place the app's version lives (gradle.properties: kinoVersion=MAJOR.MINOR.PATCH, optionally -beta.N).
// Releases are tagged v<version>; the release workflow refuses a tag that doesn't match.
val kinoVersion = providers.gradleProperty("kinoVersion").get()
val versionParts = Regex("""^(\d+)\.(\d+)\.(\d+)""").find(kinoVersion)!!.groupValues.drop(1).map { it.toInt() }
val baseVersionCode = versionParts[0] * 10000 + versionParts[1] * 100 + versionParts[2]

// Release APKs, one per processor type (as Windows has one installer per architecture); debug stays one APK.
val abis = listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
val buildingRelease = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "me.sriharan.kino"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "me.sriharan.kino"
        minSdk = 26
        targetSdk = 37
        versionCode = baseVersionCode * 10
        versionName = kinoVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // GIF search's GIPHY key comes with the build, from the GIPHY_API_KEY repository secret (CI passes it as
        // KINO_GIPHY_API_KEY; owner decision 2026-12-08). Without it (local and fork builds) there is no GIF search.
        val giphyKey = System.getenv("KINO_GIPHY_API_KEY").orEmpty().trim()
        buildConfigField("String", "GIPHY_API_KEY", "\"" + giphyKey.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
    }

    // Signed only when CI provides the key (GitHub secrets, see the release workflow); otherwise the release is unsigned.
    val keystore = System.getenv("KINO_KEYSTORE")?.let(::file)?.takeIf { it.exists() }
    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = keystore
                storePassword = System.getenv("KINO_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KINO_KEY_ALIAS")
                keyPassword = System.getenv("KINO_KEY_PASSWORD")
            }
        }
    }

    splits {
        abi {
            isEnable = buildingRelease
            reset()
            include(*abis.toTypedArray())
            isUniversalApk = false
        }
    }

    buildTypes {
        release {
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        // NewPipe Extractor uses Java APIs newer than Android 8 has (java.time, java.nio.file): desugared, as NewPipe does.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // JVM tests render Compose screens with Robolectric (native graphics) for the screenshot tests.
    testOptions { unitTests.isIncludeAndroidResources = true }
}

kotlin { jvmToolchain(21) }

// Each processor type's APK gets its own version code (base × 10 + its place in [abis] + 1), so a phone always takes
// the update for its own type.
androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val abi = output.filters.find { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
            if (abi != null) output.versionCode.set(baseVersionCode * 10 + abis.indexOf(abi) + 1)
        }
    }
}

// Screenshot tests (ScreenshotTest) write PNGs to app/build/screenshots; Roborazzi records only when asked.
tasks.withType<Test>().configureEach {
    systemProperty("roborazzi.test.record", "true")
    systemProperty("robolectric.graphicsMode", "NATIVE")
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.libmpv)
    // Native YouTube (docs §15.6): NewPipe Extractor (GPL-3.0-or-later) finds the streams libmpv plays.
    implementation(libs.newpipe.extractor)
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
    // Chat GIFs (wiki Reference-Chat-and-Notices §3.4, §5, §7.5): animated, loaded with the app's OkHttp client.
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.coil.network.okhttp)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    // Window size classes, posture and the lobby's two panes (wiki Reference-Android-Design §1, §3.2), and Navigation (§4).
    implementation(libs.compose.material3.adaptive)
    implementation(libs.compose.material3.adaptive.layout)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.coil.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
