plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
}

// The Google Maps key stays out of the repository. It comes from the MAPS_API_KEY environment variable or,
// on a Mac, the login Keychain item "comma-maps-api-key". Without one the app builds with its offline map.
// Device tests always build without it, so they never spend against the key, and so does -Pkeyless, which the
// published builds use: a key pasted into the app then drives search and routes.
val testing = gradle.startParameter.taskNames.any { it.contains("AndroidTest") } || providers.gradleProperty("keyless").isPresent
val keychain = if (!System.getProperty("os.name").startsWith("Mac")) providers.provider { "" } else providers.exec {
    commandLine("sh", "-c", "security find-generic-password -s comma-maps-api-key -w 2>/dev/null || true")
}.standardOutput.asText.map { it.trim() }
val mapsKey = if (testing) "" else providers.environmentVariable("MAPS_API_KEY").orElse(keychain).getOrElse("")
// A key allowed only the Maps SDK for Android, which Google does not charge for, draws Google's map in a published
// build. It goes into the manifest alone, so search and routes never use it.
val build = providers.environmentVariable("BUILD_NUMBER").map { it.toInt() }.getOrElse(0).coerceAtLeast(1)
val tilesKey = mapsKey.ifEmpty { providers.environmentVariable("MAPS_TILES_KEY").getOrElse("") }

android {
    namespace = "app.comma"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.comma.companion"
        minSdk = 29
        targetSdk = 36
        // CI numbers each build, so an updater sees a newer version; a local build is 0.1.1.
        versionCode = build
        versionName = "0.1.$build"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += setOf("arm64-v8a", "x86_64") }
        buildConfigField("String", "MAPS_KEY", "\"$mapsKey\"")
        buildConfigField("boolean", "MAPS_TILES", "${tilesKey.isNotEmpty()}")
        manifestPlaceholders["mapsKey"] = tilesKey
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    androidResources { noCompress += listOf("glb", "filamat") }
    packaging.resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/versions/9/OSGI-INF/MANIFEST.MF")
    testOptions { animationsDisabled = true }
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.datastore:datastore:1.1.7")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("com.google.android.filament:filament-android:1.68.5")
    implementation("org.maplibre.gl:android-sdk:12.3.1")
    implementation("com.google.android.gms:play-services-maps:19.2.0")
    implementation("androidx.car.app:app:1.7.0")
    implementation("androidx.car.app:app-projected:1.7.0")
    // X25519 and ChaCha20-Poly1305 for the comma's Bluetooth link, the same on every Android version and in JVM tests.
    implementation("org.bouncycastle:bcprov-jdk18on:1.80.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// The golden tests read TurnPilot's status documents from a checkout beside this one. Declared as inputs, a new
// corpus or the TURNPILOT_FIXTURES switch reruns them rather than replaying a cached result.
tasks.withType<Test>().configureEach {
    inputs.files(fileTree(rootDir.resolve("../turnpilot/openpilot/turnpilot/nav/tests/fixtures/status")))
        .withPropertyName("turnpilotStatus").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("turnpilotFixtures", providers.environmentVariable("TURNPILOT_FIXTURES").orElse(""))
}

kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

val designCheck by tasks.registering(Exec::class) {
    group = "verification"
    description = "Check UI tokens, motion and copy limits."
    workingDir(rootDir)
    commandLine("python3", "tools/design_check.py")
}
tasks.named("check") { dependsOn(designCheck) }
