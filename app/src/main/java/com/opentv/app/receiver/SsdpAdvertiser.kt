package com.opentv.app.receiver

import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.util.Random

/**
 * Anuncia el receptor en la red (SSDP) y contesta las búsquedas de las otras apps («Transmitir a…»): así «OpenTV» aparece en
 * su lista de pantallas. Necesita el permiso CHANGE_WIFI_MULTICAST_STATE y un MulticastLock activo (lo pone el servicio).
 */
class SsdpAdvertiser(private val udn: String, private val location: () -> String?, private val log: (String) -> Unit = {}) {

    private var socket: MulticastSocket? = null
    @Volatile private var running = false
    private var aliveThread: Thread? = null
    private var listenThread: Thread? = null
    private val random = Random()

    /** Búsquedas recibidas y respondidas (para mostrar en pantalla). */
    @Volatile var searchesAnswered: Int = 0; private set

    fun start(local: InetAddress) {
        val s = MulticastSocket(null)
        s.reuseAddress = true
        s.bind(InetSocketAddress(SsdpMessages.PORT))
        val group = InetAddress.getByName(SsdpMessages.GROUP)
        val ni = runCatching { NetworkInterface.getByInetAddress(local) }.getOrNull()
        try {
            if (ni != null) { s.networkInterface = ni; s.joinGroup(InetSocketAddress(group, SsdpMessages.PORT), ni) } else s.joinGroup(group)
        } catch (e: IOException) {
            s.close(); throw e
        }
        s.timeToLive = 4
        s.soTimeout = 1000
        socket = s; running = true
        listenThread = Thread({ listen(s) }, "opentv-ssdp-listen").apply { isDaemon = true; start() }
        aliveThread = Thread({ alive(s) }, "opentv-ssdp-alive").apply { isDaemon = true; start() }
    }

    fun stop() {
        val s = socket
        if (s != null && running) {
            val loc = location()
            if (loc != null) repeat(2) { sendAll(s, "ssdp:byebye", loc) }
        }
        running = false
        runCatching { s?.close() }
        socket = null
    }

    private fun sendAll(s: MulticastSocket, nts: String, loc: String) {
        val group = InetAddress.getByName(SsdpMessages.GROUP)
        for ((nt, usn) in SsdpMessages.targets(udn)) {
            val b = SsdpMessages.notify(nts, nt, usn, loc)
            try { s.send(DatagramPacket(b, b.size, group, SsdpMessages.PORT)) } catch (e: IOException) { /* se reintenta en el próximo ciclo */ }
        }
    }

    private fun alive(s: MulticastSocket) {
        var n = 0
        try {
            while (running) {
                val loc = location()
                if (loc != null) sendAll(s, "ssdp:alive", loc)
                n++
                Thread.sleep(if (n <= 3) 400L else 30_000L)
            }
        } catch (e: InterruptedException) { /* cierre */ }
    }

    private fun listen(s: MulticastSocket) {
        val buf = ByteArray(2048)
        while (running) {
            val p = DatagramPacket(buf, buf.size)
            try { s.receive(p) } catch (e: java.net.SocketTimeoutException) { continue } catch (e: IOException) { return }
            val search = SsdpMessages.parseSearch(p.data, p.length) ?: continue
            val loc = location() ?: continue
            for ((st, usn) in SsdpMessages.answers(search.st, udn)) {
                val b = SsdpMessages.searchResponse(st, usn, loc)
                try {
                    Thread.sleep(random.nextInt(150).toLong())
                    s.send(DatagramPacket(b, b.size, p.address, p.port))
                    searchesAnswered++
                } catch (e: IOException) { /* ignorar */ } catch (e: InterruptedException) { return }
            }
        }
    }
}
