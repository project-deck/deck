plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Version and release key (gradle/release.gradle.kts).
apply(from = rootProject.file("gradle/release.gradle.kts"))
val deckVersionCode = extra["deckVersionCode"] as Int
val deckVersionName = extra["deckVersionName"] as String
val deckRelease = extra["deckRelease"] as Boolean
@Suppress("UNCHECKED_CAST")
val deckKeystore = extra["deckKeystore"] as Map<String, String>?

// Deck Keyboard: a standalone, gamepad-first keyboard (input method) that goes with Deck.
android {
    namespace = "dev.ryly.deck.keyboard"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.ryly.deck.keyboard"
        minSdk = 33
        targetSdk = 36
        versionCode = deckVersionCode
        versionName = deckVersionName
        // Release builds link to updates (SettingsActivity's About). Never INTERNET: Deck updates
        // the keyboard, or the user does, from GitHub.
        buildConfigField("boolean", "UPDATES", deckRelease.toString())
    }

    signingConfigs {
        if (deckKeystore != null) create("release") {
            storeFile = file(deckKeystore.getValue("storeFile"))
            storePassword = deckKeystore.getValue("storePassword")
            keyAlias = deckKeystore.getValue("keyAlias")
            keyPassword = deckKeystore.getValue("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // The release key, or the debug key when there's none (dev builds only: a release fails without it).
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // Unlike Deck's dev build, this one is minified too: the keyboard stays in memory all
        // the time, and unminified code takes about 20 MB of it.
        create("dev") {
            initWith(getByName("release"))
            isDebuggable = false
            matchingFallbacks += listOf("release")
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")

    // Deck's theme, font and focus ring, so the keyboard looks like Deck.
    implementation(project(":shared:ui"))
}
