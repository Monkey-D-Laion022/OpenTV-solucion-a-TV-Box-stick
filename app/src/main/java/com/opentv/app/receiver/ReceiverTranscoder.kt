package com.opentv.app.receiver

import android.media.MediaCodecInfo
import android.view.Surface
import com.opentv.app.connect.DidlLite
import com.opentv.app.connect.DlnaController
import com.opentv.app.connect.DlnaMessages
import com.opentv.app.connect.DlnaResult
import com.opentv.app.connect.DlnaSoap
import com.opentv.app.connect.LanAddress
import com.opentv.app.connect.UpnpDevice
import com.opentv.app.stream.HttpStreamServer
import com.opentv.app.stream.LanIp
import com.opentv.app.stream.PlayOutcome
import com.opentv.app.stream.ScreenEncoder
import com.opentv.app.stream.StreamHub
import com.opentv.app.stream.StreamLatency
import com.opentv.app.stream.StreamProfile
import com.opentv.app.stream.TsMuxer
import com.opentv.app.stream.TsPadding
import java.io.IOException
import java.net.Inet4Address
import java.security.SecureRandom
import kotlinx.coroutines.delay

/** Calidad de la re-emisión a la TV vieja. */
enum class ReencodeQuality(val label: String, val maxW: Int, val maxH: Int, val bitrate: Int) {
    P720("720p (recomendado para TV viejas)", 1280, 720, 5_000_000),
    P1080("1080p", 1920, 1080, 8_000_000),
}

/**
 * MOTOR DE RE-EMISIÓN («reconvertir para la TV vieja»): el reproductor del teléfono decodifica el video (cualquier formato/resolución
 * que el teléfono soporte), lo dibuja en la superficie de un codificador H.264 Main 720p/1080p, y el audio pasa por un codificador
 * AAC; ambos se empaquetan en MPEG-TS y se sirven por HTTP, y se le pide a la TV por DLNA que abra ese flujo (las mismas piezas del
 * DLNA que ya abre tu LG). La TV nunca recibe el archivo original. NO verificado en hardware. Debe usarse desde el hilo principal.
 */
class ReceiverTranscoder(private val dlna: DlnaController, private val tap: ReceiverAudioTap) {

    private var hub: StreamHub? = null
    private var server: HttpStreamServer? = null
    private var encoder: ScreenEncoder? = null
    private var audio: PcmAacEncoder? = null
    private var padder: Thread? = null
    private var device: UpnpDevice? = null
    private val profile = StreamProfile.AVC_TS

    @Volatile var url: String = ""; private set
    @Volatile var outWidth: Int = 0; private set
    @Volatile var outHeight: Int = 0; private set
    @Volatile var bitrate: Int = 0; private set

    val isOpen: Boolean get() = encoder != null
    val encodedFrames: Long get() = encoder?.encodedFrames?.get() ?: 0L
    val bytesSent: Long get() = server?.bytesSent?.get() ?: 0L
    val clients: Int get() = server?.activeClients ?: 0
    val audioFrames: Long get() = audio?.frames ?: 0L

    /**
     * Arma servidor + codificadores y devuelve la superficie donde el reproductor debe dibujar. [audioLeadUs] corrige el adelanto del
     * audio (el reproductor entrega el sonido antes de que suene).
     * @throws IOException si no hay red local o no se abre el servidor; RuntimeException si no hay codificador H.264.
     */
    fun open(srcW: Int, srcH: Int, quality: ReencodeQuality, audioLeadUs: () -> Long): Surface {
        close()
        val ip = LanIp.pick() ?: throw IOException("No hay una red Wi-Fi local activa.")
        val size = ReceiverSizing.fitSize(srcW, srcH, quality.maxW, quality.maxH)
        val lat = StreamLatency.STABLE
        val h = StreamHub(maxQueuedBytes = lat.hubQueueBytes)
        val srv = HttpStreamServer(h, randomToken(), acceptClient = this::isLan, profile = profile, sendBufferBytes = lat.sendBufferBytes)
        srv.originMs = System.currentTimeMillis()
        val originUs = System.nanoTime() / 1000
        val muxer = TsMuxer(true, lat.ptsOffset90, lat.pcrLead90)
        val aud = PcmAacEncoder(originUs, audioLeadUs) { adts, pts -> h.publish(muxer.muxAudio(adts, pts), false) }
        val enc = ScreenEncoder(
            profile, muxer, originUs, fps = 30, bitrate = quality.bitrate, iFrameSeconds = 1,
            avcLevel = MediaCodecInfo.CodecProfileLevel.AVCLevel4, width = size.first, height = size.second,
        ) { chunk, key -> h.publish(chunk, key) }
        try {
            val port = srv.start(ip)
            aud.start()
            val surface = enc.start()
            h.onSubscribe = { enc.requestKeyFrame() }
            tap.target = aud
            hub = h; server = srv; encoder = enc; audio = aud
            outWidth = size.first; outHeight = size.second; bitrate = quality.bitrate
            url = "http://${ip.hostAddress}:$port${srv.path}"
            padder = startPadder(h, lat.minRateBps)
            return surface
        } catch (e: IOException) {
            abort(enc, aud, srv); throw e
        } catch (e: RuntimeException) {
            abort(enc, aud, srv); throw e
        }
    }

    private fun abort(enc: ScreenEncoder, aud: PcmAacEncoder, srv: HttpStreamServer) {
        tap.target = null
        runCatching { enc.stop() }; runCatching { aud.stop() }; runCatching { srv.stop() }
        hub = null; server = null; encoder = null; audio = null
    }

    /**
     * Espera el primer cuadro codificado y recién entonces le pide a la TV que abra el flujo.
     * @return `null` si la TV confirmó (o ya descarga el video); si no, el motivo para mostrar.
     */
    suspend fun announce(target: UpnpDevice, title: String): String? {
        val started = System.currentTimeMillis()
        while (encodedFrames == 0L && isOpen && System.currentTimeMillis() - started < FIRST_FRAME_WAIT_MS) delay(100)
        if (!isOpen) return "La re-emisión se cerró antes de empezar."
        if (encodedFrames == 0L) return "El video no produjo imagen en ${FIRST_FRAME_WAIT_MS / 1000} s (¿formato que el teléfono no decodifica?)."
        device = target
        val meta = DidlLite.forUrl(url, title, profile.protocolInfo())
        val result = dlna.play(target, url, meta)
        var pulling = bytesSent > 0
        if (result != DlnaResult.Ok && !pulling) {
            val deadline = System.currentTimeMillis() + PULL_GRACE_MS
            while (!pulling && System.currentTimeMillis() < deadline) { delay(100); pulling = bytesSent > 0 }
        }
        return when (PlayOutcome.decide(result == DlnaResult.Ok, pulling)) {
            PlayOutcome.FAILED -> DlnaMessages.describe(target.friendlyName, DlnaSoap.ACTION_PLAY, result)
            else -> null
        }
    }

    /** Corta todo; si la TV estaba abierta le pide detener la reproducción. */
    suspend fun closeAndStopTv() {
        val d = device
        close()
        if (d != null) runCatching { dlna.stop(d) }
    }

    fun close() {
        tap.target = null
        padder?.interrupt(); padder = null
        runCatching { encoder?.stop() }; encoder = null
        runCatching { audio?.stop() }; audio = null
        runCatching { server?.stop() }; server = null
        hub = null
        url = ""
        device = null
    }

    private fun startPadder(h: StreamHub, rateBps: Long): Thread = Thread({
        val start = System.nanoTime()
        try {
            while (!Thread.currentThread().isInterrupted) {
                val elapsedMs = (System.nanoTime() - start) / 1_000_000
                val n = TsPadding.packetsNeeded(rateBps, elapsedMs, h.publishedBytes.get())
                if (n > 0) h.publish(TsPadding.nullPackets(n), false)
                Thread.sleep(20)
            }
        } catch (e: InterruptedException) { /* cierre */ }
    }, "opentv-receiver-padding").apply { isDaemon = true; start() }

    private fun isLan(a: java.net.InetAddress): Boolean = a is Inet4Address && LanAddress.isPrivateIpv4(a.hostAddress.orEmpty())

    private fun randomToken(): String {
        val b = ByteArray(12); SecureRandom().nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val FIRST_FRAME_WAIT_MS = 20_000L
        private const val PULL_GRACE_MS = 8_000L

    }
}
