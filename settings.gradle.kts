pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "RetroidDeck"

// Android deck (home app + macro pad)
include(":app")
// Desktop companion (Compose Multiplatform: Linux, macOS, Windows)
include(":desktop")
// Deck Keyboard: standalone gamepad-first keyboard (input method)
include(":keyboard")
// DeckTV: a launcher for Google TV, with Deck's design
include(":tv")
// Shared by the deck and the desktop (Kotlin Multiplatform: Android + JVM)
include(":shared:core") // deck model + layout rules, wire protocol (no UI)
include(":shared:ui")   // theme, widget drawing, grid geometry, icons and font (Compose)
