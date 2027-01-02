package com.opentv.app.receiver

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.opentv.app.OpenTvApp
import com.opentv.app.connect.TvTarget
import com.opentv.app.connect.UpnpDevice
import com.opentv.app.player.VideoFit
import com.opentv.app.ui.player.ExternalPresentation
import com.opentv.app.ui.theme.OpenTvColors
import com.opentv.app.ui.theme.OpenTvTheme
import kotlinx.coroutines.launch

/**
 * Pantalla del receptor: lo que otra app le mandó a OpenTV («Transmitir a OpenTV»). Muestra el video (o el estado de la re-emisión),
 * los controles y la elección del motor de salida a la TV.
 */
@OptIn(UnstableApi::class)
class ReceiverActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { OpenTvTheme { ReceiverScreen(onClose = { finish() }) } }
    }
}

private fun fmt(ms: Long) = ReceiverXml.formatTime(ms)

@OptIn(UnstableApi::class)
@Composable
private fun ReceiverScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val container = (ctx.applicationContext as OpenTvApp).container
    val prefs = remember { ReceiverPrefs(ctx) }
    val st by ReceiverHub.status.collectAsState()
    val target by container.output.target.collectAsState()
    val rp = ReceiverRuntime.player
    val scope = rememberCoroutineScope()
    var quality by remember { mutableStateOf(prefs.quality) }
    var pref by remember { mutableStateOf(prefs.engine) }
    var lead by remember { mutableStateOf(prefs.audioLeadMs) }
    var tvs by remember { mutableStateOf<List<UpnpDevice>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    var extError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(target) { rp?.applyEngineChoice() }

    Column(
        Modifier.fillMaxSize().background(OpenTvColors.Background).verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(if (st.hasMedia) st.title else "Receptor OpenTV", color = OpenTvColors.OnBackground, fontSize = 20.sp)
                Text(
                    if (!st.running) "Receptor apagado" else "Visible como «${st.name}» · ${st.address}",
                    color = OpenTvColors.Muted, fontSize = 12.sp,
                )
            }
            OutlinedButton(onClick = onClose) { Text("Cerrar pantalla") }
        }

        if (!st.hasMedia) {
            Text(
                "Todavía no llegó nada. En la otra app (VLC, BubbleUPnP, Plex, galería…) tocá «Transmitir / Enviar a» y elegí «${st.name.ifEmpty { "OpenTV" }}».\n" +
                    "Órdenes recibidas: ${st.actions} · búsquedas contestadas: ${st.searches}" +
                    (if (st.lastClient.isNotEmpty()) " · último equipo: ${st.lastClient}" else ""),
                color = OpenTvColors.Muted,
            )
        } else {
            val videoBox = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black, RoundedCornerShape(10.dp))
            Box(videoBox, contentAlignment = Alignment.Center) {
                when (st.engine) {
                    ReceiverEngine.REENCODE -> Text(
                        "Re-emitiendo a ${st.tvName.ifEmpty { target?.name ?: "la TV" }}\n${st.reencodeInfo}",
                        color = OpenTvColors.Primary, modifier = Modifier.padding(12.dp),
                    )
                    ReceiverEngine.EXTERNAL_DISPLAY -> Text("Se está viendo en la pantalla externa.", color = OpenTvColors.Primary)
                    else -> if (rp != null) AndroidView(
                        factory = { c -> PlayerView(c).apply { useController = false; this.player = rp.exo } },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = { it.player = null },
                    )
                }
            }
            ExternalPresentation(
                active = st.engine == ReceiverEngine.EXTERNAL_DISPLAY,
                display = container.displayMonitor.currentDisplay(),
                player = { rp!!.exo },
                fit = VideoFit.FIT,
                onFailed = { extError = it },
            )
            Text("Estado: ${st.transport}" + (if (st.videoSize.isNotEmpty()) " · video ${st.videoSize}" else "") + " · " + st.engineNote, color = OpenTvColors.Muted, fontSize = 12.sp)
            val dur = st.durationMs
            val shown = seeking ?: (if (dur > 0) st.positionMs.toFloat() / dur else 0f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(fmt(st.positionMs), color = OpenTvColors.Muted, fontSize = 12.sp)
                Slider(
                    value = shown.coerceIn(0f, 1f), onValueChange = { seeking = it },
                    onValueChangeFinished = { seeking?.let { if (dur > 0) rp?.userSeekTo((it * dur).toLong()) }; seeking = null },
                    enabled = dur > 0, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(if (dur > 0) fmt(dur) else "--:--", color = OpenTvColors.Muted, fontSize = 12.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { rp?.userSeekBy(-10_000) }) { Text("−10 s") }
                Button(onClick = { rp?.userTogglePlay() }) { Text(if (st.transport == "PLAYING") "Pausa" else "Reproducir") }
                OutlinedButton(onClick = { rp?.userSeekBy(10_000) }) { Text("+10 s") }
                OutlinedButton(onClick = { rp?.userStop() }) { Text("Detener") }
            }
        }

        (st.error ?: extError)?.let { Text(it, color = OpenTvColors.Warning) }
        if (st.engine == ReceiverEngine.DIRECT && st.hasMedia) {
            Button(onClick = { pref = ReceiverEngine.REENCODE; prefs.engine = ReceiverEngine.REENCODE; rp?.applyEngineChoice() }, modifier = Modifier.fillMaxWidth()) {
                Text("La TV no lo reproduce: convertir para la TV")
            }
        }

        val logLines by ReceiverLog.lines.collectAsState()
        Text("Registro del receptor", color = OpenTvColors.Primary, fontSize = 16.sp)
        Text(
            "Apps que buscaron el receptor, órdenes recibidas y errores. Si una app no te muestra «OpenTV», mirá si acá aparece que pidió la descripción.",
            color = OpenTvColors.Muted, fontSize = 11.sp,
        )
        Text(if (logLines.isEmpty()) "(sin actividad todavía)" else logLines.takeLast(12).joinToString("\n"), color = OpenTvColors.OnBackground, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val clip = androidx.compose.ui.platform.LocalClipboardManager.current
            OutlinedButton(onClick = { clip.setText(androidx.compose.ui.text.AnnotatedString(ReceiverLog.text())) }) { Text("Copiar registro") }
            OutlinedButton(onClick = { ReceiverLog.clear() }) { Text("Borrar") }
        }

        Text("Motor de salida a la TV", color = OpenTvColors.Primary, fontSize = 16.sp)
        ReceiverEngine.values().forEach { e ->
            val selected = pref == e
            if (selected) {
                Button(onClick = {}, modifier = Modifier.fillMaxWidth()) { Text(e.label) }
            } else {
                OutlinedButton(onClick = { pref = e; prefs.engine = e; rp?.applyEngineChoice() }, modifier = Modifier.fillMaxWidth()) { Text(e.label) }
            }
        }
        Text(pref.help, color = OpenTvColors.Muted, fontSize = 12.sp)

        if (pref == ReceiverEngine.REENCODE || pref == ReceiverEngine.AUTO || pref == ReceiverEngine.DIRECT) {
            Text("TV de salida: ${target?.name ?: "ninguna elegida"}", color = OpenTvColors.OnBackground)
            OutlinedButton(
                onClick = { scope.launch { searching = true; tvs = runCatching { container.dlna.discover() }.getOrDefault(emptyList()).filterNot { ReceiverIds.isOwn(it.udn) }; searching = false } },
                enabled = !searching,
            ) { Text(if (searching) "Buscando…" else "Buscar TVs DLNA") }
            tvs.forEach { d ->
                OutlinedButton(
                    onClick = { scope.launch { container.output.select(TvTarget.DlnaTarget(d)); prefs.tvUdn = d.udn; rp?.applyEngineChoice() } },
                    modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(),
                ) { Text("${d.friendlyName} (${d.modelName})") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ReencodeQuality.values().forEach { q ->
                    if (q == quality) Button(onClick = {}) { Text(q.name.removePrefix("P")) }
                    else OutlinedButton(onClick = { quality = q; prefs.quality = q }) { Text(q.name.removePrefix("P")) }
                }
                Text("Calidad (vale para el próximo video)", color = OpenTvColors.Muted, fontSize = 11.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { lead = (lead - 50).coerceAtLeast(0); prefs.audioLeadMs = lead }) { Text("Audio −") }
                Text("Sincronía de audio: $lead ms", color = OpenTvColors.OnBackground, fontSize = 12.sp)
                OutlinedButton(onClick = { lead = (lead + 50).coerceAtMost(1500); prefs.audioLeadMs = lead }) { Text("Audio +") }
            }
            Text("Si el sonido llega ANTES que la imagen en la TV, subí el valor; si llega después, bajalo. Cambia en el próximo video.", color = OpenTvColors.Muted, fontSize = 11.sp)
        }
    }
}
