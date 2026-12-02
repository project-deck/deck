package dev.ryly.deck.desktop.plugins

import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

// Unpacking a plugin's release: .zip, .tar.gz or .tgz. Nothing may land outside the target folder,
// and when everything is in one top folder (as GitHub's source archives are), that folder's
// contents are what's kept.

/** Stops a release that unpacks to something huge. */
private const val MAX_UNPACKED = 1L shl 30

/** Unpacks [archive] (named [name], which says its format) into [dest], which must be empty or missing. */
fun unpack(archive: File, name: String, dest: File) {
    dest.mkdirs()
    val n = name.lowercase()
    archive.inputStream().buffered().use { input ->
        when {
            n.endsWith(".zip") -> unzip(input, dest)
            n.endsWith(".tar.gz") || n.endsWith(".tgz") -> untar(GZIPInputStream(input), dest)
            n.endsWith(".tar") -> untar(input, dest)
            else -> throw IOException("Can't unpack $name (use .zip or .tar.gz)")
        }
    }
    flattenSingleFolder(dest)
}

private fun target(dest: File, entry: String): File {
    val f = File(dest, entry).canonicalFile
    // "./" is the folder itself, which is fine.
    if (f != dest.canonicalFile && !f.path.startsWith(dest.canonicalPath + File.separator)) throw IOException("The archive has a path outside its folder: $entry")
    return f
}

private fun unzip(input: InputStream, dest: File) {
    var total = 0L
    ZipInputStream(input).use { zip ->
        while (true) {
            val e = zip.nextEntry ?: break
            val f = target(dest, e.name)
            if (e.isDirectory) { f.mkdirs(); continue }
            f.parentFile.mkdirs()
            f.outputStream().use { out -> total += copyLimited(zip, out, MAX_UNPACKED - total) }
        }
    }
}

/** A tar stream: regular files and folders (links and the rest are skipped), keeping the executable bit. */
private fun untar(raw: InputStream, dest: File) {
    val input = BufferedInputStream(raw)
    val header = ByteArray(512)
    var total = 0L
    var longName: String? = null
    while (true) {
        if (!readFully(input, header)) break
        if (header.all { it == 0.toByte() }) break
        val name = longName ?: run {
            val prefix = field(header, 345, 155)
            val base = field(header, 0, 100)
            if (prefix.isNotEmpty() && String(header, 257, 5) == "ustar") "$prefix/$base" else base
        }
        longName = null
        val size = field(header, 124, 12).trim().ifEmpty { "0" }.toLong(8)
        val mode = field(header, 100, 8).trim().ifEmpty { "0" }.toInt(8)
        val padded = (size + 511) / 512 * 512
        when (header[156].toInt().toChar()) {
            // PAX extended header (what Python's tarfile and newer tars write): the next entry's full name.
            'x' -> {
                val bytes = ByteArray(size.toInt().coerceAtMost(1 shl 16))
                readFully(input, bytes)
                skip(input, padded - bytes.size)
                paxPath(String(bytes, Charsets.UTF_8))?.let { longName = it }
                continue
            }
            // GNU long name: the next entry's name is this entry's data.
            'L' -> {
                val bytes = ByteArray(size.toInt().coerceAtMost(4096))
                readFully(input, bytes)
                skip(input, padded - bytes.size)
                longName = String(bytes).trimEnd('\u0000')
                continue
            }
            '5' -> target(dest, name).mkdirs()
            '0', '\u0000' -> {
                val f = target(dest, name)
                f.parentFile.mkdirs()
                f.outputStream().use { out -> total += copyLimited(LimitedStream(input, size), out, MAX_UNPACKED - total) }
                if (mode and 0b001_001_001 != 0) f.setExecutable(true, false)
                skip(input, padded - size)
                continue
            }
        }
        skip(input, padded)
    }
}

/** The "path" record of PAX headers ("<length> path=<name>\n" lines). */
private fun paxPath(text: String): String? =
    text.lineSequence().mapNotNull { line -> line.substringAfter(' ', "").takeIf { it.startsWith("path=") }?.removePrefix("path=") }.lastOrNull()

private fun field(h: ByteArray, off: Int, len: Int): String = String(h, off, len, Charsets.UTF_8).substringBefore('\u0000')

private fun readFully(input: InputStream, buf: ByteArray): Boolean {
    var n = 0
    while (n < buf.size) {
        val r = input.read(buf, n, buf.size - n)
        if (r < 0) {
            if (n == 0) return false
            throw IOException("The archive ends early")
        }
        n += r
    }
    return true
}

private fun skip(input: InputStream, n: Long) {
    var left = n
    while (left > 0) {
        val s = input.skip(left)
        if (s <= 0) { if (input.read() < 0) return; left-- } else left -= s
    }
}

private fun copyLimited(input: InputStream, out: java.io.OutputStream, limit: Long): Long {
    val buf = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val n = input.read(buf)
        if (n < 0) return total
        total += n
        if (total > limit) throw IOException("The plugin is too big")
        out.write(buf, 0, n)
    }
}

/** [size] bytes of [input], without closing it. */
private class LimitedStream(private val input: InputStream, private var left: Long) : InputStream() {
    override fun read(): Int = if (left <= 0) -1 else input.read().also { if (it >= 0) left-- }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (left <= 0) return -1
        val n = input.read(b, off, minOf(len.toLong(), left).toInt())
        if (n > 0) left -= n
        return n
    }
}

/** [dir] holding just one folder (and maybe dotfiles): that folder's contents move up into [dir]. */
private fun flattenSingleFolder(dir: File) {
    val kids = dir.listFiles()?.filter { !it.name.startsWith(".") } ?: return
    val only = kids.singleOrNull()?.takeIf { it.isDirectory } ?: return
    if (File(dir, "plugin.json").exists()) return
    val tmp = File(dir.parentFile, dir.name + ".flat")
    if (!only.renameTo(tmp)) return
    dir.listFiles()?.forEach { it.deleteRecursively() }
    tmp.listFiles()?.forEach { it.renameTo(File(dir, it.name)) }
    tmp.deleteRecursively()
}
