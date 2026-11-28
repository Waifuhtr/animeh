import java.net.URI
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// The backend address is configuration, not source. `local.properties` is
// git-ignored, so a developer's own WordPress URL never lands in a commit, and
// the value can be overridden per build without editing this file.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun setting(key: String, fallback: String): String =
    (localProperties.getProperty(key) ?: System.getenv(key) ?: fallback)

android {
    namespace = "com.animeh.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.animeh.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 13
        versionName = "0.7.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true

        // Shipped as a default the user can change in Settings, not as a
        // hard-coded endpoint: §5.3 of the migration design has the backend
        // moving hosts, and the app has to follow.
        buildConfigField(
            "String",
            "DEFAULT_API_BASE",
            "\"${setting("ANIMEH_API_BASE", "https://oyunceviri.riaslink.fun/wp-json/animeh/v1/")}\"",
        )

        // The site whose /oda/ links this build claims as its own.
        //
        // An App Link has to name a host at build time — there is no way to
        // declare "whatever server this install is pointed at" — so it is
        // derived from the API address, which is the same site in every
        // ordinary setup. ANIMEH_LINK_HOST overrides it for an install whose
        // links live somewhere else.
        //
        // Claiming it is only half of the handshake: Android verifies the
        // claim against /.well-known/assetlinks.json, which the plugin serves
        // once an operator has pasted this build's signing fingerprint. Until
        // then the link opens the web page, and its button opens the app.
        //
        // `URI` is imported rather than written as `java.net.URI`: inside a
        // Kotlin build script `java` already means Gradle's own java
        // extension, so the fully qualified name resolves to the wrong thing
        // and the script does not compile.
        val linkHost = setting(
            "ANIMEH_LINK_HOST",
            runCatching {
                URI(setting("ANIMEH_API_BASE", "https://oyunceviri.riaslink.fun/wp-json/animeh/v1/")).host
            }.getOrNull() ?: "oyunceviri.riaslink.fun",
        )
        manifestPlaceholders["roomLinkHost"] = linkHost
        // The same host, for building and reading AnimehTok's /tok/ links.
        buildConfigField("String", "LINK_HOST", "\"$linkHost\"")
    }

    signingConfigs {
        // Only configured when a keystore is actually present, so a debug
        // build on a fresh clone does not fail asking for one.
        val storeFilePath = setting("ANIMEH_KEYSTORE", "")
        if (storeFilePath.isNotBlank() && file(storeFilePath).exists()) {
            create("release") {
                storeFile = file(storeFilePath)
                storePassword = setting("ANIMEH_KEYSTORE_PASSWORD", "")
                keyAlias = setting("ANIMEH_KEY_ALIAS", "")
                keyPassword = setting("ANIMEH_KEY_PASSWORD", "")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false

            /*
             * Not debuggable, despite the name.
             *
             * This is the variant that gets installed on a phone: `release`
             * needs a keystore and there is not one here, so `debug` is the
             * build whose speed anyone actually experiences — and a debuggable
             * APK is never properly compiled. ART keeps every method
             * interpretable so a debugger could attach, ignores the baseline
             * profiles that ship inside the Compose libraries, and Compose's
             * own runtime carries the bookkeeping the layout inspector reads.
             * None of that is free, and all of it is paid on every frame.
             *
             * What it costs is attaching a debugger or the layout inspector to
             * this build. Nothing in this project does either — the APK goes
             * from the build Space to a phone. A developer who needs them can
             * flip this line back for the length of a session.
             */
            isDebuggable = false

            // Signed with the project's fixed key when one is configured (CI
            // has it as secrets), so every APK has the same fingerprint: an
            // update installs over the last one, and App Links can be
            // verified against /.well-known/assetlinks.json. Without a key —
            // a fresh clone — the machine's own debug key is used as before.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // java.time on API 24: the player's duration formatting uses it, and
        // desugaring is cheaper than a parallel implementation.
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=kotlin.RequiresOptIn",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
        )
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.retrofit)
    implementation(libs.retrofit.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.okhttp.dnsoverhttps)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)

    // No google-services plugin and no google-services.json. Firebase is
    // configured at runtime from what the server reports, for the same reason
    // the server address is: pointing the app at a different project should
    // not need a new build, and an APK that refuses to compile without a file
    // only the site owner has is an APK nobody else can build.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.database)
    implementation(libs.firebase.messaging)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.work.runtime)

    implementation(libs.coil.compose)
    implementation(libs.coil.gif)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource.okhttp)
    // The feed's disk cache. Both arrive with media3-exoplayer anyway; named
    // here so the classpath does not depend on that staying true.
    implementation(libs.media3.datasource)
    implementation(libs.media3.database)
    // Re-encoding and trimming a picked video before it is uploaded.
    // media3-effect carries the Presentation that resizes it. Both arrive with
    // media3-exoplayer anyway; named here so the classpath does not depend on
    // that staying true.
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.media3.common)

    // AnimehTok in-app camera (plan E1).
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.video)
    implementation(libs.camerax.view)

    // Importing a novel from a PDF: its words and its pictures, on the
    // phone, so the result can be read and corrected before it is sent.
    implementation(libs.pdfbox.android)

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // The design gallery runs the whole app under Hilt against a fake server.
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
