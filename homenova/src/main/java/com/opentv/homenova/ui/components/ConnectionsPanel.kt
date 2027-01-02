package com.opentv.homenova.ui.components

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opentv.homenova.extras.OpenTvLink
import com.opentv.homenova.ui.theme.LocalNovaPalette
import org.json.JSONObject

/** Lo que el puente de OpenTV (app) publica sobre las conexiones; este módulo no puede referenciar la app, así que lo lee de SharedPreferences. */
private class ConnItem(val id: String, val title: String, val subtitle: String, val route: String)

private class ConnView(
    val headline: String,
    val connected: Boolean,
    val active: List<Pair<String, String>>,
    val available: List<ConnItem>,
)

private const val BRIDGE_PREFS = "opentv_bridge"
private const val BRIDGE_KEY = "snapshot"
private const val RECEIVER_ACTIVITY = "com.opentv.app.receiver.ReceiverActivity"

private fun parse(json: String?): ConnView? {
    if (json.isNullOrEmpty()) return null
    return runCatching {
        val o = JSONObject(json)
        val act = o.getJSONArray("active")
        val av = o.getJSONArray("available")
        ConnView(
            o.optString("headline"),
            act.length() > 0,
            (0 until act.length()).map { act.getJSONObject(it).let { a -> a.optString("title") to a.optString("detail") } },
            (0 until av.length()).map { av.getJSONObject(it).let { a -> ConnItem(a.optString("id"), a.optString("title"), a.optString("subtitle"), a.optString("route")) } },
        )
    }.getOrNull()
}

private fun open(context: Context, route: String) {
    if (route.isEmpty()) {
        runCatching {
            context.startActivity(Intent().setClassName(context.packageName, RECEIVER_ACTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    } else {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_MAIN).setClassName(context.packageName, OpenTvLink.MAIN_ACTIVITY)
                    .putExtra(OpenTvLink.EXTRA_ROUTE, route).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
    }
}

/**
 * Panel de conexiones del Home 2 (mismo contenido que en los otros homes): sin conexión lista todas las formas de conectar con su función;
 * conectado, desaparece el listado y muestra de qué manera está conectado el celular.
 */
@Composable
fun ConnectionsPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val palette = LocalNovaPalette.current
    var view by remember { mutableStateOf<ConnView?>(null) }
    DisposableEffect(Unit) {
        val sp = context.getSharedPreferences(BRIDGE_PREFS, Context.MODE_PRIVATE)
        view = parse(sp.getString(BRIDGE_KEY, null))
        val l = SharedPreferences.OnSharedPreferenceChangeListener { p, k -> if (k == BRIDGE_KEY) view = parse(p.getString(BRIDGE_KEY, null)) }
        sp.registerOnSharedPreferenceChangeListener(l)
        onDispose { sp.unregisterOnSharedPreferenceChangeListener(l) }
    }
    val v = view ?: return
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(palette.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (v.connected) {
            Text(v.headline, color = palette.success, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            v.active.forEach { (title, detail) ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.surfaceElevated).padding(12.dp)) {
                    Text(title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(detail, color = palette.textSecondary, fontSize = 12.sp)
                }
            }
            Tile("Ver conexiones y detener", "Abre las conexiones de OpenTV", Modifier.fillMaxWidth(), Icons.Rounded.CastConnected) { open(context, "connections") }
        } else {
            Text("Conexiones disponibles", color = palette.accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text("Elegí cómo conectar el celular a la TV. Al conectarse, acá verás de qué manera.", color = palette.textMuted, fontSize = 12.sp)
            v.available.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { c -> Tile(c.title, c.subtitle, Modifier.weight(1f), connIcon(c.id)) { open(context, c.route) } }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Tile(title: String, subtitle: String, modifier: Modifier, icon: ImageVector, onClick: () -> Unit) {
    val palette = LocalNovaPalette.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.heightIn(min = 72.dp).clip(RoundedCornerShape(12.dp)).background(palette.surfaceElevated)
            .border(2.dp, if (focused) palette.accent else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }.clickable(onClick = onClick).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(palette.surface), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = palette.textSecondary, fontSize = 11.sp)
        }
    }
}

private fun connIcon(id: String): ImageVector = when (id) {
    "iptv" -> Icons.Rounded.Tv
    "web" -> Icons.Rounded.Language
    "dlna" -> Icons.Rounded.Cast
    "miracast" -> Icons.Rounded.ScreenShare
    "mirror" -> Icons.Rounded.Smartphone
    "link" -> Icons.Rounded.SportsEsports
    "cast" -> Icons.Rounded.PlayCircle
    else -> Icons.Rounded.CastConnected
}
