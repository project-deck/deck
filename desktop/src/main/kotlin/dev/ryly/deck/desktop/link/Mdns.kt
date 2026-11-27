package dev.ryly.deck.desktop.link

import dev.ryly.deck.protocol.MDNS_TYPE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import javax.jmdns.JmDNS
import javax.jmdns.ServiceInfo

/**
 * Advertises the server as `_deck._tcp` on every LAN IPv4 address, so decks on the same network
 * find it without typing an address. Re-registers when the addresses change (Wi-Fi switch, VPN).
 */
class Mdns {
    private var job: Job? = null
    private val running = mutableMapOf<InetAddress, JmDNS>()
    private var name = ""
    private var port = 0
    private var txt = emptyMap<String, String>()

    fun start(scope: CoroutineScope, name: String, port: Int, pcId: String, fingerprint: String) {
        this.name = name
        this.port = port
        txt = mapOf("id" to pcId, "v" to "1", "fp" to fingerprint.take(16))
        job?.cancel()
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                sync()
                delay(30_000)
            }
        }
    }

    /**
     * New name: drop every registration and register again. Off the caller's thread: closing JmDNS
     * sends goodbyes and waits, about a second per address.
     */
    fun restart(name: String) {
        this.name = name
        Thread({
            synchronized(running) { running.values.forEach { runCatching { it.close() } }; running.clear() }
            sync()
        }, "mdns-restart").apply { isDaemon = true }.start()
    }

    fun stop() {
        job?.cancel()
        synchronized(running) { running.values.forEach { runCatching { it.unregisterAllServices(); it.close() } }; running.clear() }
    }

    private fun sync() = synchronized(running) {
        val want = lanAddresses()
        (running.keys - want).forEach { running.remove(it)?.let { j -> runCatching { j.close() } } }
        for (addr in want - running.keys) {
            runCatching {
                val j = JmDNS.create(addr, name)
                j.registerService(ServiceInfo.create("$MDNS_TYPE.local.", name, port, 0, 0, txt))
                running[addr] = j
            }
        }
    }
}

/** This machine's LAN IPv4 addresses (no loopback, Docker or VM bridges). */
internal fun lanAddresses(): Set<InetAddress> = runCatching {
    NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual && !it.name.startsWith("docker") && !it.name.startsWith("veth") && !it.name.startsWith("virbr") }
        // Windows names adapters by number; its WSL, Hyper-V and VM switches show in the display name.
        .filter { n -> VM_ADAPTERS.none { n.displayName.orEmpty().contains(it, ignoreCase = true) } }
        .flatMap { it.inetAddresses.toList() }
        .filter { it is Inet4Address && it.isSiteLocalAddress }
        .toSet()
}.getOrDefault(emptySet())

private val VM_ADAPTERS = listOf("Hyper-V", "vEthernet", "VirtualBox", "VMware")
