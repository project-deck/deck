plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin {
    android {
        namespace = "dev.ryly.deck.ui.common"
        compileSdk = 37
        minSdk = 33
        androidResources { enable = true }
    }
    jvm()
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "kotlin.time.ExperimentalTime",
        )
    }
    targets.all {
        compilations.all {
            compileTaskProvider.configure {
                (compilerOptions as? org.jetbrains.kotlin.gradle.dsl.KotlinJvmCompilerOptions)?.jvmTarget?.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            }
        }
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":shared:core"))
            api("org.jetbrains.compose.runtime:runtime:1.13.0-rc01")
            api("org.jetbrains.compose.foundation:foundation:1.13.0-rc01")
            api("org.jetbrains.compose.ui:ui:1.13.0-rc01")
            api("org.jetbrains.compose.components:components-resources:1.13.0-rc01")
            api("org.jetbrains.compose.material3:material3:1.13.0-rc01")
            api("androidx.graphics:graphics-shapes:1.1.0")
            api("com.materialkolor:material-kolor:5.0.1")
        }
        // BackHandler, for the shared popup (Overlay).
        androidMain.dependencies {
            implementation("androidx.activity:activity-compose:1.13.0")
        }
    }
}

// Icons and font live here (composeResources), so the deck and the desktop draw the same ones.
compose.resources {
    publicResClass = true
    packageOfResClass = "dev.ryly.deck.res"
    generateResClass = always
}
