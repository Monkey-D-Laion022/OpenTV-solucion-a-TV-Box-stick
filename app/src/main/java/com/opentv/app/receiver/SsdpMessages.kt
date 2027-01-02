package com.opentv.app.receiver

/** Mensajes SSDP del receptor (anuncios y respuestas a la búsqueda). Lógica PURA. */
object SsdpMessages {
    const val GROUP = "239.255.255.250"
    const val PORT = 1900
    private const val SERVER = "Android/14 UPnP/1.0 OpenTV/1.0"

    /** Pares (NT/ST, USN) que el dispositivo publica. */
    fun targets(udn: String): List<Pair<String, String>> = listOf(
        "upnp:rootdevice" to "$udn::upnp:rootdevice",
        udn to udn,
        ReceiverIds.DEVICE_TYPE to "$udn::${ReceiverIds.DEVICE_TYPE}",
        ReceiverIds.AVT to "$udn::${ReceiverIds.AVT}",
        ReceiverIds.RCS to "$udn::${ReceiverIds.RCS}",
        ReceiverIds.CM to "$udn::${ReceiverIds.CM}",
    )

    /** `nts` = `ssdp:alive` o `ssdp:byebye`. */
    fun notify(nts: String, nt: String, usn: String, location: String): ByteArray = buildString {
        append("NOTIFY * HTTP/1.1\r\nHOST: $GROUP:$PORT\r\n")
        if (nts == "ssdp:alive") append("CACHE-CONTROL: max-age=1800\r\nLOCATION: $location\r\n")
        append("NT: $nt\r\nNTS: $nts\r\nSERVER: $SERVER\r\nUSN: $usn\r\n\r\n")
    }.toByteArray(Charsets.ISO_8859_1)

    fun searchResponse(st: String, usn: String, location: String): ByteArray = (
        "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nEXT:\r\nLOCATION: $location\r\nSERVER: $SERVER\r\nST: $st\r\nUSN: $usn\r\n\r\n"
        ).toByteArray(Charsets.ISO_8859_1)

    class Search(val st: String, val mxSeconds: Int)

    /** Interpreta un `M-SEARCH`; `null` si no lo es. */
    fun parseSearch(raw: ByteArray, length: Int): Search? {
        if (length <= 0 || length > 2048 || length > raw.size) return null
        val lines = String(raw, 0, length, Charsets.ISO_8859_1).split("\r\n")
        if (!lines.first().startsWith("M-SEARCH")) return null
        val h = HashMap<String, String>()
        for (l in lines.drop(1)) {
            val c = l.indexOf(':')
            if (c > 0) h[l.substring(0, c).trim().lowercase()] = l.substring(c + 1).trim()
        }
        if (h["man"]?.contains("ssdp:discover") != true) return null
        val st = h["st"] ?: return null
        return Search(st, (h["mx"]?.toIntOrNull() ?: 1).coerceIn(1, 5))
    }

    /** Qué respuestas hay que dar a una búsqueda con objetivo [st]. */
    fun answers(st: String, udn: String): List<Pair<String, String>> {
        val all = targets(udn)
        return if (st == "ssdp:all") all else all.filter { it.first.equals(st, ignoreCase = true) }
    }
}
