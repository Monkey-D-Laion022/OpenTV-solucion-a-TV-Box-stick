package com.opentv.app.receiver

/**
 * Receptor DLNA/UPnP (MediaRenderer) de OpenTV, ronda 38: texto XML de la descripción del dispositivo, de los tres servicios
 * (AVTransport, RenderingControl, ConnectionManager) y de los mensajes SOAP. Lógica PURA (sin Android): se prueba en la JVM.
 */
object ReceiverIds {
    const val DEVICE_TYPE = "urn:schemas-upnp-org:device:MediaRenderer:1"
    const val AVT = "urn:schemas-upnp-org:service:AVTransport:1"
    const val RCS = "urn:schemas-upnp-org:service:RenderingControl:1"
    const val CM = "urn:schemas-upnp-org:service:ConnectionManager:1"

    /** UDN propio de esta instalación (lo fija el servicio al arrancar). Sirve para que OpenTV no se liste a sí mismo como «TV». */
    @Volatile var ownUdn: String? = null

    fun isOwn(udn: String): Boolean {
        val own = ownUdn ?: return false
        return udn.removePrefix("uuid:").equals(own.removePrefix("uuid:"), ignoreCase = true)
    }
}

class ArgDef(val name: String, val stateVar: String)
class ActionDef(val name: String, val ins: List<ArgDef> = emptyList(), val outs: List<ArgDef> = emptyList())
class VarDef(
    val name: String,
    val type: String,
    val evented: Boolean = false,
    val allowed: List<String>? = null,
    val range: Triple<Int, Int, Int>? = null,
)

class ServiceDef(
    val type: String,
    val id: String,
    val key: String,
    val actions: List<ActionDef>,
    val vars: List<VarDef>,
) {
    val scpdPath get() = "/scpd/$key.xml"
    val controlPath get() = "/ctl/$key"
    val eventPath get() = "/evt/$key"
}

object ReceiverXml {

    private fun a(name: String, v: String) = ArgDef(name, v)
    private const val INST = "A_ARG_TYPE_InstanceID"

    val avTransport = ServiceDef(
        type = ReceiverIds.AVT, id = "urn:upnp-org:serviceId:AVTransport", key = "avt",
        actions = listOf(
            ActionDef("SetAVTransportURI", listOf(a("InstanceID", INST), a("CurrentURI", "AVTransportURI"), a("CurrentURIMetaData", "AVTransportURIMetaData"))),
            ActionDef("GetMediaInfo", listOf(a("InstanceID", INST)), listOf(a("NrTracks", "NumberOfTracks"), a("MediaDuration", "CurrentMediaDuration"), a("CurrentURI", "AVTransportURI"), a("CurrentURIMetaData", "AVTransportURIMetaData"), a("NextURI", "NextAVTransportURI"), a("NextURIMetaData", "NextAVTransportURIMetaData"), a("PlayMedium", "PlaybackStorageMedium"), a("RecordMedium", "RecordStorageMedium"), a("WriteStatus", "RecordMediumWriteStatus"))),
            ActionDef("GetTransportInfo", listOf(a("InstanceID", INST)), listOf(a("CurrentTransportState", "TransportState"), a("CurrentTransportStatus", "TransportStatus"), a("CurrentSpeed", "TransportPlaySpeed"))),
            ActionDef("GetPositionInfo", listOf(a("InstanceID", INST)), listOf(a("Track", "CurrentTrack"), a("TrackDuration", "CurrentTrackDuration"), a("TrackMetaData", "CurrentTrackMetaData"), a("TrackURI", "CurrentTrackURI"), a("RelTime", "RelativeTimePosition"), a("AbsTime", "AbsoluteTimePosition"), a("RelCount", "RelativeCounterPosition"), a("AbsCount", "AbsoluteCounterPosition"))),
            ActionDef("GetDeviceCapabilities", listOf(a("InstanceID", INST)), listOf(a("PlayMedia", "PossiblePlaybackStorageMedia"), a("RecMedia", "PossibleRecordStorageMedia"), a("RecQualityModes", "PossibleRecordQualityModes"))),
            ActionDef("GetTransportSettings", listOf(a("InstanceID", INST)), listOf(a("PlayMode", "CurrentPlayMode"), a("RecQualityMode", "CurrentRecordQualityMode"))),
            ActionDef("Stop", listOf(a("InstanceID", INST))),
            ActionDef("Play", listOf(a("InstanceID", INST), a("Speed", "TransportPlaySpeed"))),
            ActionDef("Pause", listOf(a("InstanceID", INST))),
            ActionDef("Seek", listOf(a("InstanceID", INST), a("Unit", "A_ARG_TYPE_SeekMode"), a("Target", "A_ARG_TYPE_SeekTarget"))),
            ActionDef("Next", listOf(a("InstanceID", INST))),
            ActionDef("Previous", listOf(a("InstanceID", INST))),
            ActionDef("GetCurrentTransportActions", listOf(a("InstanceID", INST)), listOf(a("Actions", "CurrentTransportActions"))),
        ),
        vars = listOf(
            VarDef("TransportState", "string", allowed = listOf("STOPPED", "PLAYING", "PAUSED_PLAYBACK", "TRANSITIONING", "NO_MEDIA_PRESENT")),
            VarDef("TransportStatus", "string", allowed = listOf("OK", "ERROR_OCCURRED")),
            VarDef("PlaybackStorageMedium", "string"), VarDef("RecordStorageMedium", "string"),
            VarDef("PossiblePlaybackStorageMedia", "string"), VarDef("PossibleRecordStorageMedia", "string"),
            VarDef("CurrentPlayMode", "string", allowed = listOf("NORMAL")),
            VarDef("TransportPlaySpeed", "string", allowed = listOf("1")),
            VarDef("RecordMediumWriteStatus", "string"), VarDef("CurrentRecordQualityMode", "string"),
            VarDef("PossibleRecordQualityModes", "string"),
            VarDef("NumberOfTracks", "ui4", range = Triple(0, 1, 1)),
            VarDef("CurrentTrack", "ui4", range = Triple(0, 1, 1)),
            VarDef("CurrentTrackDuration", "string"), VarDef("CurrentMediaDuration", "string"),
            VarDef("CurrentTrackMetaData", "string"), VarDef("CurrentTrackURI", "string"),
            VarDef("AVTransportURI", "string"), VarDef("AVTransportURIMetaData", "string"),
            VarDef("NextAVTransportURI", "string"), VarDef("NextAVTransportURIMetaData", "string"),
            VarDef("RelativeTimePosition", "string"), VarDef("AbsoluteTimePosition", "string"),
            VarDef("RelativeCounterPosition", "i4"), VarDef("AbsoluteCounterPosition", "i4"),
            VarDef("CurrentTransportActions", "string"),
            VarDef("LastChange", "string", evented = true),
            VarDef("A_ARG_TYPE_SeekMode", "string", allowed = listOf("REL_TIME", "ABS_TIME", "TRACK_NR")),
            VarDef("A_ARG_TYPE_SeekTarget", "string"),
            VarDef(INST, "ui4"),
        ),
    )

    val renderingControl = ServiceDef(
        type = ReceiverIds.RCS, id = "urn:upnp-org:serviceId:RenderingControl", key = "rc",
        actions = listOf(
            ActionDef("ListPresets", listOf(a("InstanceID", INST)), listOf(a("CurrentPresetNameList", "PresetNameList"))),
            ActionDef("SelectPreset", listOf(a("InstanceID", INST), a("PresetName", "A_ARG_TYPE_PresetName"))),
            ActionDef("GetVolume", listOf(a("InstanceID", INST), a("Channel", "A_ARG_TYPE_Channel")), listOf(a("CurrentVolume", "Volume"))),
            ActionDef("SetVolume", listOf(a("InstanceID", INST), a("Channel", "A_ARG_TYPE_Channel"), a("DesiredVolume", "Volume"))),
            ActionDef("GetMute", listOf(a("InstanceID", INST), a("Channel", "A_ARG_TYPE_Channel")), listOf(a("CurrentMute", "Mute"))),
            ActionDef("SetMute", listOf(a("InstanceID", INST), a("Channel", "A_ARG_TYPE_Channel"), a("DesiredMute", "Mute"))),
        ),
        vars = listOf(
            VarDef("PresetNameList", "string"),
            VarDef("LastChange", "string", evented = true),
            VarDef("Mute", "boolean"),
            VarDef("Volume", "ui2", range = Triple(0, 100, 1)),
            VarDef(INST, "ui4"),
            VarDef("A_ARG_TYPE_Channel", "string", allowed = listOf("Master")),
            VarDef("A_ARG_TYPE_PresetName", "string", allowed = listOf("FactoryDefaults")),
        ),
    )

    val connectionManager = ServiceDef(
        type = ReceiverIds.CM, id = "urn:upnp-org:serviceId:ConnectionManager", key = "cm",
        actions = listOf(
            ActionDef("GetProtocolInfo", emptyList(), listOf(a("Source", "SourceProtocolInfo"), a("Sink", "SinkProtocolInfo"))),
            ActionDef("GetCurrentConnectionIDs", emptyList(), listOf(a("ConnectionIDs", "CurrentConnectionIDs"))),
            ActionDef("GetCurrentConnectionInfo", listOf(a("ConnectionID", "A_ARG_TYPE_ConnectionID")), listOf(a("RcsID", "A_ARG_TYPE_RcsID"), a("AVTransportID", "A_ARG_TYPE_AVTransportID"), a("ProtocolInfo", "A_ARG_TYPE_ProtocolInfo"), a("PeerConnectionManager", "A_ARG_TYPE_ConnectionManager"), a("PeerConnectionID", "A_ARG_TYPE_ConnectionID"), a("Direction", "A_ARG_TYPE_Direction"), a("Status", "A_ARG_TYPE_ConnectionStatus"))),
        ),
        vars = listOf(
            VarDef("SourceProtocolInfo", "string", evented = true), VarDef("SinkProtocolInfo", "string", evented = true),
            VarDef("CurrentConnectionIDs", "string", evented = true),
            VarDef("A_ARG_TYPE_ConnectionStatus", "string", allowed = listOf("OK", "ContentFormatMismatch", "InsufficientBandwidth", "UnreliableChannel", "Unknown")),
            VarDef("A_ARG_TYPE_ConnectionManager", "string"),
            VarDef("A_ARG_TYPE_Direction", "string", allowed = listOf("Input", "Output")),
            VarDef("A_ARG_TYPE_ProtocolInfo", "string"),
            VarDef("A_ARG_TYPE_ConnectionID", "i4"), VarDef("A_ARG_TYPE_AVTransportID", "i4"), VarDef("A_ARG_TYPE_RcsID", "i4"),
        ),
    )

    val services: List<ServiceDef> = listOf(avTransport, renderingControl, connectionManager)

    fun serviceByKey(key: String): ServiceDef? = services.firstOrNull { it.key == key }

    /** Formatos que el receptor declara poder abrir (lo que ExoPlayer abre en el teléfono). */
    val sinkProtocolInfo: String = listOf(
        "video/mp4", "video/mpeg", "video/mp2t", "video/x-matroska", "video/webm", "video/avi", "video/x-msvideo",
        "video/x-ms-wmv", "video/quicktime", "video/3gpp", "video/x-flv", "audio/mpeg", "audio/mp4", "audio/aac",
        "audio/flac", "audio/x-wav", "audio/wav", "audio/ogg", "audio/x-ms-wma", "application/vnd.apple.mpegurl", "application/x-mpegURL",
    ).joinToString(",") { "http-get:*:$it:*" }

    fun esc(s: String): String = buildString(s.length + 16) {
        for (c in s) when (c) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;")
            '"' -> append("&quot;"); '\'' -> append("&apos;")
            else -> if (c.code >= 0x20 || c == '\n' || c == '\t') append(c)
        }
    }

    fun unesc(s: String): String = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    fun deviceDescription(udn: String, friendlyName: String, modelName: String): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        append("<root xmlns=\"urn:schemas-upnp-org:device-1-0\" xmlns:dlna=\"urn:schemas-dlna-org:device-1-0\">")
        append("<specVersion><major>1</major><minor>0</minor></specVersion><device>")
        append("<dlna:X_DLNADOC>DMR-1.50</dlna:X_DLNADOC>")
        append("<deviceType>${ReceiverIds.DEVICE_TYPE}</deviceType>")
        append("<friendlyName>${esc(friendlyName)}</friendlyName>")
        append("<manufacturer>OpenTV</manufacturer><manufacturerURL>https://github.com/Monkey-D-Laion022</manufacturerURL>")
        append("<modelDescription>Receptor multimedia OpenTV</modelDescription>")
        append("<modelName>${esc(modelName)}</modelName><modelNumber>1</modelNumber>")
        append("<UDN>${esc(udn)}</UDN><serviceList>")
        for (s in services) {
            append("<service><serviceType>${s.type}</serviceType><serviceId>${s.id}</serviceId>")
            append("<SCPDURL>${s.scpdPath}</SCPDURL><controlURL>${s.controlPath}</controlURL><eventSubURL>${s.eventPath}</eventSubURL></service>")
        }
        append("</serviceList></device></root>")
    }

    fun scpd(s: ServiceDef): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        append("<scpd xmlns=\"urn:schemas-upnp-org:service-1-0\"><specVersion><major>1</major><minor>0</minor></specVersion><actionList>")
        for (act in s.actions) {
            append("<action><name>${act.name}</name>")
            if (act.ins.isNotEmpty() || act.outs.isNotEmpty()) {
                append("<argumentList>")
                for (x in act.ins) append("<argument><name>${x.name}</name><direction>in</direction><relatedStateVariable>${x.stateVar}</relatedStateVariable></argument>")
                for (x in act.outs) append("<argument><name>${x.name}</name><direction>out</direction><relatedStateVariable>${x.stateVar}</relatedStateVariable></argument>")
                append("</argumentList>")
            }
            append("</action>")
        }
        append("</actionList><serviceStateTable>")
        for (v in s.vars) {
            append("<stateVariable sendEvents=\"${if (v.evented) "yes" else "no"}\"><name>${v.name}</name><dataType>${v.type}</dataType>")
            v.allowed?.let { list -> append("<allowedValueList>"); list.forEach { append("<allowedValue>$it</allowedValue>") }; append("</allowedValueList>") }
            v.range?.let { (mn, mx, st) -> append("<allowedValueRange><minimum>$mn</minimum><maximum>$mx</maximum><step>$st</step></allowedValueRange>") }
            append("</stateVariable>")
        }
        append("</serviceStateTable></scpd>")
    }

    // ---------------------------------------------------------------- SOAP

    class SoapRequest(val action: String, val args: Map<String, String>)

    private val bodyRegex = Regex("<(?:[\\w.-]+:)?Body[^>]*>(.*)</(?:[\\w.-]+:)?Body>", RegexOption.DOT_MATCHES_ALL)
    private val actionOpen = Regex("<(?:([\\w.-]+):)?([\\w.-]+)(\\s[^>]*)?>")
    private val argRegex = Regex("<([\\w.-]+)(?:\\s[^>]*)?>(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL)
    private val emptyArgRegex = Regex("<([\\w.-]+)(?:\\s[^>]*)?/>")

    /** Interpreta el cuerpo SOAP. `null` si no se reconoce. Los argumentos vienen ya des-escapados y sin CDATA. */
    fun parseSoap(body: String): SoapRequest? {
        if (body.length > 256 * 1024) return null
        val inner = bodyRegex.find(body)?.groupValues?.get(1)?.trim() ?: return null
        val open = actionOpen.find(inner) ?: return null
        if (open.range.first != 0) return null
        val prefix = open.groupValues[1]
        val name = open.groupValues[2]
        if (open.value.endsWith("/>")) return SoapRequest(name, emptyMap())
        val closeTag = if (prefix.isEmpty()) "</$name>" else "</$prefix:$name>"
        val end = inner.lastIndexOf(closeTag)
        val content = if (end > open.range.last) inner.substring(open.range.last + 1, end) else ""
        val args = LinkedHashMap<String, String>()
        for (m in argRegex.findAll(content)) args[m.groupValues[1]] = unwrap(m.groupValues[2])
        for (m in emptyArgRegex.findAll(content)) args.putIfAbsent(m.groupValues[1], "")
        return SoapRequest(name, args)
    }

    private fun unwrap(raw: String): String {
        val t = raw.trim()
        return if (t.startsWith("<![CDATA[") && t.endsWith("]]>")) t.substring(9, t.length - 3) else unesc(raw)
    }

    fun soapResponse(serviceType: String, action: String, outs: List<Pair<String, String>>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
        append("<u:${action}Response xmlns:u=\"$serviceType\">")
        for ((k, v) in outs) append("<$k>${esc(v)}</$k>")
        append("</u:${action}Response></s:Body></s:Envelope>")
    }

    fun soapFault(code: Int, description: String): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><s:Fault>")
        append("<faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>")
        append("<UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\"><errorCode>$code</errorCode><errorDescription>${esc(description)}</errorDescription></UPnPError>")
        append("</detail></s:Fault></s:Body></s:Envelope>")
    }

    // ---------------------------------------------------------------- Eventos (LastChange)

    fun avtLastChange(state: String, uri: String, metadata: String, durationText: String): String =
        "<Event xmlns=\"urn:schemas-upnp-org:metadata-1-0/AVT/\"><InstanceID val=\"0\">" +
            "<TransportState val=\"${esc(state)}\"/><TransportStatus val=\"OK\"/><CurrentPlayMode val=\"NORMAL\"/><TransportPlaySpeed val=\"1\"/>" +
            "<AVTransportURI val=\"${esc(uri)}\"/><CurrentTrackURI val=\"${esc(uri)}\"/>" +
            "<AVTransportURIMetaData val=\"${esc(metadata)}\"/><CurrentTrackMetaData val=\"${esc(metadata)}\"/>" +
            "<CurrentTrackDuration val=\"$durationText\"/><CurrentMediaDuration val=\"$durationText\"/><NumberOfTracks val=\"1\"/><CurrentTrack val=\"1\"/>" +
            "</InstanceID></Event>"

    fun rcsLastChange(volume: Int, mute: Boolean): String =
        "<Event xmlns=\"urn:schemas-upnp-org:metadata-1-0/RCS/\"><InstanceID val=\"0\">" +
            "<Volume channel=\"Master\" val=\"$volume\"/><Mute channel=\"Master\" val=\"${if (mute) 1 else 0}\"/></InstanceID></Event>"

    fun propertySet(name: String, value: String): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<e:propertyset xmlns:e=\"urn:schemas-upnp-org:event-1-0\"><e:property><$name>${esc(value)}</$name></e:property></e:propertyset>"

    // ---------------------------------------------------------------- Metadatos y tiempos

    /** Título de un DIDL-Lite (`<dc:title>`); `null` si no hay. */
    fun didlTitle(didl: String): String? =
        Regex("<dc:title[^>]*>(.*?)</dc:title>", RegexOption.DOT_MATCHES_ALL).find(didl)?.groupValues?.get(1)?.let { unesc(it).trim() }?.takeIf { it.isNotEmpty() }

    fun formatTime(ms: Long): String {
        val total = if (ms < 0) 0 else ms / 1000
        return "%d:%02d:%02d".format(total / 3600, (total / 60) % 60, total % 60)
    }

    /** `H:MM:SS[.fff]` → milisegundos; `null` si no se entiende (incluye `NOT_IMPLEMENTED`). */
    fun parseTime(text: String): Long? {
        val parts = text.trim().removePrefix("+").split(":")
        if (parts.size != 3) return null
        val h = parts[0].toLongOrNull() ?: return null
        val m = parts[1].toLongOrNull() ?: return null
        val s = parts[2].toDoubleOrNull() ?: return null
        if (h < 0 || m !in 0..59 || s < 0 || s >= 60.0) return null
        return h * 3_600_000 + m * 60_000 + (s * 1000).toLong()
    }
}
