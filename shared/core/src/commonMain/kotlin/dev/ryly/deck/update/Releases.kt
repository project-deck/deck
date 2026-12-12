package dev.ryly.deck.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

// Deck's apps are released on GitHub Releases, one release per app, told apart by the tag's prefix:
// deck-v1.2.0 (Deck and the desktop app), keyboard-v1.2.0, tv-v1.2.0 (.github/workflows/release.yml).
// The apps list the repository's releases and keep their own. The release's notes (Markdown) are
// what the apps show as What's new.

/** Where the releases are. */
const val RELEASES_REPO = "project-deck/deck"

/** GitHub's list of releases, newest first. 100 is the most one page holds. */
const val RELEASES_URL = "https://api.github.com/repos/$RELEASES_REPO/releases?per_page=100"

/** [product]'s releases on GitHub, for a browser: a search for its name. */
fun releasesPage(product: Product): String =
    "https://github.com/$RELEASES_REPO/releases?q=${product.title.replace(" ", "+")}&expanded=true"

/** One of Deck's apps, as it's released. */
enum class Product(val tag: String, val title: String) {
    DECK("deck", "Deck"),
    KEYBOARD("keyboard", "Deck Keyboard"),
    TV("tv", "DeckTV");

    /** The Android app's file: Deck-1.2.0.apk, DeckKeyboard-1.2.0.apk, DeckTV-1.2.0.apk. */
    val apkPrefix: String get() = title.replace(" ", "") + "-"
}

data class ReleaseAsset(val name: String, val url: String, val size: Long, /** Lowercase hex, when GitHub gives one. */ val sha256: String?)

data class AppRelease(
    val version: String,
    /** Markdown. */
    val notes: String,
    val prerelease: Boolean,
    val assets: List<ReleaseAsset>,
) {
    /** The Android app's file for [product], if this release has one. */
    fun apk(product: Product): ReleaseAsset? =
        assets.firstOrNull { it.name.startsWith(product.apkPrefix) && it.name.endsWith(".apk") }
}

/**
 * [product]'s published releases from GitHub's release list [json], newest first. Drafts never
 * show up for apps; pre-releases are left out unless [prereleases].
 */
fun parseReleases(json: String, product: Product, prereleases: Boolean = false): List<AppRelease> {
    val list = runCatching { Json.parseToJsonElement(json) as? JsonArray }.getOrNull() ?: return emptyList()
    val prefix = product.tag + "-v"
    return list.mapNotNull { e ->
        val r = e as? JsonObject ?: return@mapNotNull null
        val tag = r.str("tag_name") ?: return@mapNotNull null
        if (!tag.startsWith(prefix) || r.bool("draft") == true) return@mapNotNull null
        val version = tag.removePrefix(prefix)
        if (Version.parse(version) == null) return@mapNotNull null
        val pre = r.bool("prerelease") == true
        if (pre && !prereleases) return@mapNotNull null
        val assets = (r["assets"] as? JsonArray).orEmpty().mapNotNull { a ->
            val o = a as? JsonObject ?: return@mapNotNull null
            ReleaseAsset(
                name = o.str("name") ?: return@mapNotNull null,
                url = o.str("browser_download_url") ?: return@mapNotNull null,
                size = (o["size"] as? JsonPrimitive)?.longOrNull ?: 0,
                sha256 = o.str("digest")?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
            )
        }
        AppRelease(version, r.str("body").orEmpty().trim(), pre, assets)
    }.sortedWith { a, b -> Version.compare(b.version, a.version) }
}

/** The releases newer than [current] and up to [upTo] (all, when null), newest first. */
fun List<AppRelease>.between(current: String, upTo: String? = null): List<AppRelease> = filter {
    Version.compare(it.version, current) > 0 && (upTo == null || Version.compare(it.version, upTo) <= 0)
}

/** A version like 1.2.0 or 1.2.0-beta.1. */
data class Version(val major: Int, val minor: Int, val patch: Int, val suffix: String?) {
    companion object {
        private val PATTERN = Regex("""v?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?""")

        fun parse(text: String): Version? = PATTERN.matchEntire(text.trim())?.destructured?.let { (a, b, c, s) ->
            Version(a.toInt(), b.toInt(), c.toInt(), s.ifEmpty { null })
        }

        /**
         * 1.2.0-beta.1 < 1.2.0 < 1.2.1. A dev build's name (1.2.0-dev) sorts before 1.2.0, like any
         * suffix. Text that isn't a version sorts first.
         */
        fun compare(a: String, b: String): Int {
            val x = parse(a)
            val y = parse(b)
            if (x == null || y == null) return (x != null).compareTo(y != null)
            x.major.compareTo(y.major).takeIf { it != 0 }?.let { return it }
            x.minor.compareTo(y.minor).takeIf { it != 0 }?.let { return it }
            x.patch.compareTo(y.patch).takeIf { it != 0 }?.let { return it }
            return when {
                x.suffix == y.suffix -> 0
                x.suffix == null -> 1
                y.suffix == null -> -1
                else -> x.suffix.compareTo(y.suffix)
            }
        }
    }
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
