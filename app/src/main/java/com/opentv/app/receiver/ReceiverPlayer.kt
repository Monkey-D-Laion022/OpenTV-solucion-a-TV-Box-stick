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
import com.opentv.app.connect.DlnaController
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
    dlna: DlnaController,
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
            ensurePrepared()
            if (engine == ReceiverEngine.REENCODE && !transcoder.isOpen) maybeStartReencode() else exo.playWhenReady = true
            tick()
        }
    }

    override fun pause() { main.post { wantPlay = false; exo.playWhenReady = false; tick() } }

    override fun stop() {
        main.post {
            wantPlay = false
            exo.stop(); exo.clearMediaItems()
            tracksKnown = false; hasVideo = false
            stopReencode(stopTv = true)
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

    /** El usuario cambió el motor de salida (o eligió otra TV). */
    fun applyEngineChoice() {
        main.post {
            val wanted = decide()
            if (wanted == engine && !(wanted == ReceiverEngine.REENCODE && !transcoder.isOpen)) { tick(); return@post }
            if (engine == ReceiverEngine.REENCODE) stopReencode(stopTv = true)
            engine = wanted
            error = null
            if (engine == ReceiverEngine.REENCODE) {
                exo.playWhenReady = false
                maybeStartReencode()
            } else {
                exo.playWhenReady = wantPlay
            }
            tick()
        }
    }

    fun release() {
        released = true
        main.post {
            stopReencode(stopTv = true)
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

    private fun doLoad() {
        stopReencode(stopTv = true)
        wantPlay = false; error = null; tracksKnown = false; hasVideo = false; videoW = 0; videoH = 0
        cachedPos = 0; cachedDur = -1
        engine = decide()
        note = when (engine) {
            ReceiverEngine.REENCODE -> "Se re-emite a ${tvDevice?.friendlyName ?: "la TV"} (convertido)."
            ReceiverEngine.EXTERNAL_DISPLAY -> "Se muestra en la pantalla externa."
            else -> if (TransmissionRegistry.state.value.isNotEmpty()) "Se ve en el celular y la transmisión activa lo lleva a la TV." else "Se ve en el celular."
        }
        exo.setMediaItem(MediaItem.fromUri(core.uri))
        exo.playWhenReady = false
        exo.prepare()
        applyVolume()
        tick()
        runCatching {
            context.startActivity(Intent(context, ReceiverActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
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
