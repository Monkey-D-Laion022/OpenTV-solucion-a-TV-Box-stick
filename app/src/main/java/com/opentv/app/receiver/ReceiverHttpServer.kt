package com.opentv.app.receiver

import com.opentv.app.connect.LanAddress
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Servidor HTTP del receptor DLNA: entrega la descripción y los servicios, atiende las acciones SOAP y los avisos de eventos
 * (SUBSCRIBE/NOTIFY). Solo acepta clientes con IPv4 privada y solo avisa a direcciones de eventos en la red local.
 */
class ReceiverHttpServer(
    private val core: ReceiverCore,
    private val udn: () -> String,
    private val friendlyName: () -> String,
    private val log: (String) -> Unit = {},
) {
    private var server: ServerSocket? = null
    @Volatile private var running = false
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "opentv-receiver-http").apply { isDaemon = true } }
    private val notifier = Executors.newSingleThreadExecutor { r -> Thread(r, "opentv-receiver-events").apply { isDaemon = true } }

    private class Sub(val sid: String, val service: String, val callbacks: List<String>, @Volatile var expiresAt: Long) {
        var seq = 0
        var failures = 0
    }

    private val subs = ConcurrentHashMap<String, Sub>()

    /** Cuántas órdenes SOAP se atendieron (para mostrar en pantalla que otra app sí llega). */
    @Volatile var actionsHandled: Int = 0; private set
    @Volatile var lastAction: String = ""; private set
    @Volatile var lastClient: String = ""; private set

    fun start(bind: InetAddress?): Int {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(bind, 0), 16)
        server = s; running = true
        Thread({ acceptLoop(s) }, "opentv-receiver-accept").apply { isDaemon = true }.start()
        return s.localPort
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
        subs.clear()
        pool.shutdownNow(); notifier.shutdownNow()
    }

    private fun acceptLoop(s: ServerSocket) {
        while (running) {
            val c = try { s.accept() } catch (e: IOException) { return }
            val addr = c.inetAddress
            if (addr !is Inet4Address || !LanAddress.isPrivateIpv4(addr.hostAddress.orEmpty())) { runCatching { c.close() }; continue }
            try { pool.execute { serve(c) } } catch (e: RuntimeException) { runCatching { c.close() } }
        }
    }

    // ------------------------------------------------------------------ petición

    private class Req(val method: String, val path: String, val headers: Map<String, String>, val body: String)

    private fun serve(c: Socket) {
        c.use { sock ->
            try {
                sock.soTimeout = 10_000
                val input = sock.getInputStream()
                val out = sock.getOutputStream()
                val req = read(input, out) ?: return
                lastClient = sock.inetAddress.hostAddress.orEmpty()
                route(req, sock, out)
            } catch (e: IOException) {
                // cliente cerrado o lento
            } catch (e: RuntimeException) {
                log("error en petición: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val x = input.read()
            if (x < 0) return if (b.size() == 0) null else b.toString("ISO-8859-1")
            if (x == '\n'.code) return b.toString("ISO-8859-1").trimEnd('\r')
            if (b.size() > 8192) return null
            b.write(x)
        }
    }

    private fun read(input: InputStream, out: java.io.OutputStream): Req? {
        val first = readLine(input) ?: return null
        val parts = first.split(" ")
        if (parts.size < 2) return null
        val headers = HashMap<String, String>()
        var total = 0
        while (true) {
            val l = readLine(input) ?: return null
            if (l.isEmpty()) break
            total += l.length
            if (total > 16 * 1024) return null
            val i = l.indexOf(':')
            if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
        }
        if (headers["expect"]?.contains("100-continue", true) == true) { out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray()); out.flush() }
        val body = ByteArrayOutputStream()
        if (headers["transfer-encoding"]?.contains("chunked", true) == true) {
            while (true) {
                val size = (readLine(input) ?: return null).substringBefore(';').trim().toIntOrNull(16) ?: return null
                if (size == 0) { readLine(input); break }
                if (body.size() + size > MAX_BODY) return null
                copy(input, body, size); readLine(input)
            }
        } else {
            val len = headers["content-length"]?.toIntOrNull() ?: 0
            if (len < 0 || len > MAX_BODY) return null
            copy(input, body, len)
        }
        return Req(parts[0].uppercase(), parts[1].substringBefore('?'), headers, body.toString("UTF-8"))
    }

    private fun copy(input: InputStream, to: ByteArrayOutputStream, n: Int) {
        val buf = ByteArray(4096)
        var left = n
        while (left > 0) {
            val r = input.read(buf, 0, minOf(buf.size, left))
            if (r < 0) throw IOException("corte")
            to.write(buf, 0, r); left -= r
        }
    }

    // ------------------------------------------------------------------ rutas

    private fun route(r: Req, sock: Socket, out: java.io.OutputStream) {
        val path = r.path
        when {
            (r.method == "GET" || r.method == "HEAD") && path == "/desc.xml" -> {
                log("Una app pidió la descripción del receptor (${r.method}) desde $lastClient")
                send(out, 200, ReceiverXml.deviceDescription(udn(), friendlyName(), "OpenTV Receptor"), head = r.method == "HEAD")
            }
            (r.method == "GET" || r.method == "HEAD") && path.startsWith("/scpd/") -> {
                val svc = ReceiverXml.serviceByKey(path.removePrefix("/scpd/").removeSuffix(".xml"))
                if (svc == null) send(out, 404, "") else send(out, 200, ReceiverXml.scpd(svc), head = r.method == "HEAD")
            }
            r.method == "POST" && path.startsWith("/ctl/") -> control(path.removePrefix("/ctl/"), r, out)
            r.method == "SUBSCRIBE" && path.startsWith("/evt/") -> subscribe(path.removePrefix("/evt/"), r, out)
            r.method == "UNSUBSCRIBE" && path.startsWith("/evt/") -> {
                r.headers["sid"]?.let { subs.remove(it) }
                send(out, 200, "")
            }
            else -> send(out, 404, "")
        }
    }

    private fun control(key: String, r: Req, out: java.io.OutputStream) {
        val svc = ReceiverXml.serviceByKey(key)
        val soap = ReceiverXml.parseSoap(r.body)
        if (svc == null || soap == null) { send(out, 400, ""); return }
        val header = r.headers["soapaction"]?.trim('"')?.substringAfterLast('#')
        val name = if (!header.isNullOrEmpty()) header else soap.action
        actionsHandled++; lastAction = "${svc.key}:$name"
        val extra = if (name == "SetAVTransportURI") " → " + (soap.args["CurrentURI"] ?: "").take(120) else ""
        log("SOAP $name (${svc.key}) desde $lastClient$extra")
        when (val res = core.handle(svc.key, name, soap.args)) {
            is ActionResult.Ok -> send(out, 200, ReceiverXml.soapResponse(svc.type, name, res.outs))
            is ActionResult.Fault -> send(out, 500, ReceiverXml.soapFault(res.code, res.description))
        }
    }

    private fun send(out: java.io.OutputStream, code: Int, body: String, head: Boolean = false) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val status = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 404 -> "Not Found"; 412 -> "Precondition Failed"; else -> "Internal Server Error" }
        val h = "HTTP/1.1 $code $status\r\nContent-Type: text/xml; charset=\"utf-8\"\r\nContent-Length: ${bytes.size}\r\n" +
            "EXT:\r\nSERVER: Android/14 UPnP/1.0 OpenTV/1.0\r\nConnection: close\r\n\r\n"
        out.write(h.toByteArray(Charsets.ISO_8859_1))
        if (!head) out.write(bytes)
        out.flush()
    }

    // ------------------------------------------------------------------ eventos

    private fun subscribe(key: String, r: Req, out: java.io.OutputStream) {
        val svc = ReceiverXml.serviceByKey(key)
        if (svc == null) { send(out, 404, ""); return }
        val timeout = 1800
        val renewSid = r.headers["sid"]
        if (renewSid != null) {
            val s = subs[renewSid]
            if (s == null) { send(out, 412, ""); return }
            s.expiresAt = System.currentTimeMillis() + timeout * 1000L
            subscribed(out, renewSid, timeout); return
        }
        val callbacks = Regex("<([^>]+)>").findAll(r.headers["callback"].orEmpty()).map { it.groupValues[1] }
            .filter { LanAddress.parseHttpUrl(it) != null }.toList()
        if (callbacks.isEmpty()) { send(out, 412, ""); return }
        if (subs.size > 32) { send(out, 500, ""); return }
        val sid = "uuid:" + UUID.randomUUID()
        val sub = Sub(sid, svc.key, callbacks, System.currentTimeMillis() + timeout * 1000L)
        subs[sid] = sub
        subscribed(out, sid, timeout)
        notifier.execute { deliver(sub, initial = true) }
    }

    private fun subscribed(out: java.io.OutputStream, sid: String, timeout: Int) {
        out.write(("HTTP/1.1 200 OK\r\nSID: $sid\r\nTIMEOUT: Second-$timeout\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").toByteArray())
        out.flush()
    }

    /** Avisa a los suscriptores del servicio [service] (`avt` o `rc`) que cambió algo. */
    fun notifyChanged(service: String) {
        if (!running) return
        val now = System.currentTimeMillis()
        for (s in subs.values) {
            if (now > s.expiresAt) { subs.remove(s.sid); continue }
            if (s.service == service) try { notifier.execute { deliver(s, initial = false) } } catch (e: RuntimeException) { return }
        }
    }

    private fun deliver(s: Sub, initial: Boolean) {
        val (prop, value) = when (s.service) {
            "avt" -> "LastChange" to core.avtEvent()
            "rc" -> "LastChange" to core.rcEvent()
            else -> "SinkProtocolInfo" to ReceiverXml.sinkProtocolInfo
        }
        val body = ReceiverXml.propertySet(prop, value).toByteArray(Charsets.UTF_8)
        val seq = if (initial) 0 else ++s.seq
        for (cb in s.callbacks) {
            val ep = LanAddress.parseHttpUrl(cb) ?: continue
            try {
                Socket().use { sock ->
                    sock.connect(InetSocketAddress(ep.host, ep.port), 2000); sock.soTimeout = 3000
                    val h = "NOTIFY ${ep.path} HTTP/1.1\r\nHOST: ${ep.host}:${ep.port}\r\nContent-Type: text/xml; charset=\"utf-8\"\r\n" +
                        "NT: upnp:event\r\nNTS: upnp:propchange\r\nSID: ${s.sid}\r\nSEQ: $seq\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                    sock.getOutputStream().apply { write(h.toByteArray(Charsets.ISO_8859_1)); write(body); flush() }
                    runCatching { sock.getInputStream().read() }
                }
                s.failures = 0
                return
            } catch (e: IOException) {
                if (++s.failures >= 3) subs.remove(s.sid)
            }
        }
    }

    private companion object { const val MAX_BODY = 256 * 1024 }
}
