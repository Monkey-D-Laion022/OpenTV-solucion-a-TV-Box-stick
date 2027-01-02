package com.opentv.app.connect

import android.content.Context
import com.opentv.app.OpenTvApp
import com.opentv.app.miracast.WfdSessionHolder
import com.opentv.app.receiver.ReceiverHub
import com.opentv.app.stream.ProjectionState
import com.opentv.app.transmission.TransmissionRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Puente de conexiones para los tres homes. Mientras OpenTV está a la vista, lee cada segundo las fuentes REALES de estado (transmisiones
 * registradas, pantalla externa, salida elegida, proyección DLNA, sesión Miracast, receptor) y las junta en un [ConnSnapshot].
 * Los homes de :app lo leen de [state]; el Home 2 (módulo aparte) lo lee de SharedPreferences con [readJson]/claves públicas.
 * Solo LEE: no inicia ni detiene ninguna conexión.
 */
object ConnectionBridge {
    const val PREFS = "opentv_bridge"
    const val KEY = "snapshot"

    private val _state = MutableStateFlow(ConnSnapshot(emptyList(), ConnectionSummary.available, 0))
    val state: StateFlow<ConnSnapshot> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var last = ""

    fun start(app: OpenTvApp) {
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                val inputs = runCatching { collect(app) }.getOrNull()
                if (inputs != null) {
                    val snap = ConnectionSummary.compose(inputs, System.currentTimeMillis())
                    _state.value = snap
                    val json = toJson(snap)
                    if (json != last) {
                        last = json
                        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json).apply()
                    }
                }
                delay(1000)
            }
        }
    }

    fun stop() { job?.cancel(); job = null }

    private fun collect(app: OpenTvApp): ConnectionSummary.Inputs {
        val c = app.container
        val target = c.output.target.value
        val st = ReceiverHub.status.value
        return ConnectionSummary.Inputs(
            transmissions = TransmissionRegistry.state.value,
            externalDisplay = c.displayMonitor.current()?.name,
            outputName = target?.name,
            outputProtocol = target?.protocol.orEmpty(),
            projectionDevice = (c.projectionOrNull?.state?.value as? ProjectionState.Streaming)?.deviceName,
            miracastRunning = WfdSessionHolder.peek()?.ui?.value?.running == true,
            receiverTitle = if (st.hasMedia && st.transport == "PLAYING") st.title else null,
            receiverEngine = st.engine?.label.orEmpty(),
        )
    }

    fun toJson(s: ConnSnapshot): String = JSONObject().apply {
        put("updated", s.updatedAt)
        put("headline", s.headline())
        put("active", JSONArray().also { a -> s.active.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("detail", it.detail)) } })
        put("available", JSONArray().also { a -> s.available.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("subtitle", it.subtitle).put("route", it.route ?: "")) } })
    }.toString()
}
