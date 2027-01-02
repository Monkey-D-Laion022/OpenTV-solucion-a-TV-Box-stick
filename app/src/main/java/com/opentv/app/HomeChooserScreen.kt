package com.opentv.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.opentv.app.ui.components.TvListItem

/** Cartel de bienvenida: elegir qué home usar. Se puede cambiar después en Ajustes > Sistema. */
@Composable
fun HomeChooserScreen(
    current: String?,
    firstTime: Boolean,
    onPick: (String) -> Unit,
    onCancel: (() -> Unit)?,
) {
    Box(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (firstTime) "Bienvenido a OpenTV" else "Elegir pantalla de inicio",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "Elegí cómo querés ver la app. Después lo cambiás cuando quieras en Ajustes > Sistema.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            val context = androidx.compose.ui.platform.LocalContext.current
            Text(
                text = "Las imágenes son ilustraciones esquemáticas de cada diseño.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            HomeChoice.ALL.forEach { choice ->
                val available = HomeChoice.isAvailable(context, choice)
                if (available) HomePreview(choice)
                TvListItem(
                    title = HomeChoice.label(choice) + if (choice == current) "  ✓ actual" else "",
                    subtitle = if (available) when (choice) {
                        HomeChoice.HOME2 -> "Inicio con filas, apps, En vivo y Descubrir"
                        HomeChoice.HOME3 -> "Inicio con Seguir viendo, perfiles y notificaciones"
                        else -> "La pantalla de siempre de OpenTV"
                    } else "No incluido en esta compilación",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = if (available) ({ onPick(choice) }) else null,
                )
            }
            if (onCancel != null) {
                TvListItem(title = "Cancelar", subtitle = null, modifier = Modifier.fillMaxWidth(), onClick = onCancel)
            }
        }
    }
}


/** Ilustración esquemática (no es una captura real) de cómo se ve cada home. */
@Composable
private fun HomePreview(choice: String) {
    val bg = when (choice) {
        HomeChoice.HOME2 -> Color(0xFF0B1020)
        HomeChoice.HOME3 -> Color(0xFF14141C)
        else -> Color(0xFF101418)
    }
    val accent = when (choice) {
        HomeChoice.HOME2 -> Color(0xFF7C5CFF)
        HomeChoice.HOME3 -> Color(0xFFE50914)
        else -> Color(0xFF2E9BFF)
    }
    val soft = Color(0x33FFFFFF)
    Box(
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 7f).clip(RoundedCornerShape(10.dp)).background(bg).padding(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize()) {
            if (choice == HomeChoice.HOME2) {
                // Barra lateral + banner grande + filas
                Column(Modifier.width(14.dp).fillMaxSize().clip(RoundedCornerShape(4.dp)).background(soft)) {}
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f).fillMaxSize()) {
                if (choice == HomeChoice.LEGACY) {
                    Box(Modifier.fillMaxWidth(0.4f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(accent))
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
                        repeat(4) { Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(5.dp)).background(soft)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
                        repeat(6) { Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(5.dp)).background(soft)) }
                    }
                } else {
                    Box(Modifier.weight(1.4f).fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(accent.copy(alpha = 0.55f)))
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(0.8f).fillMaxWidth()) {
                        repeat(if (choice == HomeChoice.HOME2) 5 else 6) {
                            Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(4.dp)).background(soft))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(0.8f).fillMaxWidth()) {
                        repeat(if (choice == HomeChoice.HOME2) 5 else 8) {
                            Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(4.dp)).background(soft))
                        }
                    }
                }
            }
        }
    }
}
