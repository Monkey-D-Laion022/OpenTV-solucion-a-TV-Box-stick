package com.opentv.app.iptv

import com.opentv.app.stream.StreamHub
import java.io.BufferedInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Servidor HTTP/1.1 mínimo para el canal IPTV: playlist HLS, segmentos, lista M3U y TS continuo. Un hilo por
 * conexión, con tope ([maxClients]); solo atiende a las direcciones que [acceptClient] permita (en la app, IPv4 de
 * la red local). No usa dependencias de Android, así que se prueba en la JVM con sockets reales en loopback.
 */
class IptvServer(
    private val router: IptvRouter,
    private val hub: StreamHub,
    private val acceptClient: (InetAddress) -> Boolean,
    private val maxClients: Int = 6,
    /** Dirección Wi‑Fi del propio teléfono: los pedidos que vienen de ella (o de loopback) NO cuentan como otro equipo. */
    private val ownAddress: InetAddress? = null,
    /** Origen del MP4 fragmentado; `null` = esa ruta responde 503. */
    private val mp4: Mp4Feed? = null,
    /** Registro de entregas de segmentos HLS (tiempo de envío, cuadros, separación entre pedidos). */
    val deliveries: SegmentDeliveryLog = SegmentDeliveryLog(),
    /** Datos del segmento pedido (duración y cuadros), para completar el registro. */
    private val segmentInfo: (Long) -> HlsSegment? = { null },
) {
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "opentv-iptv-http").apply { isDaemon = true } }
    private val open = AtomicInteger(0)
    private val liveOpen = AtomicInteger(0)
    private val requestCount = AtomicInteger(0)
    val bytesSent = AtomicLong(0)
    private val externalCount = AtomicInteger(0)
    private val externalIps = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Volatile var lastExternal: String = ""
        private set

    /** Pedidos recibidos desde OTROS equipos de la red (la única prueba de que el televisor llega al teléfono). */
    val externalRequests: Int get() = externalCount.get()
    val externalClientIps: Set<String> get() = externalIps.toSet()
    @Volatile private var running = false
    /** Se llama si el servidor deja de aceptar conexiones sin que se haya pedido [stop] (con el motivo). */
    @Volatile var onFailure: ((String) -> Unit)? = null
    private val recent = java.util.concurrent.ConcurrentLinkedDeque<String>()

    /** Conexiones abiertas ahora. */
    val activeClients: Int get() = open.get()
    val requests: Int get() = requestCount.get()
    /** Últimos pedidos (`GET /ruta · estado`), para ver desde el teléfono qué hizo la app IPTV. */
    val history: List<String> get() = recent.toList()

    fun start(bindAddress: InetAddress?, port: Int = 0): Int {
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(bindAddress, port), 16)
        server = socket
        running = true
        Thread({ acceptLoop(socket) }, "opentv-iptv-accept").apply { isDaemon = true; start() }
        return socket.localPort
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
        pool.shutdownNow()
    }

    private fun note(line: String) {
        recent.addLast(line)
        while (recent.size > 16) recent.pollFirst()
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                if (running) onFailure?.invoke("El servidor HTTP dejó de aceptar conexiones (${e.message ?: "error de red"}).")
                return
            }
            if (!acceptClient(client.inetAddress) || open.get() >= maxClients) {
                runCatching { client.close() }
                continue
            }
            open.incrementAndGet()
            try {
                pool.execute { try { handle(client) } finally { open.decrementAndGet(); runCatching { client.close() } } }
            } catch (e: RuntimeException) {
                open.decrementAndGet(); runCatching { client.close() }
            }
        }
    }

    private fun handle(client: Socket) {
        client.soTimeout = 10_000
        client.tcpNoDelay = true
        val input = BufferedInputStream(client.getInputStream())
        val out = client.getOutputStream()
        // Conexión persistente: los reproductores HLS piden playlist y segmentos por la misma conexión.
        while (running) {
            val head = try { readHead(input) } catch (e: SocketTimeoutException) { return } catch (e: IOException) { return } ?: return
            requestCount.incrementAndGet()
            if (isExternal(client.inetAddress, ownAddress)) {
                externalCount.incrementAndGet()
                externalIps.add(client.inetAddress.hostAddress ?: "?")
            }
            val lines = head.split("\r\n")
            val parts = lines[0].split(" ")
            if (parts.size < 3) { writeSimple(out, 400, "Pedido inválido", close = true); return }
            val headers = lines.drop(1).filter { it.contains(':') }.associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
            val method = parts[0]
            val path = parts[1]
            val who = client.inetAddress.hostAddress + (headers["user-agent"]?.let { " · " + it.take(30) } ?: "")
            val keepAlive = !(headers["connection"]?.equals("close", true) ?: (parts[2] == "HTTP/1.0"))
            val response = router.route(method, path, headers["host"], headers["range"])
            if (isExternal(client.inetAddress, ownAddress)) {
                lastExternal = "${client.inetAddress.hostAddress} · $method ${path.substringBefore('?').substringAfterLast('/')} · " +
                    (if (response is IptvResponse.Body) response.status.toString() else "200 (continuo)") +
                    (headers["user-agent"]?.let { " · " + it.take(40) } ?: "")
            }
            when (response) {
                is IptvResponse.Body -> {
                    note("$who · $method ${path.substringBefore('?').substringAfterLast('/')} · ${response.status} · ${response.body.size} B")
                    val segSeq: Long? = HlsNames.parseSegment(path.substringBefore('?').substringAfterLast('/'))
                    val t0 = System.currentTimeMillis()
                    try {
                        writeBody(out, response, head = method == "HEAD", keepAlive = keepAlive)
                        val seg: HlsSegment? = if (segSeq != null && response.status in 200..299) segmentInfo(segSeq) else null
                        if (segSeq != null && seg != null) {
                            deliveries.record(SegmentDelivery(segSeq, response.body.size, System.currentTimeMillis() - t0, seg.durationMs, seg.frames, t0))
                        }
                    } catch (e: IOException) {
                        note("$who · ${path.substringBefore('?').substringAfterLast('/')} · el cliente cortó durante la respuesta")
                        return
                    }
                    if (!keepAlive) return
                }
                IptvResponse.LiveMp4 -> {
                    note("$who · $method live.mp4 · " + (if (mp4?.init != null) "200 (continuo)" else "503"))
                    streamMp4(client, out, head = method == "HEAD", who = who)
                    return
                }
                IptvResponse.LiveTs -> {
                    note("$who · $method live.ts · 200 (continuo)")
                    streamLive(client, out, head = method == "HEAD", who = who, dlna = headers.keys.any { it.endsWith("dlna.org") })
                    return
                }
            }
        }
    }

    private fun readHead(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        while (sb.length < MAX_HEAD) {
            val b = input.read()
            if (b < 0) return null
            sb.append(b.toChar())
            if (sb.length >= 4 && sb.endsWith("\r\n\r\n")) return sb.substring(0, sb.length - 4)
        }
        return null
    }

    private fun writeBody(out: OutputStream, r: IptvResponse.Body, head: Boolean, keepAlive: Boolean) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(r.status).append(' ').append(reason(r.status)).append("\r\n")
        sb.append("Content-Type: ").append(r.contentType).append("\r\n")
        sb.append("Content-Length: ").append(r.body.size).append("\r\n")
        for ((k, v) in r.headers) sb.append(k).append(": ").append(v.replace('\n', ' ')).append("\r\n")
        sb.append("Connection: ").append(if (keepAlive) "keep-alive" else "close").append("\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (!head) { out.write(r.body); bytesSent.addAndGet(r.body.size.toLong()) }
        out.flush()
    }

    private fun writeSimple(out: OutputStream, status: Int, message: String, close: Boolean) =
        writeBody(out, IptvResponse.Body(status, "text/plain; charset=utf-8", message.toByteArray()), head = false, keepAlive = !close)

    private fun streamLive(client: Socket, out: OutputStream, head: Boolean, who: String, dlna: Boolean = false) {
        // Cabeceras DLNA: los reproductores de televisores (LG NetCast incluido) las consultan para saber que es un flujo en vivo sin posición ni rangos.
        // Sin ellas algunos tratan el recurso como un archivo común: piden rangos, esperan un tamaño y acumulan un búfer largo antes de mostrar nada.
        // contentFeatures sin DLNA.ORG_PN es válido (el perfil lo decide el televisor); OP=00 = sin búsqueda por tiempo ni por bytes.
        // Solo si quien pide es un televisor DLNA (manda cabeceras *.dlna.org): el resto de clientes (apps IPTV, navegadores) recibe EXACTAMENTE la respuesta de antes.
        val dlnaHeaders = if (dlna) "transferMode.dlna.org: Streaming\r\n" +
            "contentFeatures.dlna.org: DLNA.ORG_OP=00;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n" +
            "Accept-Ranges: none\r\n" else ""
        val header = "HTTP/1.1 200 OK\r\nContent-Type: video/MP2T\r\nCache-Control: no-cache, no-store\r\n" + dlnaHeaders +
            "Access-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.ISO_8859_1)); out.flush()
        if (head) return
        client.soTimeout = 0
        liveOpen.incrementAndGet()
        val sub = hub.subscribe()
        val startedMs = System.currentTimeMillis()
        var sent = 0L
        var ending = "el servidor terminó"
        try {
            while (running && !sub.closed) {
                val chunk = sub.poll(1_000) ?: continue
                out.write(chunk)
                sent += chunk.size
                bytesSent.addAndGet(chunk.size.toLong())
            }
        } catch (e: IOException) {
            ending = "el cliente cortó"
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            hub.unsubscribe(sub)
            liveOpen.decrementAndGet()
            note("$who · live.ts cerrado tras ${(System.currentTimeMillis() - startedMs) / 1000} s, ${sent / 1024} KB ($ending)")
        }
    }

    private fun streamMp4(client: Socket, out: OutputStream, head: Boolean, who: String) {
        val feed = mp4
        val init = feed?.init
        if (feed == null || init == null) {
            writeSimple(out, 503, "El MP4 todavía no está listo; reintentá en unos segundos", close = true)
            return
        }
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nCache-Control: no-cache, no-store\r\n" +
            "Access-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
        if (head) { out.flush(); return }
        out.write(init); out.flush()
        bytesSent.addAndGet(init.size.toLong())
        client.soTimeout = 0
        liveOpen.incrementAndGet()
        val sub = feed.hub.subscribe()
        val startedMs = System.currentTimeMillis()
        var sent = init.size.toLong()
        var ending = "el servidor terminó"
        try {
            while (running && !sub.closed) {
                val chunk = sub.poll(1_000) ?: continue
                out.write(chunk)
                sent += chunk.size
                bytesSent.addAndGet(chunk.size.toLong())
            }
        } catch (e: IOException) {
            ending = "el cliente cortó"
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            feed.hub.unsubscribe(sub)
            liveOpen.decrementAndGet()
            note("$who · live.mp4 cerrado tras ${(System.currentTimeMillis() - startedMs) / 1000} s, ${sent / 1024} KB ($ending)")
        }
    }

    private fun reason(status: Int) = when (status) {
        200 -> "OK"; 204 -> "No Content"; 206 -> "Partial Content"; 400 -> "Bad Request"; 404 -> "Not Found"
        405 -> "Method Not Allowed"; 416 -> "Range Not Satisfiable"; 503 -> "Service Unavailable"
        else -> "Status"
    }

    companion object {
        private const val MAX_HEAD = 8 * 1024

        /** Un pedido es «de otro equipo» si no viene de loopback ni de la propia dirección del teléfono. */
        fun isExternal(client: InetAddress, own: InetAddress?): Boolean =
            !client.isLoopbackAddress && !client.isAnyLocalAddress && (own == null || client != own)
    }
}
