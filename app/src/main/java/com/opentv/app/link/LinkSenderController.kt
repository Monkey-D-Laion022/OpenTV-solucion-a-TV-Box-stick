package com.opentv.app.link

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.opentv.app.iptv.CapturePipeline
import com.opentv.app.iptv.FpsGovernor
import com.opentv.app.iptv.IptvPreset
import com.opentv.app.iptv.IptvService
import com.opentv.app.iptv.PipelineSink
import com.opentv.app.iptv.RateMeter
import com.opentv.app.iptv.SoloTvAudio
import com.opentv.app.proto.OtBitrateController
import com.opentv.app.proto.OtChannel
import com.opentv.app.proto.OtControl
import com.opentv.app.proto.OtDiscovery
import com.opentv.app.proto.OtError
import com.opentv.app.proto.OtFrame
import com.opentv.app.proto.OtHandshake
import com.opentv.app.proto.OtOffer
import com.opentv.app.proto.OtAccept
import com.opentv.app.proto.OtProtocolException
import com.opentv.app.proto.OtStats
import com.opentv.app.proto.OtWire
import com.opentv.app.stream.LanIp
import com.opentv.app.stream.MirrorRequest
import com.opentv.app.transmission.TransmissionInfo
import com.opentv.app.transmission.TransmissionRegistry
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface LinkSenderState {
    data object Idle : LinkSenderState
    data object Starting : LinkSenderState
    /** Esperando a un receptor. [address] sirve para escribirla a mano en el receptor. */
    data class Waiting(val address: String, val announce: String, val paired: List<String>) : LinkSenderState
    /** El emparejamiento pide confirmar que el código es el mismo en las dos pantallas. */
    data class ConfirmCode(val code: String, val peerName: String) : LinkSenderState
    data class Streaming(
        val peerName: String, val address: String, val preset: IptvPreset, val encodedFps: Double, val producedKbps: Int,
        val currentBitrateKbps: Int, val receiverBufferMs: Int, val receiverDropped: Long, val queuedKb: Int, val audio: String, val codec: String,
        val encrypted: Boolean = true, val note: String? = null,
    ) : LinkSenderState
    /** Modo televisor: el teléfono se conecta al receptor elegido. [issue] = último problema, si lo hubo. */
    data class Connecting(val host: String, val attempt: Int, val issue: String?) : LinkSenderState
    data class Failed(val message: String) : LinkSenderState
}

/**
 * Emisor nativo OpenTV Link (el TELÉFONO que transmite hacia un televisor o receptor HDMI). Captura la pantalla con
 * [CapturePipeline] y la envía. Modo principal: el teléfono se conecta al receptor elegido ([start] con destino). Modo
 * avanzado (sin destino): escucha por TCP y espera a que un receptor se conecte. Envía el MPEG‑TS cifrado
 * (AES‑256‑GCM) al receptor emparejado, con control de bitrate según lo que informa el receptor. Solo atiende a un
 * receptor a la vez. NO verificado en hardware ni en red real (sí el protocolo contra el receptor de referencia en Python).
 */
class LinkSenderController private constructor(context: Context) {
    private val app = context.applicationContext
    private val store = LinkStore(app)
    private val nsd = LinkNsd(app)
    /** «Audio solo en TV» (el mismo modo que en IPTV). */
    val solo: SoloTvAudio = SoloTvAudio.get(app)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow<LinkSenderState>(LinkSenderState.Idle)
    val state: StateFlow<LinkSenderState> = _state.asStateFlow()

    private val _preset = MutableStateFlow(IptvPreset.BALANCED)
    val preset: StateFlow<IptvPreset> = _preset.asStateFlow()
    fun cyclePreset() { if (pipeline == null) _preset.value = _preset.value.next() }

    val peers: List<LinkPeer> get() = store.peers()
    fun forget(idHex: String) = store.forget(idHex)

    @Volatile private var pipeline: CapturePipeline? = null
    @Volatile private var server: ServerSocket? = null
    @Volatile private var active: Active? = null
    @Volatile private var running = false
    private var timer: java.util.Timer? = null
    private var sasFuture: CompletableFuture<Boolean>? = null
    private var address = ""
    private var announce = ""
    /** Destino elegido (modo televisor); `null` = modo avanzado, esperar receptores. */
    @Volatile private var target: Pair<String, Int>? = null

    private class Active(val socket: Socket, val queue: LinkOutQueue, val peerName: String, val bitrate: OtBitrateController) {
        @Volatile var bufferMs = 0
        @Volatile var dropped = 0L
        @Volatile var closed = false
        @Volatile var session: com.opentv.app.proto.OtSecureSession? = null
        val keyLimiter = com.opentv.app.proto.OtKeyFrameLimiter()
        @Volatile var congestion: com.opentv.app.proto.OtCongestion? = null
        @Volatile var lastApplied = 0L
        /** Medición de la escritura al socket (si el Wi‑Fi o el receptor frenan, aquí se ve): máximo y cantidad de escrituras lentas del último segundo. */
        val sendMaxMs = java.util.concurrent.atomic.AtomicLong(0)
        val sendSlow = java.util.concurrent.atomic.AtomicInteger(0)
        val sendBytes = java.util.concurrent.atomic.AtomicLong(0)
        val idleMaxMs = java.util.concurrent.atomic.AtomicLong(0)   // mayor hueco sin nada que enviar
    }

    /** El usuario compara el código en las dos pantallas y responde. */
    fun confirmCode(ok: Boolean) { sasFuture?.complete(ok) }

    suspend fun start(request: MirrorRequest, captureAudio: Boolean, destination: Pair<String, Int>? = null) {
        if (running || _state.value is LinkSenderState.Starting) return
        _state.value = LinkSenderState.Starting
        val ip = LanIp.pick()
        if (ip == null) {
            _state.value = LinkSenderState.Failed("No hay una red Wi‑Fi local activa. Conectá el teléfono a la misma red que el receptor.")
            return
        }
        val preset = _preset.value
        IptvService.start(app)
        var ss: ServerSocket? = null
        var pipe: CapturePipeline? = null
        try {
            IptvService.awaitReady()
            target = destination
            if (destination == null) {
                ss = bind(ip)
                server = ss
            }
            val sink = object : PipelineSink {
                override fun onTs(chunk: ByteArray, keyStart: Boolean) {
                    val a = active ?: return
                    if (!a.queue.offer(chunk, keyStart) && a.keyLimiter.allow(System.currentTimeMillis())) pipeline?.requestKeyFrame()
                }
            }
            pipe = CapturePipeline(app, request, preset, captureAudio, sink, onProjectionStopped = { stop() }, iFrameSeconds = 3)
            pipe.start()
            pipeline = pipe
            running = true
            solo.onStart(pipe.capturesSystemAudio)
            val listenSocket: ServerSocket? = ss
            if (destination == null && listenSocket != null) {
                address = "${ip.hostAddress}:${listenSocket.localPort}"
                val id = store.identity(store.senderCaps())
                nsd.register(OtDiscovery.Advert(LinkStore.hex(id.deviceId), id.name, OtWire.ROLE_SENDER, id.caps, listenSocket.localPort)) { announce = it; refreshWaiting() }
                Thread({ acceptLoop(listenSocket, pipe) }, "opentv-link-accept").apply { isDaemon = true; start() }
                startStats(pipe, preset)
                _state.value = waiting()
            } else if (destination != null) {
                address = "${destination.first}:${destination.second}"
                startStats(pipe, preset)
                _state.value = LinkSenderState.Connecting(destination.first, 1, null)
                Thread({ outboundLoop(destination.first, destination.second, pipe) }, "opentv-link-outbound").apply { isDaemon = true; start() }
            }
        } catch (e: IOException) {
            cleanup(ss, pipe)
            _state.value = LinkSenderState.Failed("No se pudo abrir el puerto de OpenTV Link (${e.message ?: "error de red"}).")
        } catch (e: RuntimeException) {
            cleanup(ss, pipe)
            _state.value = LinkSenderState.Failed("No se pudo iniciar el emisor (${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}).")
        }
    }

    private fun waiting() = LinkSenderState.Waiting(
        address, announce + (lastIssue?.let { " Último problema: $it" } ?: ""), store.peers().map { it.name },
    )

    private fun refreshWaiting() {
        if (running && active == null && _state.value is LinkSenderState.Waiting) _state.value = waiting()
    }

    private fun bind(ip: InetAddress): ServerSocket {
        val s = ServerSocket()
        s.reuseAddress = true
        try {
            s.bind(InetSocketAddress(ip, OtDiscovery.DEFAULT_PORT), 4)
        } catch (e: IOException) {
            s.close()
            return ServerSocket().also { it.reuseAddress = true; it.bind(InetSocketAddress(ip, 0), 4) }
        }
        return s
    }

    fun stop() {
        val a = active
        if (a != null) runCatching { a.socket.close() }
        cleanup(server, pipeline)
        TransmissionRegistry.remove(ID)
        IptvService.stopIfIdle(app)
        if (_state.value !is LinkSenderState.Failed) _state.value = LinkSenderState.Idle
    }

    private fun cleanup(ss: ServerSocket?, pipe: CapturePipeline?) {
        running = false
        solo.onStop()
        target = null
        timer?.cancel(); timer = null
        nsd.unregister()
        runCatching { ss?.close() }
        runCatching { pipe?.stop() }
        server = null; pipeline = null; active = null
        sasFuture?.complete(false)
    }

    private fun acceptLoop(ss: ServerSocket, pipe: CapturePipeline) {
        while (running && !ss.isClosed) {
            val socket = try { ss.accept() } catch (e: IOException) { return }
            if (active != null || _state.value is LinkSenderState.ConfirmCode) {
                refuse(socket)
                continue
            }
            Thread({ serve(socket, pipe) }, "opentv-link-session").apply { isDaemon = true; start() }
        }
    }

    /** Modo televisor: se conecta al receptor y, si se corta, reintenta solo (hasta [MAX_ATTEMPTS]) salvo que lo rechace. */
    private fun outboundLoop(host: String, port: Int, pipe: CapturePipeline) {
        var attempt = 0
        while (running && attempt < MAX_ATTEMPTS) {
            attempt++
            mainHandler.post { if (running && active == null) _state.value = LinkSenderState.Connecting(host, attempt, lastIssue) }
            val socket = Socket()
            var outcome = Outcome.DROPPED
            try {
                socket.connect(InetSocketAddress(host, port), 5_000)
                outcome = serve(socket, pipe)
            } catch (e: IOException) {
                noteFailure("No se pudo conectar con $host:$port (${e.message ?: "sin respuesta"}). ¿Está abierto «Recibir» en el televisor?")
            } finally {
                runCatching { socket.close() }
            }
            if (outcome == Outcome.STREAMED) attempt = 0
            if (outcome == Outcome.REJECTED) {
                val why = lastIssue ?: "el receptor rechazó la conexión"
                mainHandler.post { if (running) { stop(); _state.value = LinkSenderState.Failed(why) } }
                return
            }
            if (!running) return
            try { Thread.sleep(RETRY_MS) } catch (e: InterruptedException) { return }
        }
        if (running) mainHandler.post {
            if (running) { val why = lastIssue; stop(); _state.value = LinkSenderState.Failed("No se pudo mantener la conexión con $host:$port. ${why ?: ""}".trim()) }
        }
    }

    private enum class Outcome { STREAMED, DROPPED, REJECTED }

    private fun refuse(socket: Socket) {
        runCatching {
            val ch = OtChannel(socket.getInputStream(), socket.getOutputStream())
            ch.write(OtFrame(OtWire.Type.ERROR, 0, OtError(OtWire.ErrorCode.BUSY, "El emisor ya atiende a otro receptor").encode()))
        }
        runCatching { socket.close() }
    }

    private fun serve(socket: Socket, pipe: CapturePipeline): Outcome {
        var session: com.opentv.app.proto.OtSecureSession? = null
        var outcome = Outcome.DROPPED
        try {
            socket.tcpNoDelay = true
            // Búfer de envío del núcleo acotado: con el predeterminado (varios MB) el Wi‑Fi débil acumulaba segundos de video ahí dentro, sin que la cola ni sendMax lo mostraran (cola 0 KB y la PS3 sin datos).
            runCatching { socket.sendBufferSize = 192 * 1024 }
            socket.soTimeout = 90_000 // el saludo y la confirmación del código pueden tardar
            val channel = OtChannel(socket.getInputStream(), socket.getOutputStream())
            val me = store.identity(store.senderCaps())
            val s = OtHandshake.asSender(channel, me, store) { code -> askCode(code) }
            session = s
            val preset = pipe.preset
            s.send(OtWire.Type.OFFER, 0, OtOffer(1, preset.width, preset.height, preset.fps, preset.bitrateBps.toLong(), if (pipe.hasAudioTrack) 1 else 0, 1).encode())
            val answer = s.receive() ?: throw IOException("El receptor cerró antes de aceptar")
            if (answer.type != OtWire.Type.ACCEPT) throw OtProtocolException("se esperaba ACCEPT")
            val accept = OtAccept.decode(answer.payload)
            if (!accept.accepted) throw IOException("El receptor no aceptó el formato")
            socket.soTimeout = 15_000 // el receptor informa cada segundo: si calla 15 s, se da por perdido
            // El receptor puede pedir MENOS de lo ofrecido (p. ej. una PS3 pide 30 fps por encima de 720p y un tope de bitrate): se respeta.
            val offeredBps = preset.bitrateBps.toLong()
            val caps = com.opentv.app.proto.OtAcceptCaps.resolve(offeredBps, preset.fps, accept)
            val cappedBps = caps.bitrateBps
            val fpsCap = caps.fps
            receiverFpsCap = fpsCap
            val a = Active(socket, LinkOutQueue(512 * 1024), s.peer.name, OtBitrateController(cappedBps))
            a.congestion = com.opentv.app.proto.OtCongestion(cappedBps.coerceAtMost(offeredBps), startBps = 5_000_000L)
            runCatching { applyBitrate(a, pipe) }
            active = a
            outcome = Outcome.STREAMED
            if (cappedBps < offeredBps) pipe.setBitrate(cappedBps.toInt())
            if (fpsCap > 0) mainHandler.post { pipe.setPumpFps(fpsCap) }
            pipe.requestKeyFrame()
            a.session = s
            Thread({ readLoop(s, a, pipe) }, "opentv-link-read").apply { isDaemon = true; start() }
            writeLoop(s, a)
        } catch (e: OtProtocolException) {
            session?.sendError(OtWire.ErrorCode.AUTH_FAILED, e.message ?: "error")
            noteFailure("Conexión rechazada: ${e.message}. Si el televisor es nuevo para este teléfono, abrí «Emparejar un teléfono» en el televisor y probá de nuevo.")
            outcome = Outcome.REJECTED
        } catch (e: SocketTimeoutException) {
            noteFailure("El receptor dejó de responder.")
        } catch (e: IOException) {
            noteFailure(e.message ?: "conexión cortada")
        } finally {
            active?.closed = true
            active = null
            runCatching { socket.close() }
            if (running && target == null) mainHandler.post { if (running) _state.value = waiting() }
        }
        return outcome
    }

    private fun noteFailure(text: String) { lastIssue = text }
    @Volatile private var lastIssue: String? = null
    /** Tope de fps que pidió el receptor en ACCEPT (0 = sin tope). Lo lee el gobernador de fps de [startStats]. */
    @Volatile private var receiverFpsCap = 0

    private fun askCode(code: String): Boolean {
        val future = CompletableFuture<Boolean>()
        sasFuture = future
        _state.value = LinkSenderState.ConfirmCode(code, "receptor")
        return try {
            future.get(90, TimeUnit.SECONDS)
        } catch (e: Exception) {
            false
        } finally {
            sasFuture = null
        }
    }

    private fun writeLoop(s: com.opentv.app.proto.OtSecureSession, a: Active) {
        var lastItemMs = System.currentTimeMillis()
        while (running && !a.closed) {
            val item = a.queue.poll(500) ?: continue
            val t0 = System.currentTimeMillis()
            if (t0 - lastItemMs > a.idleMaxMs.get()) a.idleMaxMs.set(t0 - lastItemMs)
            s.send(OtWire.Type.TS_DATA, if (item.keyStart) OtWire.FLAG_KEY_START else 0, item.data)
            val t1 = System.currentTimeMillis(); lastItemMs = t1
            val d = t1 - t0
            if (d > a.sendMaxMs.get()) a.sendMaxMs.set(d)
            if (d > 100) a.sendSlow.incrementAndGet()
            a.sendBytes.addAndGet(item.data.size.toLong())
        }
    }

    private fun readLoop(s: com.opentv.app.proto.OtSecureSession, a: Active, pipe: CapturePipeline) {
        try {
            while (running && !a.closed) {
                val f = s.receive() ?: break
                when (f.type) {
                    OtWire.Type.STATS -> {
                        val st = OtStats.decode(f.payload)
                        a.bufferMs = st.bufferMs
                        a.dropped = st.dropped
                        if (a.bitrate.onStats(st) != null) applyBitrate(a, pipe)
                    }
                    OtWire.Type.PING -> s.send(OtWire.Type.PONG, 0, f.payload)
                    OtWire.Type.CONTROL -> {
                        val c = OtControl.decode(f.payload)
                        when (c.command) {
                            OtWire.Control.REQUEST_KEYFRAME -> pipe.requestKeyFrame()
                            OtWire.Control.SET_BITRATE -> pipe.setBitrate(c.argument.toInt().coerceIn(200_000, pipe.preset.bitrateBps))
                            OtWire.Control.STOP -> a.closed = true
                        }
                    }
                    OtWire.Type.BYE -> a.closed = true
                }
            }
        } catch (e: IOException) {
            // cierre del receptor
        } catch (e: OtProtocolException) {
            // trama inválida: se corta
        } finally {
            a.closed = true
            runCatching { a.socket.close() }
        }
    }

    private var lastLate = 0L
    /** Bitrate efectivo = el menor entre el control del receptor y el control de congestión del emisor. */
    @Volatile private var wifiNote: String? = null
    private fun applyBitrate(a: Active, pipe: CapturePipeline) {
        val eff = minOf(a.bitrate.currentBps, a.congestion?.capBps ?: Long.MAX_VALUE)
        val last = a.lastApplied
        if (last == 0L || kotlin.math.abs(eff - last) * 20 >= last) { a.lastApplied = eff; pipe.setBitrate(eff.toInt()) }
    }
    /** Diagnóstico del teléfono hacia el registro de la PS3 (línea «TEL:»): cola de envío, escrituras lentas del socket, huecos, atraso de captura, temperatura. */
    private fun sendDiag(a: Active, pipe: CapturePipeline, enc: Double, renFps: Double?, kbps: Int, audio: String, gov: String) {
        val s = a.session ?: return
        val late = pipe.lateTicks; val dLate = late - lastLate; lastLate = late
        val sendMax = a.sendMaxMs.getAndSet(0); val slow = a.sendSlow.getAndSet(0); val idle = a.idleMaxMs.getAndSet(0); val sb = a.sendBytes.getAndSet(0)
        a.congestion?.let { c -> if (c.onSecond(sb * 8, a.queue.queuedBytes, sendMax) != null) applyBitrate(a, pipe) }
        val therm = if (android.os.Build.VERSION.SDK_INT >= 29) runCatching {
            (app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).currentThermalStatus
        }.getOrDefault(-1) else -1
        val wifi = runCatching {
            @Suppress("DEPRECATION")
            val i = (app.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager).connectionInfo
            val tx = if (android.os.Build.VERSION.SDK_INT >= 29) i.txLinkSpeedMbps else i.linkSpeed
            wifiNote = if (i.rssi != -127 && i.rssi < -80) "Señal Wi‑Fi débil (${i.rssi} dBm): es la causa más probable de los cortes y bajones de FPS. Acercá el teléfono al router, evitá paredes en el camino o probá otro canal 5 GHz." else null
            "wifi=${i.frequency}MHz rssi=${i.rssi}dBm enlace=${i.linkSpeed}/${tx}Mbps"
        }.getOrDefault("wifi=?")
        val batt = runCatching { app.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        val tempC = (batt?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1) / 10.0
        val text = "enc=${"%.0f".format(enc)} ren=${renFps?.let { "%.0f".format(it) } ?: "-"} kbps=$kbps cap=${(a.congestion?.capBps ?: 0) / 1000} env=${sb * 8 / 1000}kb cola=${a.queue.queuedKb()}KB drop=${a.queue.dropped} sendMax=${sendMax}ms lentas=$slow hueco=${idle}ms " +
            "tarde=$dLate backlog=${pipe.backlog} gov=$gov audio=$audio $wifi term=$therm bat=${"%.1f".format(tempC)}C"
        runCatching { s.send(OtWire.Type.DIAG, 0, text.toByteArray(Charsets.US_ASCII)) }
    }

    private fun startStats(pipe: CapturePipeline, preset: IptvPreset) {
        val encRate = RateMeter(); val sentRate = RateMeter(); val renRate = RateMeter()
        var governor = FpsGovernor(preset.fps, floorFps = preset.fps)   // OpenTV Link: NUNCA baja de los fps pedidos (en la ronda 17 el gobernador dejó el 1080p clavado en 30 con la red sana); ante sobrecarga solo se recorta el bitrate
        var governorCap = 0
        var governorNote: String? = null
        val aspect = app.resources.displayMetrics.let { it.widthPixels.toDouble() / it.heightPixels.coerceAtLeast(1) }
        val t = java.util.Timer("opentv-link-stats", true)
        t.schedule(object : java.util.TimerTask() {
            override fun run() {
                val now = System.currentTimeMillis()
                val enc = encRate.sample(pipe.encodedFrames, now)
                val kbps = (sentRate.sample(pipe.producedBytes, now) * 8 / 1000).toInt()
                val audio = pipe.audioState(now).label
                solo.onSecond(pipe.capturesSystemAudio, pipe.takeAudioPeakDb())
                val a = active
                val renFps = pipe.renderedFrames?.let { renRate.sample(it, now) }
                if (receiverFpsCap != governorCap) { governorCap = receiverFpsCap; val g = if (governorCap > 0) governorCap else preset.fps; governor = FpsGovernor(g, floorFps = g) }
                if (pipe.pumpActive && a != null && !a.closed) {
                    val d = governor.onSecond(FpsGovernor.Sample(enc, renFps, kbps, kbps, 1, false))
                    if (d.changed) {
                        governorNote = d.note
                        mainHandler.post { pipe.setPumpFps(d.targetFps) }
                    }
                }
                TransmissionRegistry.publish(
                    TransmissionInfo(ID, "OpenTV Link", preset.width, preset.height, preset.fps, enc, kbps, audio, aspect,
                        detail = if (a == null) "esperando receptor" else "enviando a ${a.peerName}"),
                ) { mainHandler.post { stop() } }
                if (a != null && !a.closed && running) {
                    sendDiag(a, pipe, enc, renFps, kbps, audio, "${governor.targetFps}/${governor.lastCause.name}")
                    _state.value = LinkSenderState.Streaming(
                        a.peerName, address, preset, enc, kbps, (minOf(a.bitrate.currentBps, a.congestion?.capBps ?: Long.MAX_VALUE) / 1000).toInt(), a.bufferMs, a.dropped,
                        a.queue.queuedBytes / 1024, audio, pipe.codecName, note = listOfNotNull(pipe.note ?: lastIssue, governorNote, wifiNote, if (a.queue.dropped > 0) "Cuadros descartados por el emisor al saturarse el Wi‑Fi: ${a.queue.dropped}." else null).joinToString(" ").ifBlank { null },
                    )
                }
            }
        }, 1_000, 1_000)
        timer = t
    }

    companion object {
        private const val ID = "link"
        private const val MAX_ATTEMPTS = 20
        private const val RETRY_MS = 3_000L
        @Volatile private var instance: LinkSenderController? = null
        fun get(context: Context): LinkSenderController =
            instance ?: synchronized(this) { instance ?: LinkSenderController(context).also { instance = it } }
    }
}
