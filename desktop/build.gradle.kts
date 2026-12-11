plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose")
}

// Version, the same as Deck's (gradle/release.gradle.kts).
apply(from = rootProject.file("gradle/release.gradle.kts"))
val deckVersionNumber = extra["deckVersionNumber"] as String

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

dependencies {
    implementation(project(":shared:ui"))
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.13.0-rc01")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("com.materialkolor:material-kolor:5.0.1")

    // Server side of the deck link: TLS WebSocket + mDNS advertising.
    implementation("io.ktor:ktor-server-netty:3.6.1")
    implementation("io.ktor:ktor-server-websockets:3.6.1")
    implementation("io.ktor:ktor-network-tls-certificates:3.6.1")
    implementation("org.jmdns:jmdns:3.6.5")
    implementation("org.slf4j:slf4j-simple:2.0.17")

    // Native calls (uinput ioctl on Linux).
    implementation("net.java.dev.jna:jna:5.19.1")
    // Tray: a StatusNotifierItem + dbusmenu on the session bus (native GNOME/KDE menus).
    implementation("com.github.hypfvieh:dbus-java-core:5.2.2")
    implementation("com.github.hypfvieh:dbus-java-transport-native-unixsocket:5.2.2")
}

compose.desktop {
    application {
        mainClass = "dev.ryly.deck.desktop.MainKt"
        jvmArgs += listOf(
            "-Dorg.slf4j.simpleLogger.defaultLogLevel=warn",
            // macOS: the title bar follows the system's light or dark mode (ignored elsewhere).
            "-Dapple.awt.application.appearance=system",
        )
        nativeDistributions {
            // Linux: `createDistributable` makes a plain app folder (bin/Deck). How it's
            // distributed comes later. No installer formats on purpose.
            packageName = "Deck"
            packageVersion = deckVersionNumber
            // Windows shows Deck.exe's description as its name (Task Manager, Startup apps, the
            // volume mixer), so there it's just the name.
            description = if (System.getProperty("os.name").startsWith("Windows")) "Deck" else "Desktop companion for the Deck macro pad"
            modules("java.naming", "jdk.unsupported", "java.management", "jdk.security.auth", "java.net.http")
            // macOS: `createDistributable` makes Deck.app. No installer formats here either.
            macOS {
                bundleID = "dev.ryly.deck.desktop"
                dockName = "Deck"
                // jpackage rejects a version starting with 0 on macOS.
                packageVersion = deckVersionNumber.takeUnless { it.startsWith("0.") } ?: "1.0.0"
                iconFile.set(project.file("icon.icns"))
            }
            // Windows: `createDistributable` makes a Deck folder with Deck.exe. No installer either.
            windows {
                iconFile.set(project.file("icon.ico"))
            }
        }
    }
}
