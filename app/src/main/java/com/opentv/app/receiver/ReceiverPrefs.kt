package com.opentv.app.receiver

import android.content.Context
import android.os.Build
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class ReceiverPrefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("opentv_receiver", Context.MODE_PRIVATE)

    /** Aparecer como pantalla para otras apps mientras OpenTV está abierta. */
    var enabled: Boolean
        get() = sp.getBoolean("enabled", true)
        set(v) { sp.edit().putBoolean("enabled", v).apply() }

    /** Seguir visible también con OpenTV cerrada (servicio en primer plano con notificación). */
    var alwaysOn: Boolean
        get() = sp.getBoolean("always_on", true)
        set(v) { sp.edit().putBoolean("always_on", v).apply() }

    var name: String
        get() = sp.getString("name", null)?.takeIf { it.isNotBlank() } ?: "OpenTV (${Build.MODEL ?: "celular"})"
        set(v) { sp.edit().putString("name", v.trim().take(40)).apply() }

    var engine: ReceiverEngine
        get() = ReceiverEngine.from(sp.getString("engine", null))
        set(v) { sp.edit().putString("engine", v.id).apply() }

    var quality: ReencodeQuality
        get() = runCatching { ReencodeQuality.valueOf(sp.getString("quality", "P720")!!) }.getOrDefault(ReencodeQuality.P720)
        set(v) { sp.edit().putString("quality", v.name).apply() }

    /** Adelanto del audio respecto del video en la re-emisión (ms); se ajusta si el sonido llega antes o después. */
    var audioLeadMs: Int
        get() = sp.getInt("audio_lead_ms", 300)
        set(v) { sp.edit().putInt("audio_lead_ms", v.coerceIn(0, 1500)).apply() }

    /** TV de destino recordada (para no tener que elegirla cada vez). */
    var tvUdn: String
        get() = sp.getString("tv_udn", "") ?: ""
        set(v) { sp.edit().putString("tv_udn", v).apply() }

    val udn: String
        get() {
            val saved = sp.getString("udn", null)
            if (saved != null) return saved
            val fresh = "uuid:" + UUID.randomUUID()
            sp.edit().putString("udn", fresh).apply()
            return fresh
        }
}

/** Lo que la interfaz muestra del receptor. */
data class ReceiverStatus(
    val running: Boolean = false,
    val name: String = "",
    val address: String = "",
    val actions: Int = 0,
    val searches: Int = 0,
    val lastClient: String = "",
    val hasMedia: Boolean = false,
    val title: String = "",
    val transport: String = "",
    val engine: ReceiverEngine? = null,
    val engineNote: String = "",
    val error: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = -1,
    val videoSize: String = "",
    val tvName: String = "",
    val reencodeInfo: String = "",
)

object ReceiverHub {
    private val _status = MutableStateFlow(ReceiverStatus())
    val status: StateFlow<ReceiverStatus> = _status.asStateFlow()
    fun update(f: (ReceiverStatus) -> ReceiverStatus) { _status.update(f) }
    fun reset() { _status.value = ReceiverStatus() }
}

/** Acceso al reproductor vivo (lo crea el servicio). */
object ReceiverRuntime {
    @Volatile var player: ReceiverPlayer? = null
}
