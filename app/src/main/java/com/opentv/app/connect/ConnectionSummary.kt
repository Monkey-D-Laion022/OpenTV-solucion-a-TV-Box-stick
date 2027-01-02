package com.opentv.app.connect

import com.opentv.app.navigation.Routes
import com.opentv.app.transmission.TransmissionInfo

/** Una forma de conectar el celular a una TV que se puede iniciar. [route] nulo = acción especial (ver [ConnectionSummary.ACTION_RECEIVER]). */
data class ConnAvailable(val id: String, val title: String, val subtitle: String, val route: String?)

/** Una conexión que está funcionando ahora. */
data class ConnActive(val id: String, val title: String, val detail: String)

data class ConnSnapshot(val active: List<ConnActive>, val available: List<ConnAvailable>, val updatedAt: Long) {
    val connected: Boolean get() = active.isNotEmpty()

    /** «Conectado por IPTV + Pantalla externa» o «Sin conexión». */
    fun headline(): String = if (active.isEmpty()) "Sin conexión a una TV" else "Conectado por " + active.joinToString(" + ") { it.title }
}

/**
 * Resumen único de conexiones que usan los tres homes: cuando no hay nada conectado se ofrecen TODAS las formas disponibles con su función;
 * apenas el celular se conecta o manda señal, ese listado desaparece y se muestra de qué manera está conectado. Lógica PURA: se prueba en la JVM.
 */
object ConnectionSummary {
    const val ACTION_RECEIVER = "receiver"

    val available: List<ConnAvailable> = listOf(
        ConnAvailable("iptv", "IPTV (canal en vivo)", "Tu pantalla como canal 1080p60 para una TV con IPTV/navegador", Routes.IPTV),
        ConnAvailable("web", "Navegador de la TV (/tv)", "La TV abre una dirección corta y ve tu pantalla con sonido", Routes.BROWSER),
        ConnAvailable("dlna", "Proyección DLNA", "Para TV con DLNA sin Miracast", Routes.DLNA_MIRROR),
        ConnAvailable("miracast", "Miracast / Wi-Fi Display", "Duplicar la pantalla directo a la TV, 720p60 / 1080p", Routes.WFD_DIAGNOSTIC),
        ConnAvailable("mirror", "Espejo nativo 16:9", "Transmisión del sistema con 16:9 forzado (Shizuku)", Routes.MIRROR),
        ConnAvailable("link", "OpenTV Link (PS3 y receptores)", "Enviar la pantalla al receptor OpenTV de la PS3", Routes.LINK_SEND),
        ConnAvailable("cast", "Enviar un video a una TV", "Elegir una TV DLNA/Cast y mandarle un enlace", Routes.CONNECT),
        ConnAvailable(ACTION_RECEIVER, "Recibir desde otras apps", "«Transmitir a OpenTV» desde VLC, Plex, galería… y reconvertir para TV vieja", null),
    )

    data class Inputs(
        val transmissions: List<TransmissionInfo> = emptyList(),
        val externalDisplay: String? = null,
        val outputName: String? = null,
        val outputProtocol: String = "",
        val projectionDevice: String? = null,
        val miracastRunning: Boolean = false,
        val receiverTitle: String? = null,
        val receiverEngine: String = "",
    )

    fun compose(i: Inputs, now: Long): ConnSnapshot {
        val active = ArrayList<ConnActive>()
        for (t in i.transmissions) {
            val base = "${t.width}×${t.height} · ${t.requestedFps} fps"
            active += ConnActive("tx:${t.id}", label(t.technology), base + (t.detail?.let { " · $it" } ?: ""))
        }
        i.projectionDevice?.let { active += ConnActive("projection", "Proyección DLNA", "a $it") }
        if (i.miracastRunning) active += ConnActive("miracast", "Miracast / Wi-Fi Display", "sesión Wi-Fi Direct activa")
        i.externalDisplay?.let { active += ConnActive("display", "Pantalla externa", "$it (HDMI o inalámbrica)") }
        i.outputName?.let { active += ConnActive("output", "Salida elegida", "$it · ${i.outputProtocol}") }
        i.receiverTitle?.let { active += ConnActive("receiver", "Receptor de otra app", it + (if (i.receiverEngine.isNotEmpty()) " · ${i.receiverEngine}" else "")) }
        return ConnSnapshot(active.distinctBy { it.id }, available, now)
    }

    private fun label(technology: String): String = when {
        technology.startsWith("IPTV") -> "IPTV"
        technology.contains("Link") -> "OpenTV Link"
        technology.contains("Receptor") -> "Receptor → TV"
        else -> technology
    }
}
