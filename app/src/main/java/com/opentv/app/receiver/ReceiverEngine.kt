package com.opentv.app.receiver

/** Cómo sale el video recibido hacia la TV. */
enum class ReceiverEngine(val id: String, val label: String, val help: String) {
    AUTO("auto", "Automático", "OpenTV elige el mejor motor según lo que haya conectado."),
    PHONE_SCREEN("screen", "Pantalla del celular", "Se ve en el celular; si hay una transmisión activa (IPTV, Miracast, Link, web) la lleva a la TV."),
    EXTERNAL_DISPLAY("external", "Pantalla externa", "Se dibuja a resolución nativa en la pantalla HDMI/inalámbrica que Android detecta."),
    DIRECT("direct", "Directo a la TV (rápido)", "Le pasa el enlace del video a la TV por DLNA, igual que «Proyección DLNA»: arranca al toque, sin convertir. La TV tiene que saber reproducir ese formato."),
    REENCODE("reencode", "Re-emitir a la TV (convierte)", "El celular decodifica y la TV recibe H.264 720p/1080p + AAC por DLNA: sirve para TV viejas."),
    ;

    companion object { fun from(id: String?) = values().firstOrNull { it.id == id } ?: AUTO }
}

/** Elección del motor. Lógica pura. */
object EnginePolicy {
    fun decide(pref: ReceiverEngine, screenTransmissionActive: Boolean, hasExternalDisplay: Boolean, hasDlnaTv: Boolean): ReceiverEngine = when (pref) {
        ReceiverEngine.AUTO -> when {
            screenTransmissionActive -> ReceiverEngine.PHONE_SCREEN
            hasDlnaTv -> ReceiverEngine.DIRECT
            hasExternalDisplay -> ReceiverEngine.EXTERNAL_DISPLAY
            else -> ReceiverEngine.PHONE_SCREEN
        }
        ReceiverEngine.REENCODE, ReceiverEngine.DIRECT -> if (hasDlnaTv) pref else ReceiverEngine.PHONE_SCREEN
        ReceiverEngine.EXTERNAL_DISPLAY -> if (hasExternalDisplay) pref else ReceiverEngine.PHONE_SCREEN
        else -> pref
    }
}


object ReceiverSizing {
    /** Tamaño de salida: cabe en [maxW]×[maxH], conserva la proporción, no agranda y es par (lo exige H.264). */
    fun fitSize(srcW: Int, srcH: Int, maxW: Int, maxH: Int): Pair<Int, Int> {
        if (srcW <= 0 || srcH <= 0) return maxW to maxH
        val scale = minOf(1.0, maxW.toDouble() / srcW, maxH.toDouble() / srcH)
        var w = (srcW * scale).toInt()
        var h = (srcH * scale).toInt()
        w = maxOf(2, w - w % 2); h = maxOf(2, h - h % 2)
        return w to h
    }
}
