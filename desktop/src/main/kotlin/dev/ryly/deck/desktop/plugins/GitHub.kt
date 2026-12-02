package dev.ryly.deck.desktop.plugins

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

// Plugins are published as GitHub releases. A release has the plugin's plugin.json (as an asset, or
// in the repository at the release's tag) and its files: an archive per platform
// (name-linux-x64.tar.gz, name-windows-x64.zip…), one for every platform (name-any.zip), or
// nothing, in which case the release's source code is the plugin (scripts that need no build).

/** "owner/repo" from what someone typed: "owner/repo", or a github.com link to it. */
fun parseRepo(text: String): String? {
    val t = text.trim().removeSuffix("/").removeSuffix(".git")
    val path = when {
        t.startsWith("https://github.com/", true) || t.startsWith("http://github.com/", true) -> t.substringAfter("github.com/")
        t.startsWith("github.com/", true) -> t.substringAfter("github.com/")
        else -> t
    }
    val parts = path.split('/')
    if (parts.size < 2) return null
    val (owner, repo) = parts
    val ok = Regex("^[A-Za-z0-9_.-]+$")
    return if (ok.matches(owner) && ok.matches(repo)) "$owner/$repo" else null
}

/** A release a plugin can be installed from. */
data class Release(
    val tag: String,
    val notes: String,
    val pkg: PluginPackage,
    /** Its files: a download URL and the name that says how to unpack it. */
    val archiveUrl: String,
    val archiveName: String,
)

/** The newest releases first, as GitHub lists them, or null when they haven't changed since [etag]. */
class ReleaseList(val releases: JsonArray, val etag: String?)

class GitHub(private val http: HttpClient = defaultClient()) {

    /** [repo]'s releases (newest first); null when [etag] says nothing changed. */
    suspend fun releases(repo: String, etag: String? = null): ReleaseList? = withContext(Dispatchers.IO) {
        val req = api("https://api.github.com/repos/$repo/releases?per_page=15").apply { etag?.let { header("If-None-Match", it) } }.build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
        when (resp.statusCode()) {
            304 -> null
            200 -> ReleaseList(Json.parseToJsonElement(resp.body()) as? JsonArray ?: JsonArray(emptyList()), resp.headers().firstValue("ETag").orElse(null))
            404 -> throw IOException("No such repository: $repo")
            403, 429 -> throw IOException("GitHub's limit on checks was reached; try again in an hour")
            else -> throw IOException("GitHub answered ${resp.statusCode()}")
        }
    }

    /**
     * The newest release of [repo] that runs here (not a draft or prerelease, an API this Deck has,
     * built for this platform), from [list]. Throws saying why when there's none.
     */
    suspend fun newest(repo: String, list: JsonArray): Release {
        var why = "It has no releases"
        var tried = 0
        for (e in list) {
            // A repository that isn't a plugin: don't fetch every release's files to find out.
            if (tried >= 3) break
            val r = e as? JsonObject ?: continue
            if (bool(r["draft"]) == true || bool(r["prerelease"]) == true) continue
            val tag = str(r["tag_name"]) ?: continue
            val assets = (r["assets"] as? JsonArray).orEmpty().mapNotNull { a ->
                val o = a as? JsonObject ?: return@mapNotNull null
                Asset(str(o["name"]) ?: return@mapNotNull null, str(o["browser_download_url"]) ?: return@mapNotNull null, (o["size"] as? JsonPrimitive)?.longOrNull ?: 0)
            }
            val pkg = try {
                readPackage(text(assets.find { it.name == "plugin.json" }?.url ?: "https://raw.githubusercontent.com/$repo/$tag/plugin.json"))
            } catch (e: Exception) {
                why = "It isn't a Deck plugin: its release $tag has no plugin.json"
                tried++
                continue
            }
            val problem = pkg.problem()
            if (problem != null) { why = problem; continue }
            val archive = pickArchive(assets)
            val (url, name) = archive?.let { it.url to it.name } ?: ((str(r["zipball_url"]) ?: continue) to "source.zip")
            return Release(tag, str(r["body"]).orEmpty().trim(), pkg, url, name)
        }
        throw IOException(why)
    }

    /** Downloads [url] to [to] (at most 300 MB). */
    suspend fun download(url: String, to: File) = withContext(Dispatchers.IO) {
        val resp = http.send(HttpRequest.newBuilder(URI(url)).header("User-Agent", AGENT).timeout(Duration.ofMinutes(5)).build(), HttpResponse.BodyHandlers.ofInputStream())
        if (resp.statusCode() != 200) { resp.body().close(); throw IOException("The download answered ${resp.statusCode()}") }
        resp.body().use { input ->
            to.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_DOWNLOAD) throw IOException("The plugin is too big")
                    out.write(buf, 0, n)
                }
            }
        }
    }

    private class Asset(val name: String, val url: String, val size: Long)

    /** This platform's archive, else one for every platform, else the only archive there is. */
    private fun pickArchive(assets: List<Asset>): Asset? {
        val archives = assets.filter { a -> ARCHIVE.any { a.name.lowercase().endsWith(it) } }
        val key = platformKey()
        return archives.find { key in it.name.lowercase() }
            ?: archives.find { "-any." in it.name.lowercase() || it.name.lowercase().startsWith("any.") }
            ?: archives.singleOrNull()?.takeIf { a -> PLATFORMS.none { it in a.name.lowercase() } }
    }

    private suspend fun text(url: String): String = withContext(Dispatchers.IO) {
        val resp = http.send(HttpRequest.newBuilder(URI(url)).header("User-Agent", AGENT).timeout(Duration.ofSeconds(20)).build(), HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() != 200) throw IOException("HTTP ${resp.statusCode()}")
        resp.body()
    }

    private fun api(url: String) = HttpRequest.newBuilder(URI(url))
        .header("Accept", "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28")
        .header("User-Agent", AGENT)
        .timeout(Duration.ofSeconds(20))

    private fun str(e: kotlinx.serialization.json.JsonElement?) = (e as? JsonPrimitive)?.contentOrNull
    private fun bool(e: kotlinx.serialization.json.JsonElement?) = (e as? JsonPrimitive)?.booleanOrNull

    companion object {
        const val AGENT = "Deck-desktop"
        const val MAX_DOWNLOAD = 300L * 1024 * 1024
        val ARCHIVE = listOf(".zip", ".tar.gz", ".tgz")
        val PLATFORMS = listOf("linux-", "macos-", "windows-")

        fun defaultClient(): HttpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .build()
    }
}
