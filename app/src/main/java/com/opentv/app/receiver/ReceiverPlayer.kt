package com.opentv.app.receiver

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.opentv.app.connect.DidlLite
import com.opentv.app.connect.DlnaController
import com.opentv.app.connect.DlnaResult
import com.opentv.app.connect.ExternalDisplayMonitor
import com.opentv.app.connect.OutputController
import com.opentv.app.connect.TvTarget
import com.opentv.app.connect.UpnpDevice
import com.opentv.app.iptv.TransmissionLocks
import com.opentv.app.transmission.TransmissionInfo
import com.opentv.app.transmission.TransmissionRegistry
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * El reproductor del receptor: ExoPlayer (decodifica casi cualquier cosa que el celular soporte) + los motores de salida a la TV
 * (ver [ReceiverEngine]). Todo se ejecuta en el hilo principal; las órdenes que llegan por red se pasan con [main].
 * NO verificado en hardware.
 */
@OptIn(UnstableApi::class)
class ReceiverPlayer(
    private val context: Context,
    private val dlna: DlnaController,
    private val output: OutputController,
    private val displays: ExternalDisplayMonitor,
    private val prefs: ReceiverPrefs,
) : ReceiverPlayback {

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val tap = ReceiverAudioTap()
    private val transcoder = ReceiverTranscoder(dlna, tap)
    private val locks = TransmissionLocks(context)
    lateinit var core: ReceiverCore

    val exo: ExoPlayer

    @Volatile private var cachedPos = 0L
    @Volatile private var cachedDur = -1L
    private var volume = 100
    private var muted = false
    private var wantPlay = false
    private var tracksKnown = false
    private var videoW = 0
    private var videoH = 0
    private var hasVideo = false
    private var engine: ReceiverEngine = ReceiverEngine.PHONE_SCREEN
    private var note = ""
    private var error: String? = null
    private var tvName = ""
    private var released = false
    private var resolving = false
    private var directActive = false
    private var directPaused = false
    private var directSince = 0L
    private var directAccum = 0L

    init {
        val factory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? =
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf<AudioProcessor>(tap.processor))
                    .build()
        }
        factory.setEnableDecoderFallback(true)
        exo = ExoPlayer.Builder(context, factory)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    core.onPlaybackEnded()
                    wantPlay = false
                    stopReencode(stopTv = true)
                }
                tick()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) core.onPlaybackStarted()
                tick()
            }

            override fun onPlayerError(e: PlaybackException) {
                error = "No se pudo reproducir: ${e.errorCodeName}"
                ReceiverLog.add("ERROR de reproducción: ${e.errorCodeName} ${e.cause?.message ?: ""}")
                core.onPlaybackError()
                wantPlay = false
                stopReencode(stopTv = true)
                tick()
            }

            override fun onTracksChanged(tracks: Tracks) {
                readVideo(tracks)
                maybeStartReencode()
                tick()
            }
        })
        main.post(object : Runnable {
            override fun run() {
                if (released) return
                tick()
                main.postDelayed(this, 500)
            }
        })
    }

    val tvDevice: UpnpDevice? get() = (output.target.value as? TvTarget.DlnaTarget)?.device

    // ------------------------------------------------------------------ ReceiverPlayback (pueden llamarlo hilos de red)

    override fun load(uri: String, metadata: String) { main.post { doLoad() } }

    override fun play() {
        main.post {
            wantPlay = true
            if (!resolving) startPlayback()
            tick()
        }
    }

    private fun startPlayback() {
        when (engine) {
            ReceiverEngine.DIRECT -> directPlay()
            ReceiverEngine.REENCODE -> { ensurePrepared(); if (!transcoder.isOpen) maybeStartReencode() else exo.playWhenReady = true }
            else -> { ensurePrepared(); exo.playWhenReady = true }
        }
    }

    override fun pause() {
        main.post {
            wantPlay = false; exo.playWhenReady = false
            if (directActive && !directPaused) {
                directAccum += System.currentTimeMillis() - directSince; directPaused = true
                tvDevice?.let { d -> scope.launch { dlna.pause(d) } }
            }
            tick()
        }
    }

    override fun stop() {
        main.post {
            wantPlay = false
            exo.stop(); exo.clearMediaItems()
            tracksKnown = false; hasVideo = false
            stopReencode(stopTv = true); stopDirect(stopTv = true)
            cachedPos = 0; cachedDur = -1
            tick()
        }
    }

    override fun seekMs(ms: Long) { main.post { exo.seekTo(ms.coerceAtLeast(0)); tick() } }
    override fun setVolume(percent: Int) { main.post { volume = percent; applyVolume() } }
    override fun setMute(mute: Boolean) { main.post { muted = mute; applyVolume() } }
    override fun positionMs(): Long = cachedPos
    override fun durationMs(): Long = cachedDur

    // ------------------------------------------------------------------ controles locales (pantalla del receptor)

    /** Play/pausa desde los botones de la pantalla: se informa a los controles remotos por eventos. */
    fun userTogglePlay() { if (wantPlay) core.handle("avt", "Pause", emptyMap()) else core.handle("avt", "Play", mapOf("Speed" to "1")) }
    fun userStop() { core.handle("avt", "Stop", emptyMap()) }
    fun userSeekBy(deltaMs: Long) { core.handle("avt", "Seek", mapOf("Unit" to "REL_TIME", "Target" to ReceiverXml.formatTime((cachedPos + deltaMs).coerceAtLeast(0)))) }
    fun userSeekTo(ms: Long) { core.handle("avt", "Seek", mapOf("Unit" to "REL_TIME", "Target" to ReceiverXml.formatTime(ms))) }

    /** El usuario cambió el motor de salida (o eligió otra TV): se vuelve a cargar lo que esté sonando con el motor nuevo. */
    fun applyEngineChoice() {
        main.post {
            if (core.uri.isEmpty()) { tick(); return@post }
            ReceiverLog.add("Cambio de motor/TV: se recarga la reproducción")
            doLoad(keepPlay = wantPlay)
        }
    }

    fun release() {
        released = true
        main.post {
            stopReencode(stopTv = true); stopDirect(stopTv = true)
            exo.release()
            scope.cancel()
            tick()
        }
    }

    // ------------------------------------------------------------------ interno

    private fun decide(): ReceiverEngine {
        val others = TransmissionRegistry.state.value.any { it.id != TX_ID }
        return EnginePolicy.decide(prefs.engine, others, displays.current() != null, tvDevice != null)
    }

    private fun ensurePrepared() {
        if (exo.mediaItemCount == 0 && core.uri.isNotEmpty()) {
            tracksKnown = false
            exo.setMediaItem(MediaItem.fromUri(core.uri)); exo.prepare()
        }
    }

    private fun doLoad(keepPlay: Boolean = false) {
        stopReencode(stopTv = true); stopDirect(stopTv = true)
        wantPlay = keepPlay; error = null; tracksKnown = false; hasVideo = false; videoW = 0; videoH = 0
        cachedPos = 0; cachedDur = -1; directAccum = 0
        ReceiverLog.add("Recibido: ${core.title} ← ${core.uri.take(110)}")
        val pref = prefs.engine
        val wantsTv = pref == ReceiverEngine.AUTO || pref == ReceiverEngine.DIRECT || pref == ReceiverEngine.REENCODE
        if (tvDevice == null && wantsTv && TransmissionRegistry.state.value.none { it.id != TX_ID }) {
            resolving = true; note = "Buscando la TV…"; tick()
            scope.launch {
                autoSelectTv()
                resolving = false
                startLoad()
            }
        } else startLoad()
    }

    /** Elige sola la TV: la recordada si aparece; si hay una sola, esa. Con varias y ninguna recordada, la primera (se puede cambiar en la pantalla del receptor). */
    private suspend fun autoSelectTv() {
        val found = runCatching { dlna.discover() }.getOrDefault(emptyList())
        ReceiverLog.add("Búsqueda de TV: ${found.size} encontrada(s)" + if (found.isNotEmpty()) " (" + found.joinToString { it.friendlyName } + ")" else "")
        val pick = found.firstOrNull { it.udn == prefs.tvUdn } ?: found.firstOrNull() ?: return
        output.select(TvTarget.DlnaTarget(pick))
        prefs.tvUdn = pick.udn
        ReceiverLog.add("TV de destino: ${pick.friendlyName}")
    }

    private fun startLoad() {
        engine = decide()
        ReceiverLog.add("Motor elegido: ${engine.label}")
        note = when (engine) {
            ReceiverEngine.DIRECT -> "Se envía directo a ${tvDevice?.friendlyName ?: "la TV"} (sin convertir)."
            ReceiverEngine.REENCODE -> "Se re-emite a ${tvDevice?.friendlyName ?: "la TV"} (convertido)."
            ReceiverEngine.EXTERNAL_DISPLAY -> "Se muestra en la pantalla externa."
            else -> if (TransmissionRegistry.state.value.isNotEmpty()) "Se ve en el celular y la transmisión activa lo lleva a la TV." else "Se ve en el celular."
        }
        if (engine != ReceiverEngine.DIRECT) {
            exo.setMediaItem(MediaItem.fromUri(core.uri))
            exo.playWhenReady = false
            exo.prepare()
        }
        applyVolume()
        tick()
        runCatching {
            context.startActivity(Intent(context, ReceiverActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        if (wantPlay) startPlayback()
    }

    // ---- motor DIRECTO: la TV baja el enlace por su cuenta (igual que la proyección DLNA)

    private fun directPlay() {
        val dev = tvDevice ?: run { fallbackToPhone("No hay una TV elegida."); return }
        if (directActive) {
            if (directPaused) { directPaused = false; directSince = System.currentTimeMillis(); scope.launch { dlna.resume(dev) }; core.onPlaybackStarted() }
            return
        }
        directActive = true; directPaused = false; directSince = System.currentTimeMillis()
        val meta = core.metadata.ifBlank { DidlLite.forUrl(core.uri, core.title) }
        scope.launch {
            val res = dlna.play(dev, core.uri, meta)
            if (res == DlnaResult.Ok) {
                ReceiverLog.add("Directo a ${dev.friendlyName}: la TV aceptó el enlace")
                core.onPlaybackStarted()
                note = "Enviado directo a ${dev.friendlyName}. Si la TV no lo reproduce, tocá «Convertir para la TV»."
                error = null
            } else {
                ReceiverLog.add("Directo a ${dev.friendlyName} falló ($res): se convierte para la TV")
                directActive = false
                switchToReencode("La TV no aceptó el enlace directo; se convierte para ella.")
            }
            tick()
        }
    }

    private fun switchToReencode(why: String) {
        engine = ReceiverEngine.REENCODE
        note = why
        exo.setMediaItem(MediaItem.fromUri(core.uri))
        exo.playWhenReady = false
        exo.prepare()
        applyVolume()
    }

    private fun stopDirect(stopTv: Boolean) {
        if (!directActive) return
        directActive = false; directPaused = false; directAccum = 0
        if (stopTv) tvDevice?.let { d -> scope.launch { dlna.stop(d) } }
    }

    private fun readVideo(tracks: Tracks) {
        tracksKnown = true
        var f: androidx.media3.common.Format? = null
        for (g in tracks.groups) {
            if (g.type != C.TRACK_TYPE_VIDEO || g.length == 0) continue
            for (i in 0 until g.length) if (g.isTrackSelected(i)) { f = g.getTrackFormat(i); break }
            if (f != null) break
        }
        if (f == null) { hasVideo = false; videoW = 0; videoH = 0; return }
        hasVideo = true
        var w = if (f.width > 0) f.width else 1280
        var h = if (f.height > 0) f.height else 720
        if (f.pixelWidthHeightRatio > 0f && f.pixelWidthHeightRatio != 1f) w = (w * f.pixelWidthHeightRatio).toInt()
        if (f.rotationDegrees == 90 || f.rotationDegrees == 270) { val t = w; w = h; h = t }
        videoW = w; videoH = h
    }

    private fun maybeStartReencode() {
        if (engine != ReceiverEngine.REENCODE || transcoder.isOpen || !wantPlay || !tracksKnown) return
        if (!hasVideo) { fallbackToPhone("Este contenido es solo audio: suena en el celular.", isError = false); return }
        val dev = tvDevice ?: run { fallbackToPhone("No hay una TV elegida para re-emitir."); return }
        try {
            val lead = { prefs.audioLeadMs * 1000L }
            val surface = transcoder.open(videoW, videoH, prefs.quality, lead)
            exo.setVideoSurface(surface)
            locks.acquire()
            tvName = dev.friendlyName
            note = "Re-emitiendo a ${dev.friendlyName}: ${transcoder.outWidth}×${transcoder.outHeight} H.264 + AAC."
            applyVolume()
            exo.playWhenReady = true
            publishTransmission()
            scope.launch {
                val err = transcoder.announce(dev, core.title)
                if (err != null) fallbackToPhone(err) else { error = null; tick() }
            }
        } catch (e: IOException) {
            fallbackToPhone("No se pudo iniciar la re-emisión: ${e.message ?: "error de red"}")
        } catch (e: RuntimeException) {
            fallbackToPhone("No se pudo iniciar la re-emisión (${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}).")
        }
    }

    private fun fallbackToPhone(reason: String, isError: Boolean = true) {
        ReceiverLog.add((if (isError) "ERROR: " else "") + reason)
        stopReencode(stopTv = false)
        engine = ReceiverEngine.PHONE_SCREEN
        if (isError) error = reason else note = reason
        exo.playWhenReady = wantPlay
        tick()
    }

    private fun stopReencode(stopTv: Boolean) {
        TransmissionRegistry.remove(TX_ID)
        if (!transcoder.isOpen) return
        runCatching { exo.clearVideoSurface() }
        if (stopTv) scope.launch { transcoder.closeAndStopTv() } else transcoder.close()
        locks.release()
        tvName = ""
        applyVolume()
    }

    private fun publishTransmission() {
        TransmissionRegistry.publish(
            TransmissionInfo(
                id = TX_ID, technology = "Receptor OpenTV → TV", width = transcoder.outWidth, height = transcoder.outHeight,
                requestedFps = 30, encodedFps = null, bitrateKbps = transcoder.bitrate / 1000,
                audio = "AAC re-codificado", screenAspect = null, detail = tvName.ifEmpty { null },
            ),
        ) { main.post { userStop() } }
    }

    private fun applyVolume() {
        exo.volume = if (muted || transcoder.isOpen) 0f else (volume / 100f).coerceIn(0f, 1f)
    }

    private fun tick() {
        if (released && !::core.isInitialized) return
        cachedPos = exo.currentPosition.coerceAtLeast(0)
        cachedDur = if (exo.duration == C.TIME_UNSET) -1 else exo.duration
        if (directActive) { cachedPos = directAccum + if (directPaused) 0 else System.currentTimeMillis() - directSince; cachedDur = -1 }
        if (!::core.isInitialized) return
        val size = if (hasVideo) "${videoW}×${videoH}" else ""
        val info = if (transcoder.isOpen) {
            "${transcoder.outWidth}×${transcoder.outHeight} · video ${transcoder.encodedFrames} cuadros · audio ${transcoder.audioFrames} · TV conectada: ${transcoder.clients}"
        } else ""
        ReceiverHub.update {
            it.copy(
                hasMedia = core.uri.isNotEmpty(), title = if (core.uri.isEmpty()) "" else core.title, transport = core.state.upnp,
                engine = if (core.uri.isEmpty()) null else engine, engineNote = note, error = error,
                positionMs = cachedPos, durationMs = cachedDur, videoSize = size, tvName = tvName, reencodeInfo = info,
            )
        }
    }

    companion object { const val TX_ID = "receiver-reencode" }
}
