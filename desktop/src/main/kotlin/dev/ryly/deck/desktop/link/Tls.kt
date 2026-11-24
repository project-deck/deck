package dev.ryly.deck.desktop.link

import dev.ryly.deck.protocol.certFingerprint
import io.ktor.network.tls.certificates.buildKeyStore
import io.ktor.network.tls.certificates.saveToFile
import java.io.File
import java.security.KeyStore

/**
 * The desktop's self-signed TLS identity. Decks pin its fingerprint when pairing, so it must stay
 * the same across restarts; deleting tls.p12 means pairing every deck again.
 */
class TlsIdentity private constructor(val keyStore: KeyStore, val fingerprint: String) {
    companion object {
        const val ALIAS = "deck"
        // The file is private to the user (0600); the password only satisfies the keystore format.
        val PASSWORD = "deck-desktop".toCharArray()

        fun loadOrCreate(): TlsIdentity {
            val file = File(Paths.dir, "tls.p12")
            val loaded = runCatching {
                KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, PASSWORD) } }
                    .takeIf { it.containsAlias(ALIAS) }
            }.getOrNull()
            // Unreadable: keep a copy before making a new identity (which means pairing again).
            if (loaded == null && file.exists()) runCatching { file.copyTo(File(Paths.dir, "tls.p12.broken"), overwrite = true) }
            val ks = loaded ?: buildKeyStore {
                certificate(ALIAS) {
                    password = String(PASSWORD)
                    domains = listOf("localhost")
                    daysValid = 3650 * 3
                }
            }.also {
                it.saveToFile(file, String(PASSWORD))
                Paths.restrict(file)
            }
            return TlsIdentity(ks, certFingerprint(ks.getCertificate(ALIAS).encoded))
        }
    }
}
