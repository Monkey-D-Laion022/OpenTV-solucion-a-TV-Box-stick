package com.opentv.app.proto

/**
 * Control de bitrate del emisor a partir de lo que informa el receptor. Reglas simples y explicables (no un
 * algoritmo de red sofisticado): si el receptor acumula demasiado búfer o descarta tramas, se baja; si lleva varios
 * informes seguidos sanos, se sube de a poco hasta el máximo pedido. Lógica pura.
 */
class OtBitrateController(
    private val maxBps: Long,
    // Piso de calidad: con 3 Mbit pedidos, la ronda 7 mostró que el control caía a 375 kbit/s (max/8) y la imagen salía pixelada.
    // Por debajo de ~1,5 Mbit un 720p30 de pantalla se ve mal; el piso es el mayor entre max/4 y min(max, 1,5 Mbit).
    private val minBps: Long = maxOf(maxBps / 4, minOf(maxBps, 1_500_000L)),
    private val startBps: Long = maxBps,
    private val targetBufferMs: Int = 200,
) {
    var currentBps: Long = startBps.coerceIn(minBps, maxBps)
        private set
    private var healthyStreak = 0
    private var lastDropped = 0L
    private var lastLate = 0L
    /** Informes (1 por segundo) desde el último cambio de bitrate. Cada cambio de bitrate puede costar una pausa al codificador de hardware: se espacian. */
    private var sinceChange = COOLDOWN_REPORTS

    companion object {
        /** Bloques de audio vacíos por informe a partir de los cuales se considera atraso real (≈ 200 ms con bloques de 256 muestras a 48 kHz). */
        const val LATE_SOFT_BLOCKS = 40L
        /** Tras un cambio, mínimo de informes antes de otro cambio suave / de subida (el fuerte espera menos). Ronda 11: pausas de 1-2 s cada ~10 s en la PS3. */
        const val COOLDOWN_REPORTS = 8
        const val HARD_COOLDOWN_REPORTS = 3
    }

    /** Devuelve el nuevo bitrate si hay que cambiarlo, o `null` si no. */
    fun onStats(stats: OtStats): Long? {
        val newDrops = stats.dropped - lastDropped
        val newLate = stats.lateFrames - lastLate
        lastDropped = stats.dropped
        lastLate = stats.lateFrames
        // «late» del receptor = bloques de audio vacíos (5 ms c/u en la PS3): una pausa del emisor/Wi‑Fi de 1-3 s suma cientos de golpe sin que
        // el receptor vaya lento. Bajar fuerte por eso (x0,7 en cada pausa, cada ~20 s) hundía el bitrate. Ahora solo baja suave (x0,9) si son muchos.
        val hard = newDrops > 0 || stats.bufferMs > targetBufferMs * 3
        val soft = newLate > LATE_SOFT_BLOCKS
        sinceChange++
        if ((hard && sinceChange >= HARD_COOLDOWN_REPORTS) || (!hard && soft && sinceChange >= COOLDOWN_REPORTS)) {
            healthyStreak = 0
            val next = (if (hard) currentBps * 7 / 10 else currentBps * 9 / 10).coerceAtLeast(minBps)
            return if (next != currentBps) { currentBps = next; sinceChange = 0; next } else null
        }
        if (hard || soft) { healthyStreak = 0; return null }
        if (stats.bufferMs <= targetBufferMs) healthyStreak++ else healthyStreak = 0
        if (healthyStreak >= 4 && currentBps < maxBps && sinceChange >= COOLDOWN_REPORTS) {
            healthyStreak = 0
            val next = (currentBps * 12 / 10).coerceAtMost(maxBps)
            if (next != currentBps) { currentBps = next; sinceChange = 0; return next }
        }
        return null
    }
}

/**
 * Decide si una trama saliente se envía o se descarta cuando el receptor va lento. TCP nunca pierde datos, así que
 * la "pérdida" aparece como cola creciente: si la cola supera el tope se descarta lo que no sea clave y se vuelve
 * a enviar desde el próximo fotograma clave (el receptor lo pide con REQUEST_KEYFRAME si hace falta).
 */
class OtSendGate(private val maxQueuedBytes: Int) {
    private var skipping = false

    /** [queuedBytes]: bytes ya aceptados pero todavía sin salir hacia ese receptor. */
    fun allow(queuedBytes: Int, keyStart: Boolean): Boolean {
        if (skipping) {
            if (keyStart && queuedBytes < maxQueuedBytes / 2) { skipping = false; return true }
            return false
        }
        if (queuedBytes > maxQueuedBytes) { skipping = true; return keyStart && false }
        return true
    }

    val isSkipping: Boolean get() = skipping
}

/** Topes que el receptor pide en ACCEPT (puede pedir MENOS de lo ofrecido, nunca más). 0 = sin tope. */
data class OtAcceptCaps(val bitrateBps: Long, val fps: Int) {
    companion object {
        fun resolve(offeredBps: Long, offeredFps: Int, accept: OtAccept): OtAcceptCaps = OtAcceptCaps(
            bitrateBps = if (accept.bitrateBps in 200_000 until offeredBps) accept.bitrateBps else offeredBps,
            fps = if (accept.fps in 1 until offeredFps) accept.fps else 0,
        )
    }
}

/**
 * Control de congestión DEL EMISOR (ronda 15). La telemetría real de la PS3 mostró que el teléfono codifica 60 fps sin atraso, pero el enlace Wi‑Fi solo
 * sostenía ~3–5 Mbit/s mientras el codificador pedía 10 Mbit/s: la cola de envío llegaba a 2–4 MB (segundos de retraso), las escrituras al socket tardaban
 * hasta 1,7 s y cada descarte pedía un fotograma clave (hasta 40 Mbit/s de ráfaga). El receptor no puede ver esa cola, así que el emisor la mide:
 * si la cola crece o el socket se frena, baja el tope de bitrate a ~85 % de lo que el enlace realmente entrega; si está sano varios segundos, sube de a poco.
 * El bitrate efectivo es el MENOR entre este tope y el del [OtBitrateController].
 */
class OtCongestion(private val maxBps: Long, private val minBps: Long = 1_500_000L, startBps: Long = maxBps) {
    var capBps: Long = startBps.coerceIn(minBps, maxBps); private set
    private var failCap = Long.MAX_VALUE   // tope al que el enlace colapsó la última vez: cerca de él se sube despacio (evita el diente de sierra 4→8→colapso)
    private val recent = LongArray(10)      // entregado en los últimos 10 s en los que había cola (capacidad real del enlace)
    private var idx = 0
    private var calm = 0
    private var holdDown = 0
    private var lastGood = maxBps     // último tope que se sostuvo ≥10 s sin cola: tras un bache se vuelve a él rápido
    private var stable = 0

    private fun peak(): Long { var m = 0L; for (v in recent) if (v > m) m = v; return m }

    /** Una vez por segundo. [deliveredBps]: bits/s realmente escritos al socket; [queuedBytes]: cola de envío; [sendMaxMs]: escritura más lenta del segundo. */
    fun onSecond(deliveredBps: Long, queuedBytes: Int, sendMaxMs: Long): Long? {
        val before = capBps
        val backlog = queuedBytes > QUEUE_HIGH
        val stall = sendMaxMs > SEND_SLOW_MS
        recent[idx] = if (queuedBytes > QUEUE_LOW && !stall) deliveredBps else 0L
        idx = (idx + 1) % recent.size
        if (holdDown > 0) holdDown--
        if (backlog || stall) {
            calm = 0; stable = 0
            // Cola sostenida: el enlace rinde ~ lo que entregó en sus mejores segundos recientes. Un único corte puntual del Wi‑Fi (escritura lenta con cola chica)
            // solo baja un 15 %: antes un solo corte hundía el tope hasta el piso y la imagen quedaba degradada ("dientes de sierra").
            val target = if (backlog && peak() > 0) (peak() * 0.85).toLong().coerceAtLeast(capBps / 2) else if (holdDown == 0) (capBps * 0.85).toLong() else capBps
            capBps = minOf(capBps, maxOf(minBps, target))
            if (capBps < before) { holdDown = 3; if (backlog) failCap = minOf(failCap, before) }
        } else if (queuedBytes < QUEUE_LOW && sendMaxMs < 100) {
            if (++stable >= 10) { lastGood = capBps; stable = 0; if (failCap != Long.MAX_VALUE) failCap = minOf(maxBps, failCap + failCap / 10) }
            if (++calm >= 2 && holdDown == 0) {
                val fast = capBps < lastGood && capBps < failCap / 10 * 8                      // lejos del punto donde colapsó: recuperación rápida
                val step = if (fast) capBps / 4 + 100_000 else capBps / 20 + 50_000            // cerca de él: sondeo lento
                capBps = minOf(maxBps, capBps + step); calm = 0
            }
        } else { calm = 0; stable = 0 }
        return if (capBps != before) capBps else null
    }

    companion object { const val QUEUE_HIGH = 256 * 1024; const val QUEUE_LOW = 96 * 1024; const val SEND_SLOW_MS = 300L }
}

/** Limita las peticiones de fotograma clave (un descarte por segundo ya no genera cientos de peticiones). */
class OtKeyFrameLimiter(private val minGapMs: Long = 2_000L) {
    private var last = Long.MIN_VALUE / 2
    fun allow(nowMs: Long): Boolean { if (nowMs - last < minGapMs) return false; last = nowMs; return true }
}
