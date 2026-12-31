package com.opentv.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
            HomeChoice.ALL.forEach { choice ->
                val available = HomeChoice.isAvailable(context, choice)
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

