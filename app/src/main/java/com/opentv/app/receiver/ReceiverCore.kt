package com.opentv.app.receiver

/** Lo que el receptor le pide al reproductor real (ExoPlayer). Se llama desde hilos de red: quien implementa debe pasar al hilo principal. */
interface ReceiverPlayback {
    fun load(uri: String, metadata: String)
    fun play()
    fun pause()
    fun stop()
    fun seekMs(ms: Long)
    fun setVolume(percent: Int)
    fun setMute(mute: Boolean)
    /** Última posición/duración conocidas (valores en caché, seguros desde cualquier hilo). `duration` = -1 si no se sabe. */
    fun positionMs(): Long
    fun durationMs(): Long
}

enum class TransportState(val upnp: String) {
    NO_MEDIA("NO_MEDIA_PRESENT"), STOPPED("STOPPED"), PLAYING("PLAYING"), PAUSED("PAUSED_PLAYBACK"), TRANSITIONING("TRANSITIONING"),
}

sealed interface ActionResult {
    data class Ok(val outs: List<Pair<String, String>> = emptyList()) : ActionResult
    data class Fault(val code: Int, val description: String) : ActionResult
}

/**
 * Máquina de estados del receptor: traduce las acciones UPnP (AVTransport / RenderingControl / ConnectionManager) a órdenes del
 * reproductor y guarda lo que hay que contestar. Sin Android. El reproductor avisa con [onPlaybackEnded]/[onPlaybackError]/[onPlaybackStarted].
 */
class ReceiverCore(private val playback: ReceiverPlayback, private val onChanged: (String) -> Unit = {}) {

    @Volatile var state: TransportState = TransportState.NO_MEDIA; private set
    @Volatile var uri: String = ""; private set
    @Volatile var metadata: String = ""; private set
    @Volatile var volume: Int = 100; private set
    @Volatile var muted: Boolean = false; private set
    @Volatile var failed: Boolean = false; private set

    val title: String get() = ReceiverXml.didlTitle(metadata) ?: uri.substringAfterLast('/').substringBefore('?').ifEmpty { "Video" }

    private fun change(service: String) = onChanged(service)

    @Synchronized
    fun handle(serviceKey: String, action: String, args: Map<String, String>): ActionResult = when (serviceKey) {
        "avt" -> avt(action, args)
        "rc" -> rc(action, args)
        "cm" -> cm(action, args)
        else -> ActionResult.Fault(401, "Invalid Action")
    }

    private fun ok(vararg outs: Pair<String, String>) = ActionResult.Ok(outs.toList())

    private fun avt(action: String, args: Map<String, String>): ActionResult {
        when (action) {
            "SetAVTransportURI" -> {
                val u = args["CurrentURI"]?.trim().orEmpty()
                if (u.isEmpty()) {
                    uri = ""; metadata = ""; state = TransportState.NO_MEDIA; failed = false
                    playback.stop(); change("avt"); return ok()
                }
                if (!(u.startsWith("http://", true) || u.startsWith("https://", true)) || u.length > 4096 || u.any { it.code < 0x20 }) {
                    return ActionResult.Fault(714, "Illegal MIME-type")
                }
                uri = u; metadata = args["CurrentURIMetaData"].orEmpty().take(16 * 1024); failed = false
                state = TransportState.STOPPED
                playback.load(u, metadata)
                change("avt"); return ok()
            }
            "Play" -> {
                if (uri.isEmpty()) return ActionResult.Fault(701, "Transition not available")
                playback.play(); state = TransportState.PLAYING; failed = false; change("avt"); return ok()
            }
            "Pause" -> {
                if (uri.isEmpty()) return ActionResult.Fault(701, "Transition not available")
                playback.pause(); state = TransportState.PAUSED; change("avt"); return ok()
            }
            "Stop" -> { playback.stop(); if (uri.isNotEmpty()) state = TransportState.STOPPED; change("avt"); return ok() }
            "Seek" -> {
                val unit = args["Unit"].orEmpty()
                val target = args["Target"].orEmpty()
                return when (unit) {
                    "REL_TIME", "ABS_TIME" -> {
                        val ms = ReceiverXml.parseTime(target) ?: return ActionResult.Fault(711, "Illegal seek target")
                        if (uri.isEmpty()) return ActionResult.Fault(701, "Transition not available")
                        playback.seekMs(ms); ok()
                    }
                    "TRACK_NR" -> { playback.seekMs(0); ok() }
                    else -> ActionResult.Fault(710, "Seek mode not supported")
                }
            }
            "Next", "Previous" -> return ok()
            "GetTransportInfo" -> return ok("CurrentTransportState" to state.upnp, "CurrentTransportStatus" to (if (failed) "ERROR_OCCURRED" else "OK"), "CurrentSpeed" to "1")
            "GetMediaInfo" -> {
                val has = uri.isNotEmpty()
                return ok(
                    "NrTracks" to (if (has) "1" else "0"), "MediaDuration" to duration(), "CurrentURI" to uri, "CurrentURIMetaData" to metadata,
                    "NextURI" to "NOT_IMPLEMENTED", "NextURIMetaData" to "NOT_IMPLEMENTED", "PlayMedium" to "NETWORK",
                    "RecordMedium" to "NOT_IMPLEMENTED", "WriteStatus" to "NOT_IMPLEMENTED",
                )
            }
            "GetPositionInfo" -> {
                val has = uri.isNotEmpty()
                val pos = if (has) ReceiverXml.formatTime(playback.positionMs()) else "0:00:00"
                return ok(
                    "Track" to (if (has) "1" else "0"), "TrackDuration" to duration(), "TrackMetaData" to metadata, "TrackURI" to uri,
                    "RelTime" to pos, "AbsTime" to pos, "RelCount" to "2147483647", "AbsCount" to "2147483647",
                )
            }
            "GetDeviceCapabilities" -> return ok("PlayMedia" to "NETWORK", "RecMedia" to "NOT_IMPLEMENTED", "RecQualityModes" to "NOT_IMPLEMENTED")
            "GetTransportSettings" -> return ok("PlayMode" to "NORMAL", "RecQualityMode" to "NOT_IMPLEMENTED")
            "GetCurrentTransportActions" -> return ok(
                "Actions" to when (state) {
                    TransportState.PLAYING -> "Pause,Stop,Seek"
                    TransportState.PAUSED -> "Play,Stop,Seek"
                    TransportState.STOPPED -> "Play,Seek"
                    else -> ""
                },
            )
        }
        return ActionResult.Fault(401, "Invalid Action")
    }

    private fun duration(): String {
        val d = playback.durationMs()
        return if (uri.isEmpty() || d <= 0) "0:00:00" else ReceiverXml.formatTime(d)
    }

    private fun rc(action: String, args: Map<String, String>): ActionResult {
        when (action) {
            "ListPresets" -> return ok("CurrentPresetNameList" to "FactoryDefaults")
            "SelectPreset" -> return ok()
            "GetVolume" -> return ok("CurrentVolume" to volume.toString())
            "SetVolume" -> {
                val v = args["DesiredVolume"]?.trim()?.toIntOrNull() ?: return ActionResult.Fault(402, "Invalid Args")
                volume = v.coerceIn(0, 100); playback.setVolume(volume); change("rc"); return ok()
            }
            "GetMute" -> return ok("CurrentMute" to (if (muted) "1" else "0"))
            "SetMute" -> {
                val raw = args["DesiredMute"]?.trim()?.lowercase() ?: return ActionResult.Fault(402, "Invalid Args")
                muted = raw == "1" || raw == "true" || raw == "yes"; playback.setMute(muted); change("rc"); return ok()
            }
        }
        return ActionResult.Fault(401, "Invalid Action")
    }

    private fun cm(action: String, args: Map<String, String>): ActionResult = when (action) {
        "GetProtocolInfo" -> ok("Source" to "", "Sink" to ReceiverXml.sinkProtocolInfo)
        "GetCurrentConnectionIDs" -> ok("ConnectionIDs" to "0")
        "GetCurrentConnectionInfo" -> ok(
            "RcsID" to "0", "AVTransportID" to "0", "ProtocolInfo" to "", "PeerConnectionManager" to "",
            "PeerConnectionID" to "-1", "Direction" to "Input", "Status" to "OK",
        )
        else -> ActionResult.Fault(401, "Invalid Action")
    }

    // ---- avisos del reproductor real
    @Synchronized fun onPlaybackStarted() { if (uri.isNotEmpty()) { state = TransportState.PLAYING; failed = false; change("avt") } }
    @Synchronized fun onPlaybackPausedByUser() { if (uri.isNotEmpty()) { state = TransportState.PAUSED; change("avt") } }
    @Synchronized fun onBuffering() { if (uri.isNotEmpty() && state == TransportState.PLAYING) { change("avt") } }
    @Synchronized fun onPlaybackEnded() { if (uri.isNotEmpty()) { state = TransportState.STOPPED; change("avt") } }
    @Synchronized fun onPlaybackError() { if (uri.isNotEmpty()) { failed = true; state = TransportState.STOPPED; change("avt") } }
    @Synchronized fun reset() { uri = ""; metadata = ""; state = TransportState.NO_MEDIA; failed = false; change("avt") }

    fun avtEvent(): String = ReceiverXml.avtLastChange(state.upnp, uri, metadata, duration())
    fun rcEvent(): String = ReceiverXml.rcsLastChange(volume, muted)
}
