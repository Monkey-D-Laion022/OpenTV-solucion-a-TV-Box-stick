package com.opentv.app.receiver

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import com.opentv.app.stream.Adts
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Convierte el audio que decodifica el reproductor (PCM de 16 bits, cualquier frecuencia y 1/2/6 canales) en AAC-LC estéreo de
 * 48 kHz con cabecera ADTS, listo para el TS que se manda a la TV vieja. Si el reproductor no entrega audio (pausa, video sin
 * sonido) rellena con silencio para que la pista de audio del TS nunca se corte (varios TV se traban si falta).
 * Los tiempos (PTS) son relativos a [originUs] (mismo reloj del video: `System.nanoTime()/1000`).
 */
class PcmAacEncoder(
    private val originUs: Long,
    private val audioLeadUs: () -> Long,
    private val onAdts: (adts: ByteArray, ptsUs: Long) -> Unit,
) {
    private val lock = Any()
    private var codec: MediaCodec? = null
    @Volatile private var running = false
    private var filler: Thread? = null

    private var srcRate = OUT_RATE
    private var srcChannels = 2
    private var pcm16 = true
    private var fifo = ShortArray(0)
    private var phase = 0.0
    private var prevL = 0
    private var prevR = 0
    private var nextPtsUs = -1L

    /** Cuadros AAC entregados (para comprobar que de verdad sale audio). */
    @Volatile var frames: Long = 0; private set
    /** Cuadros que salieron de PCM real (no relleno de silencio). */
    @Volatile var realFrames: Long = 0; private set

    fun start() {
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, OUT_RATE, 2).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAME_SHORTS * 2 * 2)
            }
            enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
        } catch (e: RuntimeException) {
            runCatching { enc.release() }
            throw e
        }
        codec = enc
        running = true
        filler = Thread({
            try {
                while (running) {
                    Thread.sleep(20)
                    synchronized(lock) { fillSilence() }
                }
            } catch (e: InterruptedException) { /* cierre */ }
        }, "opentv-receiver-audio-fill").apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        filler?.interrupt(); filler = null
        synchronized(lock) {
            codec?.let { runCatching { it.stop() }; runCatching { it.release() } }
            codec = null
        }
    }

    /** El reproductor cambió el formato de audio (nueva pista). */
    fun configure(sampleRate: Int, channels: Int, is16bit: Boolean) {
        synchronized(lock) {
            srcRate = if (sampleRate > 0) sampleRate else OUT_RATE
            srcChannels = if (channels > 0) channels else 2
            pcm16 = is16bit
            phase = 0.0; prevL = 0; prevR = 0
        }
    }

    /** Llega audio decodificado (se copia lo necesario: no se guarda la referencia). */
    fun feed(buffer: ByteBuffer) {
        synchronized(lock) {
            if (!running || !pcm16 || codec == null) return
            val out = resample(toStereo(buffer, srcChannels))
            if (out.isEmpty()) return
            fifo = fifo + out
            while (fifo.size >= FRAME_SHORTS) {
                encode(fifo.copyOfRange(0, FRAME_SHORTS), real = true)
                fifo = fifo.copyOfRange(FRAME_SHORTS, fifo.size)
            }
        }
    }

    private fun nowRel() = System.nanoTime() / 1000 - originUs

    private fun fillSilence() {
        if (!running || codec == null) return
        val lead = audioLeadUs()
        val now = nowRel()
        if (nextPtsUs < 0) nextPtsUs = now + lead
        var guard = 0
        while (nextPtsUs < now + lead - SILENCE_GAP_US && guard++ < 40) encode(ShortArray(FRAME_SHORTS), real = false)
    }

    private fun encode(samples: ShortArray, real: Boolean) {
        val enc = codec ?: return
        val now = nowRel()
        val lead = audioLeadUs()
        // Si el PTS quedó muy atrás del reloj (pausa, salto) se reancla; si el reproductor entrega de golpe, el PTS sigue por conteo.
        if (nextPtsUs < 0 || nextPtsUs < now + lead - MAX_BEHIND_US) nextPtsUs = now + lead
        var idx = enc.dequeueInputBuffer(5_000)
        if (idx < 0) { drainOutput(enc); idx = enc.dequeueInputBuffer(5_000) }
        if (idx < 0) return
        val input = enc.getInputBuffer(idx) ?: return
        input.clear()
        input.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples)
        enc.queueInputBuffer(idx, 0, FRAME_SHORTS * 2, nextPtsUs, 0)
        nextPtsUs += FRAME_US
        if (real) realFrames++
        drainOutput(enc)
    }

    private fun drainOutput(enc: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val out = try { enc.dequeueOutputBuffer(info, 0) } catch (e: IllegalStateException) { return }
            if (out < 0) return
            val buf = enc.getOutputBuffer(out)
            if (buf != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val aac = ByteArray(info.size)
                buf.position(info.offset); buf.get(aac)
                frames++
                onAdts(Adts.header(aac.size) + aac, info.presentationTimeUs)
            }
            enc.releaseOutputBuffer(out, false)
        }
    }

    // ------------------------------------------------------------- conversión (lógica pura, probada en la JVM)

    companion object {
        const val OUT_RATE = 48_000
        const val FRAME_SAMPLES = 1024
        const val FRAME_SHORTS = FRAME_SAMPLES * 2
        const val FRAME_US = FRAME_SAMPLES * 1_000_000L / OUT_RATE
        private const val MAX_BEHIND_US = 300_000L
        private const val SILENCE_GAP_US = 100_000L

        /** PCM 16 bits little-endian de [channels] canales → estéreo intercalado. 6 canales: mezcla con el central y los traseros. */
        fun toStereo(buffer: ByteBuffer, channels: Int): ShortArray {
            val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            val base = b.position()
            val ch = if (channels <= 0) 2 else channels
            val frames = b.remaining() / (2 * ch)
            val out = ShortArray(frames * 2)
            for (i in 0 until frames) {
                val p = base + i * ch * 2
                val s0 = b.getShort(p).toInt()
                var l = s0
                var r = if (ch >= 2) b.getShort(p + 2).toInt() else s0
                if (ch >= 6) {
                    val c = b.getShort(p + 4) * 0.707
                    val sl = b.getShort(p + 8) * 0.707
                    val sr = b.getShort(p + 10) * 0.707
                    l = (s0 + c + sl).toInt(); r = (r + c + sr).toInt()
                }
                out[i * 2] = l.coerceIn(-32768, 32767).toShort()
                out[i * 2 + 1] = r.coerceIn(-32768, 32767).toShort()
            }
            return out
        }
    }

    /** Interpolación lineal de estéreo intercalado desde [srcRate] a 48 kHz, conservando la fase entre llamadas. */
    private fun resample(inp: ShortArray): ShortArray {
        val frames = inp.size / 2
        if (frames == 0) return ShortArray(0)
        if (srcRate == OUT_RATE) { prevL = inp[frames * 2 - 2].toInt(); prevR = inp[frames * 2 - 1].toInt(); return inp }
        val ratio = srcRate.toDouble() / OUT_RATE
        val out = ShortArray(((frames / ratio).toInt() + 4) * 2)
        var o = 0
        while (phase < frames - 1 && o + 1 < out.size) {
            val i = Math.floor(phase).toInt()
            val f = phase - i
            val aL = if (i < 0) prevL else inp[i * 2].toInt()
            val aR = if (i < 0) prevR else inp[i * 2 + 1].toInt()
            val bL = inp[(i + 1) * 2].toInt()
            val bR = inp[(i + 1) * 2 + 1].toInt()
            out[o++] = (aL + (bL - aL) * f).toInt().toShort()
            out[o++] = (aR + (bR - aR) * f).toInt().toShort()
            phase += ratio
        }
        phase -= frames
        prevL = inp[frames * 2 - 2].toInt(); prevR = inp[frames * 2 - 1].toInt()
        return out.copyOf(o)
    }
}
