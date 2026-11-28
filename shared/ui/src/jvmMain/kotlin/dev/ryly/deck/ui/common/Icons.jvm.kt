package dev.ryly.deck.ui.common

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

internal actual suspend fun fetchIconText(url: String): String? = withContext(Dispatchers.IO) {
    runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5000
        c.readTimeout = 10000
        try {
            if (c.responseCode != 200) null else c.inputStream.use { it.readNBytes(256 * 1024).decodeToString() }
        } finally {
            c.disconnect()
        }
    }.getOrNull()
}

internal actual suspend fun readIconCache(dir: String, name: String): String? = withContext(Dispatchers.IO) {
    runCatching { File(dir, "$name.svg").takeIf { it.isFile }?.readText() }.getOrNull()
}

internal actual suspend fun writeIconCache(dir: String, name: String, body: String) = withContext(Dispatchers.IO) {
    runCatching {
        val d = File(dir).apply { mkdirs() }
        val tmp = File(d, "$name.svg.tmp")
        tmp.writeText(body)
        tmp.renameTo(File(d, "$name.svg"))
    }
    Unit
}
