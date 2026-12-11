// Versions and signing for the apps. app/, desktop/, keyboard/ and tv/ apply this file and read
// the values it puts in `extra`.
//
// Each product is released from a git tag: deck-v1.2.0 (Deck and the desktop app, always together),
// keyboard-v1.2.0 and tv-v1.2.0. The release workflow passes the tag's version as
// -PreleaseVersion=1.2.0. Every other build is a dev build, named after the product's last tag
// ("1.2.0-dev").
//
// versionCode is the number of commits, so it only goes up: dev builds and releases install over
// each other in order, and all three Android apps share it.
//
// Release builds are signed with the release key, from DECK_KEYSTORE_* environment variables (CI)
// or keystore.properties at the repo root (storeFile, storePassword, keyAlias, keyPassword; a relative
// storeFile is relative to it). Without one, dev builds use the debug key, and a release fails rather
// than ship with the wrong key.

val product = when (project.name) {
    "app", "desktop" -> "deck"
    else -> project.name
}

fun git(vararg args: String): String? = runCatching {
    providers.exec {
        commandLine("git", *args)
        workingDir = rootDir
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim().ifEmpty { null }
}.getOrNull()

val semver = Regex("""\d+\.\d+\.\d+(-[0-9A-Za-z.-]+)?""")
val releaseVersion = providers.gradleProperty("releaseVersion").orNull?.removePrefix("v")
if (releaseVersion != null && !semver.matches(releaseVersion)) {
    throw GradleException("releaseVersion must look like 1.2.0 or 1.2.0-beta.1, not '$releaseVersion'")
}
val lastTag = git("describe", "--tags", "--abbrev=0", "--match", "$product-v*")?.removePrefix("$product-v")
val versionName = releaseVersion ?: "${lastTag ?: "0.0.0"}-dev"

extra["deckRelease"] = releaseVersion != null
extra["deckVersionName"] = versionName
// Desktop installers want only numbers (MAJOR.MINOR.PATCH).
extra["deckVersionNumber"] = versionName.substringBefore('-')
extra["deckVersionCode"] = git("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1

val keystore: Map<String, String>? = run {
    val env = System.getenv("DECK_KEYSTORE")
    if (!env.isNullOrEmpty()) {
        fun need(name: String) = System.getenv(name)?.takeIf { it.isNotEmpty() } ?: throw GradleException("DECK_KEYSTORE is set but $name isn't")
        return@run mapOf(
            "storeFile" to File(env).absolutePath,
            "storePassword" to need("DECK_KEYSTORE_PASSWORD"),
            "keyAlias" to need("DECK_KEY_ALIAS"),
            "keyPassword" to need("DECK_KEY_PASSWORD"),
        )
    }
    // A git worktree uses the main checkout's, so its builds install over the main one's.
    val mainCheckout = git("rev-parse", "--path-format=absolute", "--git-common-dir")?.let { File(it).parentFile }
    val file = listOfNotNull(rootDir, mainCheckout).map { File(it, "keystore.properties") }.firstOrNull { it.exists() }
        ?: return@run null
    val props = java.util.Properties().apply { file.inputStream().use { load(it) } }
    fun need(name: String) = props.getProperty(name)?.takeIf { it.isNotEmpty() } ?: throw GradleException("keystore.properties has no $name")
    mapOf(
        "storeFile" to File(need("storeFile")).let { if (it.isAbsolute) it else File(file.parentFile, it.path) }.absolutePath,
        "storePassword" to need("storePassword"),
        "keyAlias" to need("keyAlias"),
        "keyPassword" to need("keyPassword"),
    )
}
// Only when this app's release is being built: every module is configured for any task.
val buildsRelease = gradle.startParameter.taskNames.any { task ->
    "Release" in task && (!task.startsWith(":") || task.startsWith("${project.path}:"))
}
if (releaseVersion != null && keystore == null && project.name != "desktop" && buildsRelease) {
    throw GradleException("A release needs the release key: set DECK_KEYSTORE (and its password variables) or add keystore.properties")
}
extra["deckKeystore"] = keystore
