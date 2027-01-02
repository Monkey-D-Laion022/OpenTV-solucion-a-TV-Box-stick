package com.opentv.app.ui.connections

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opentv.app.connect.ConnectionBridge
import com.opentv.app.connect.ConnectionSummary
import com.opentv.app.navigation.Routes
import com.opentv.app.transmission.TransmissionRegistry

private val Card = Color(0xFF101826)
private val Item = Color(0xFF1B2636)
private val Ink = Color(0xFFE8ECF4)
private val Muted = Color(0xFF9AA4B8)
private val Accent = Color(0xFF4FD1C5)
private val Ok = Color(0xFF6BD68A)

/**
 * Panel de conexiones compartido por los homes de :app (Legacy y Home 3; el Home 2 tiene su equivalente leyendo el mismo puente).
 * Sin conexión: muestra TODAS las formas de conectar con su función. Con conexión: desaparece ese listado y muestra de qué manera está
 * conectado el celular. Independiente del tema de cada home (solo foundation).
 */
@Composable
fun ConnectionPanel(
    onOpenRoute: (String) -> Unit,
    onOpenReceiver: () -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 0.dp,
) {
    val snap by ConnectionBridge.state.collectAsState()
    Column(
        modifier.fillMaxWidth().padding(horizontal = horizontalPadding).clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (snap.connected) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.padding(top = 5.dp).clip(RoundedCornerShape(50)).background(Ok).padding(5.dp))
                BasicText(snap.headline(), style = TextStyle(color = Ok, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
            }
            snap.active.forEach { a ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Item).padding(10.dp)) {
                    BasicText(a.title, style = TextStyle(color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                    BasicText(a.detail, style = TextStyle(color = Muted, fontSize = 12.sp))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!TransmissionRegistry.isEmpty) Pill("Detener transmisión") { TransmissionRegistry.stopAll() }
                Pill("Ver conexiones") { onOpenRoute(Routes.CONNECTIONS) }
            }
        } else {
            BasicText("Conexiones disponibles", style = TextStyle(color = Accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
            BasicText("Elegí cómo conectar el celular a la TV. Cuando se conecte, este panel te dirá de qué manera.", style = TextStyle(color = Muted, fontSize = 12.sp))
            snap.available.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { c ->
                        Row(
                            Modifier.weight(1f).heightIn(min = 72.dp).clip(RoundedCornerShape(10.dp)).background(Item)
                                .clickable { if (c.route == null) onOpenReceiver() else onOpenRoute(c.route) }.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Card), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                Icon(connIcon(c.id), contentDescription = null, tint = Accent, modifier = Modifier.size(24.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                BasicText(c.title, style = TextStyle(color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                                BasicText(c.subtitle, style = TextStyle(color = Muted, fontSize = 11.sp))
                            }
                        }
                    }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Pill(text: String, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(Item).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp)) {
        BasicText(text, style = TextStyle(color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
    }
}


/** Un ícono por conexión (mismo criterio en los tres homes). */
fun connIcon(id: String): ImageVector = when (id) {
    "iptv" -> Icons.Rounded.Tv
    "web" -> Icons.Rounded.Language
    "dlna" -> Icons.Rounded.Cast
    "miracast" -> Icons.Rounded.ScreenShare
    "mirror" -> Icons.Rounded.Smartphone
    "link" -> Icons.Rounded.SportsEsports
    "cast" -> Icons.Rounded.PlayCircle
    else -> Icons.Rounded.CastConnected
}
