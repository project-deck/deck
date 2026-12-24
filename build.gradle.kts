plugins {
    id("com.android.application") version "9.5.2" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("com.android.kotlin.multiplatform.library") version "9.5.2" apply false
    id("org.jetbrains.kotlin.multiplatform") version "2.4.21" apply false
    id("org.jetbrains.kotlin.jvm") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21" apply false
    id("org.jetbrains.compose") version "1.13.0-rc01" apply false
}

// ./deck sets this to build in RAM and spare the SSD. Without it, builds go to the usual build folders.
// The desktop app always does: it runs from its build folder, and can start at login from there.
providers.gradleProperty("deck.buildRoot").orNull?.let { folder ->
    allprojects { if (name != "desktop") layout.buildDirectory = file("$folder/$name") }
}
