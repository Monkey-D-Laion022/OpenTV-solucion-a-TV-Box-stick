package com.opentv.app.ui.connections

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opentv.app.HomeChoice
import com.opentv.app.OpenTvRoutes

private val Card = Color(0xFF101826)
private val Item = Color(0xFF1B2636)
private val Ink = Color(0xFFE8ECF4)
private val Muted = Color(0xFF9AA4B8)
private val Accent = Color(0xFF4FD1C5)

private class Fn(val title: String, val subtitle: String, val icon: ImageVector, val needs: String?, val run: (Context) -> Unit)

private fun nova(ctx: Context, route: String) {
    runCatching {
        ctx.startActivity(
            Intent().setClassName(ctx.packageName, "com.opentv.homenova.MainActivity")
                .putExtra("nova_route", route).putExtra("nova_from_other", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }
}

/**
 * Funciones de OpenTV que tienen que estar en TODOS los homes (el home es solo la portada). Las que se implementaron dentro del Home 2 o del
 * Home 3 se abren desde acá y, al salir, se vuelve al home de origen. Las que no están compiladas en esta versión no se muestran.
 */
@Composable
fun FunctionsPanel(modifier: Modifier = Modifier, horizontalPadding: Dp = 0.dp) {
    val ctx = LocalContext.current
    val items = remember(ctx) {
        listOf(
            Fn("Descubrir", "Catálogo y tendencias", Icons.Rounded.Explore, HomeChoice.HOME2) { nova(it, "discover") },
            Fn("TV en vivo", "Canales de tu lista", Icons.Rounded.LiveTv, HomeChoice.HOME2) { nova(it, "live") },
            Fn("Buscar", "Apps, canales y películas", Icons.Rounded.Search, HomeChoice.HOME2) { nova(it, "search") },
            Fn("Asistente de voz", "Hablale a OpenTV", Icons.Rounded.Mic, HomeChoice.HOME2) { nova(it, "voice") },
            Fn("Personalización", "Temas y colores", Icons.Rounded.Palette, HomeChoice.HOME2) { nova(it, "settings") },
            Fn("Perfiles", "Favoritos por perfil", Icons.Rounded.Person, HomeChoice.HOME3) { c ->
                runCatching {
                    c.startActivity(
                        Intent().setClassName(c.packageName, "com.opentv.home.OpenTvHomeActivity").putExtra("opentv_home_action", "profiles")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    )
                }
            },
            Fn("Leer notificaciones", "Activa «Seguir viendo»", Icons.Rounded.Notifications, null) { NotificationAccess.open(it) },
            Fn("Ajustes restringidos", "Desbloquear notificaciones", Icons.Rounded.Lock, null) { NotificationAccess.openAppInfo(it) },
            Fn("Protector de pantalla", "OpenTV como salvapantallas", Icons.Rounded.Schedule, null) {
                runCatching { it.startActivity(Intent(Settings.ACTION_DREAM_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            },
            Fn("Recibir de otras apps", "Transmitir a OpenTV", Icons.Rounded.Cast, null) { OpenTvRoutes.openReceiver(it) },
            Fn("Cambiar de Home", "Legacy, Home 2 o Home 3", Icons.Rounded.SwapHoriz, null) { c ->
                runCatching { c.startActivity(HomeChoice.chooserIntent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            },
        ).filter { it.needs == null || HomeChoice.isAvailable(ctx, it.needs) }
    }
    Column(
        modifier.fillMaxWidth().padding(horizontal = horizontalPadding).clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText("Funciones de OpenTV", style = TextStyle(color = Accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
        items.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { f ->
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Item).clickable { f.run(ctx) }.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(Card), contentAlignment = Alignment.Center) {
                            Icon(f.icon, contentDescription = null, tint = Accent, modifier = Modifier.size(22.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            BasicText(f.title, style = TextStyle(color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
                            BasicText(f.subtitle, style = TextStyle(color = Muted, fontSize = 10.sp))
                        }
                    }
                }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}
