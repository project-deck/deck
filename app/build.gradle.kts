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

android {
    namespace = "dev.ryly.deck"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.ryly.deck"
        minSdk = 33
        targetSdk = 36
        versionCode = deckVersionCode
        versionName = deckVersionName
        // Only builds made from a release tag check for updates: a dev build is newer than any release.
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
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // The release key, or the debug key when there's none (dev builds only: a release fails without it).
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        create("dev") {
            initWith(getByName("release"))
            isDebuggable = false
            isMinifyEnabled = false
            isShrinkResources = false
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
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("com.materialkolor:material-kolor:5.0.1")

    // Shared with desktop/: model, protocol, theme and widget drawing (shared/).
    implementation(project(":shared:ui"))
    implementation("com.squareup.okhttp3:okhttp:5.5.1")

    // Shizuku: adb-level shell without root (sys/ShizukuShell.kt). Optional at runtime.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
