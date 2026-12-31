package com.opentv.app.miracast

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.opentv.app.iptv.CapturePipeline
import com.opentv.app.iptv.IptvService
import com.opentv.app.iptv.PipelineSink
import com.opentv.app.iptv.StopReason
import com.opentv.app.stream.MirrorRequest
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import com.opentv.app.iptv.SoloTvAudio

/**
 * Transmite la pantalla (y el audio, si hay permiso) al televisor por RTP/UDP con MPEG‑TS una vez que el intercambio RTSP
 * llegó a PLAY. Reutiliza la misma tubería de captura que IPTV/DLNA ([CapturePipeline]) con H.264 Baseline (lo que WFD llama
 * CBP). Los datagramas salen desde el hilo del codificador; no se bloquea. NO verificado en hardware.
 */
class WfdSourceStreamer(
    context: Context,
    private val request: MirrorRequest,
    private val captureAudio: Boolean,
    private val onProblem: (String) -> Unit,
    /** La captura terminó (pantalla apagada/bloqueada, permiso revocado o tubería caída): el llamador debe cerrar la sesión Miracast. */
    private val onCaptureEnded: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var pipe: CapturePipeline? = null
    private var socket: DatagramSocket? = null
    @Volatile var packets = 0L; private set
    @Volatile var bytes = 0L; private set
    @Volatile var sendErrors = 0L; private set
    @Volatile var running = false; private set
    @Volatile private var stopped = false
    // «Audio solo en TV» (mismo interruptor que IPTV y OpenTV Link): si está activado, el teléfono se silencia mientras el audio suene en el televisor.
    private val solo = SoloTvAudio.get(appContext)
    private val soloTick = object : Runnable {
        override fun run() {
            val p = pipe
            if (stopped || p == null) return
            runCatching { solo.onSecond(p.capturesSystemAudio, p.takeAudioPeakDb()) }
            sampleSecond(p)
            main.postDelayed(this, 1000L)
        }
    }

    fun start(remote: InetAddress, port: Int, choice: WfdChoice) {
        val sock = DatagramSocket()
        socket = sock
        val rtp = RtpTsPacketizer()
        fun emit(list: List<ByteArray>) {
            for (d in list) {
                val t0 = System.nanoTime()
                try { sock.send(DatagramPacket(d, d.size, remote, port)); packets++; bytes += d.size } catch (e: Exception) { sendErrors++ }
                // Medición (ronda 32): si send() se bloquea es que la radio Wi‑Fi está ocupada/compartida; eso frena al codificador y explica los saltos de cola.
                val ms = (System.nanoTime() - t0) / 1_000_000L
                if (ms >= 10L) { slowSends++; if (ms > slowestSendMs) slowestSendMs = ms }
            }
        }
        val sink = object : PipelineSink {
            override fun onTs(chunk: ByteArray, keyStart: Boolean) = onTsKind(chunk, keyStart, false)
            override fun onTsKind(chunk: ByteArray, keyStart: Boolean, video: Boolean) {
                synchronized(rtp) {
                    val now = System.currentTimeMillis()
                    emit(rtp.add(chunk, now))
                    if (video) emit(rtp.flush(now)) // fin de cuadro: no se retiene nada
                }
            }
        }
        // Android 14+ exige un servicio en primer plano de tipo mediaProjection YA iniciado antes de getMediaProjection(). El camino Miracast
        // no lo arrancaba (IPTV, DLNA y OpenTV Link sí): el televisor completaba M1–M5 pero Android rechazaba la captura y salían 0 paquetes RTP.
        // Se arranca IptvService (declarado mediaPlayback|mediaProjection) y se espera a que esté en primer plano; no se bloquea el hilo RTSP.
        IptvService.start(appContext)
        Thread({
            var waited = 0
            while (!IptvService.ready && waited < 3_000 && !stopped) { try { Thread.sleep(50) } catch (e: InterruptedException) { return@Thread }; waited += 50 }
            if (stopped) return@Thread
            if (!IptvService.ready) {
                onProblem("Android no dejó iniciar el servicio en primer plano necesario para capturar la pantalla; no se transmite.")
                stop(); return@Thread
            }
            startCapture(choice, sink)
        }, "opentv-wfd-start").apply { isDaemon = true; start() }
    }

    private fun startCapture(choice: WfdChoice, sink: PipelineSink) {
        main.post {
            if (stopped) return@post
            try {
                val p = CapturePipeline(
                    appContext, request, choice.preset, captureAudio && choice.audio == WfdAudioChoice.AAC, sink,
                    onProjectionStopped = { onProblem("Se terminó la captura de pantalla."); stop(); onCaptureEnded() },
                    usePump = true,
                    onEnded = { reason: StopReason, why: String -> onProblem("Tubería detenida ($reason): $why"); stop(); onCaptureEnded() },
                    forceBaseline = true,
                )
                pipe = p
                p.start()
                // 1080p60 forzado: el LG no lo declara y el enlace P2P es débil; con 10 Mbit/s (picos de 17) la cola del codificador se disparaba. Se limita solo
                // en este camino (WFD forzado); el preset compartido con IPTV no se toca.
                if (choice.forced && choice.preset.width >= 1920 && choice.preset.fps >= 60) runCatching { p.setBitrate(WFD_FORCED_1080P60_BPS) }
                startedAtMs = System.currentTimeMillis()
                running = true
                runCatching { solo.onStart(p.capturesSystemAudio) }
                main.postDelayed(soloTick, 1000L)
            } catch (e: RuntimeException) {
                onProblem("No se pudo iniciar la captura para Miracast: ${e.message ?: e.javaClass.simpleName}")
                stop()
            }
        }
    }

    private companion object { const val WFD_FORCED_1080P60_BPS = 6_000_000 }

    @Volatile private var slowSends = 0; @Volatile private var slowestSendMs = 0L
    @Volatile private var idrRequests = 0; @Volatile private var idrServed = 0; @Volatile private var lastIdrMs = 0L

    /**
     * El televisor pide un cuadro clave (M7) cuando pierde paquetes. Un cuadro clave pesa varias veces más que uno normal: si se atiende cada pedido,
     * una racha de pérdidas produce ráfagas enormes que provocan más pérdidas. Se atiende como máximo uno cada 1,5 s; se cuentan todos los pedidos.
     */
    fun requestKeyFrame() {
        idrRequests++
        val now = System.currentTimeMillis()
        if (now - lastIdrMs < 1_500L) return
        lastIdrMs = now; idrServed++
        main.post { pipe?.requestKeyFrame() }
    }

    fun stop() {
        stopped = true
        running = false
        main.removeCallbacks(soloTick)
        runCatching { solo.onStop() } // restaura siempre el volumen del teléfono
        main.post { runCatching { pipe?.stop() }; pipe = null }
        runCatching { socket?.close() }; socket = null
        main.post { IptvService.stopIfIdle(appContext) } // el servicio solo se apaga si ninguna otra transmisión sigue registrada
    }

    // Telemetría por segundo (solo lectura de contadores; no cambia lo que se transmite). Se resume y se reinicia en cada summary().
    private var lastEnc = 0L; private var lastBytes = 0L
    private var winMinFps = Int.MAX_VALUE; private var winMaxKbps = 0L; private var winSlowSecs = 0; private var winSecs = 0
    private fun sampleSecond(p: CapturePipeline) {
        val enc = p.encodedFrames; val b = bytes
        if (lastEnc != 0L || lastBytes != 0L) {
            val d = (enc - lastEnc).toInt(); val kbps = (b - lastBytes) * 8 / 1000
            if (d < winMinFps) winMinFps = d
            if (kbps > winMaxKbps) winMaxKbps = kbps
            if (d < 50) winSlowSecs++
            winSecs++
        }
        lastEnc = enc; lastBytes = b
    }

    fun summary(): String {
        val p = pipe
        val secs = if (startedAtMs > 0) (System.currentTimeMillis() - startedAtMs) / 1000.0 else 0.0
        val enc = p?.encodedFrames ?: 0L
        val fps = if (secs >= 1.0) " · cuadros codificados $enc (≈ ${"%.1f".format(java.util.Locale.US, enc / secs)} fps promedio en ${secs.toInt()} s; no es lo que muestra el televisor)" else ""
        val win = if (winSecs > 0) " · últimos ${winSecs} s: mínimo ${winMinFps} cuadros/s codificados, ${winSlowSecs} s por debajo de 50, pico ${winMaxKbps / 1000.0} Mbit/s enviados" +
            (p?.let { ", cola del codificador ${it.backlog} cuadro(s), tics atrasados ${it.lateTicks}" } ?: "") else ""
        val net = " · envíos lentos (≥10 ms): $slowSends, el peor ${slowestSendMs} ms · pedidos de cuadro clave del televisor: $idrRequests (atendidos $idrServed)"
        slowSends = 0; slowestSendMs = 0L
        winMinFps = Int.MAX_VALUE; winMaxKbps = 0L; winSlowSecs = 0; winSecs = 0
        return "RTP enviados: $packets paquetes, ${bytes / 1024} KB, errores de envío: $sendErrors$fps$win$net"
    }
    @Volatile private var startedAtMs = 0L
}
