plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

import java.util.Properties

// Load keystore credentials from keystore.properties (git-ignored)
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
}

// Load version info from version.properties (versionCode auto-increments on release builds)
val versionPropertiesFile = rootProject.file("version.properties")
val versionProps = Properties()
if (versionPropertiesFile.exists()) {
    versionPropertiesFile.inputStream().use { versionProps.load(it) }
}
val appVersionCode = (versionProps.getProperty("versionCode") ?: "1").toInt()
val appVersionName = versionProps.getProperty("versionName") ?: "1.0.0"

android {
    namespace = "com.umbrella.redqueen"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.umbrella.redqueen"
        minSdk = 26
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            isJniDebuggable = false
            isCrunchPngs = true
            lint {
                checkReleaseBuilds = false
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Core Android
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.activity:activity-ktx:1.8.1")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("com.google.android.material:material:1.10.0")

    // Networking - OkHttp for Hermes server API calls
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // JSON parsing
    implementation("org.json:json:20231013")

    // Coroutines for async operations
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // Lifecycle-aware components
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.6.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.6.2")

    // Splash screen
    implementation("androidx.core:core-splashscreen:1.0.1")
}

// ── Custom release build tasks ──

/**
 * incrementVersionCode — Bumps versionCode in version.properties before release builds.
 * The built APK gets the current code; the file is ready with the next code for the next build.
 */
tasks.register("incrementVersionCode") {
    group = "redqueen"
    description = "Increment versionCode in version.properties for the next release build"

    doLast {
        if (!versionPropertiesFile.exists()) {
            versionPropertiesFile.writeText("versionCode=2\nversionName=1.0.0\n")
            println("✓ version.properties created with versionCode=2")
            return@doLast
        }
        val currentCode = versionProps.getProperty("versionCode", "1").toInt()
        val nextCode = currentCode + 1
        versionProps.setProperty("versionCode", nextCode.toString())
        versionPropertiesFile.writer().use { versionProps.store(it, "Red Queen App — Version tracking") }
        println("✓ versionCode incremented: $currentCode → $nextCode (next build will use $nextCode)")
    }
}

/**
 * validateReleaseKeystore — Runs before any release build to verify
 * the keystore is properly configured. Blocks the build if not ready.
 */
tasks.register("validateReleaseKeystore") {
    group = "redqueen"
    description = "Verify keystore is configured before release builds"

    doLast {
        if (!keystorePropertiesFile.exists()) {
            throw GradleException(
                "keystore.properties not found in project root.\n" +
                "Create it from the template and fill in your keystore credentials.\n" +
                "Then generate the keystore with: keytool -genkey -v -keystore redqueen-release.keystore ..."
            )
        }
        val storeFile = rootProject.file(keystoreProperties["storeFile"] as? String ?: "")
        if (!storeFile.exists()) {
            throw GradleException(
                "Keystore file not found: ${storeFile.absolutePath}\n" +
                "Generate it with:\n" +
                "  keytool -genkey -v -keystore redqueen-release.keystore -alias redqueen -keyalg RSA -keysize 2048 -validity 10000 -storetype JKS"
            )
        }
        val storePass = keystoreProperties["storePassword"] as? String ?: ""
        val keyPass = keystoreProperties["keyPassword"] as? String ?: ""
        if (storePass == "CHANGE_ME_STORE_PASSWORD" || storePass.isBlank()
            || keyPass == "CHANGE_ME_KEY_PASSWORD" || keyPass.isBlank()) {
            throw GradleException(
                "keystore.properties has placeholder or blank passwords.\n" +
                "Replace CHANGE_ME_STORE_PASSWORD and CHANGE_ME_KEY_PASSWORD with real values."
            )
        }
        println("✓ Keystore validated: ${storeFile.name}")
    }
}

// Increment versionCode before any release build (assures unique codes across releases)
tasks.named("validateReleaseKeystore") { dependsOn("incrementVersionCode") }

// Wire validation as a dependency — blocks any release build without a valid keystore
afterEvaluate {
    tasks.named("assembleRelease") { dependsOn("validateReleaseKeystore") }
    tasks.named("bundleRelease") { dependsOn("validateReleaseKeystore") }
}

/**
 * buildSignedRelease — One-command signed release build.
 * Assembles APK + AAB, copies both to releases/ with versioned filenames.
 *
 * Usage: gradlew buildSignedRelease
 */
tasks.register("buildSignedRelease") {
    group = "redqueen"
    description = "Build signed release APK + AAB and copy to releases/"

    dependsOn("assembleRelease", "bundleRelease")

    doLast {
        val versionName = android.defaultConfig.versionName
        val versionCode = android.defaultConfig.versionCode
        val releasesDir = rootProject.file("releases")
        releasesDir.mkdirs()

        val appName = "RedQueenApp"
        val apkFile = file("build/outputs/apk/release/app-release.apk")
        val aabFile = file("build/outputs/bundle/release/app-release.aab")

        if (apkFile.exists()) {
            val destName = "${appName}-v${versionName}-${versionCode}.apk"
            apkFile.copyTo(File(releasesDir, destName), overwrite = true)
            println("✓ APK copied: releases/${destName}")
        }

        if (aabFile.exists()) {
            val destName = "${appName}-v${versionName}-${versionCode}.aab"
            aabFile.copyTo(File(releasesDir, destName), overwrite = true)
            println("✓ AAB copied: releases/${destName}")
        }

        println()
        println("═══ Release build complete ═══")
        println("Output: ${releasesDir.absolutePath}")
    }
}

/**
 * assembleSignedRelease — Quick APK-only signed build.
 *
 * Usage: gradlew assembleSignedRelease
 */
tasks.register("assembleSignedRelease") {
    group = "redqueen"
    description = "Build signed release APK only and copy to releases/"

    dependsOn("assembleRelease")

    doLast {
        val versionName = android.defaultConfig.versionName
        val apkFile = file("build/outputs/apk/release/app-release.apk")
        val releasesDir = rootProject.file("releases")
        releasesDir.mkdirs()

        if (apkFile.exists()) {
            val destName = "RedQueenApp-v${versionName}.apk"
            apkFile.copyTo(File(releasesDir, destName), overwrite = true)
            println("✓ APK: releases/${destName}")
        }
    }
}
