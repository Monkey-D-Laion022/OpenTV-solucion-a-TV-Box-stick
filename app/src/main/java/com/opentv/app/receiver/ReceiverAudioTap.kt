package com.opentv.app.receiver

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer

/**
 * Copia el audio decodificado que ExoPlayer manda a los parlantes hacia el codificador de la re-emisión ([target]).
 * Con [target] nulo no hace nada (costo casi cero). Se engancha en el reproductor con [processor].
 */
@OptIn(UnstableApi::class)
class ReceiverAudioTap : TeeAudioProcessor.AudioBufferSink {
    @Volatile private var current: PcmAacEncoder? = null

    /** Al asignar un codificador se le informa el formato de audio vigente. */
    var target: PcmAacEncoder?
        get() = current
        set(value) { current = value; value?.configure(rate, channels, pcm16) }

    @Volatile private var rate = 48_000
    @Volatile private var channels = 2
    @Volatile private var pcm16 = true

    val processor: TeeAudioProcessor = TeeAudioProcessor(this)

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        rate = sampleRateHz; channels = channelCount; pcm16 = encoding == C.ENCODING_PCM_16BIT
        current?.configure(rate, channels, pcm16)
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        val t = current ?: return
        t.feed(buffer)
    }
}
