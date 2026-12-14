import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// Firebase reads app/google-services.json (downloaded from the Firebase console).
// The plugin is applied only when the file exists, so the project still syncs and runs before
// Firebase is set up; in that case the app explains what is missing on the login screen.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
} else {
    logger.warn("app/google-services.json is missing: Firebase login and database are disabled until you add it.")
}

// Local settings live in local.properties (ignored by git).
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.example.cityexplorerchallenge"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.example.cityexplorerchallenge"
        minSdk = 34
        targetSdk = 36
        versionCode = 3
        versionName = "2.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Gemini model used by the AI guide (Firebase AI Logic). Can be changed in local.properties.
        buildConfigField(
            "String",
            "GEMINI_MODEL",
            "\"${localProperties.getProperty("GEMINI_MODEL", "gemini-3.8-flash")}\""
        )
        // Backup models, tried in order when the main one is overloaded (HTTP 503).
        buildConfigField(
            "String",
            "GEMINI_FALLBACK_MODELS",
            "\"${localProperties.getProperty("GEMINI_FALLBACK_MODELS", "gemini-3.6-flash,gemini-flash-latest")}\""
        )
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    testOptions {
        // android.* stubs return defaults in local unit tests instead of throwing.
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        // Some Google libraries are compiled with a newer Kotlin than the one bundled with AGP.
        // Their public API is plain Java, so reading their Kotlin metadata is not needed.
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.play.services.location)
    implementation(libs.okhttp)

    // Firebase: Authentication (accounts) + Cloud Firestore (cloud database, offline cache)
    // [FIREBASE] BoM: versiuni compatibile pentru toate bibliotecile Firebase
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.ai)                    // Gemini (AI guide), no API key in the app
    implementation(libs.firebase.appcheck.debug)        // App Check debug provider (emulator/testing)
    implementation(libs.kotlinx.serialization.json)     // JSON types used by firebase-ai
    implementation(libs.kotlinx.coroutines.play.services) // Task.await()

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
