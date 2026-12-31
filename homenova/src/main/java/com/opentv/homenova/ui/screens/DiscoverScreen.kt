package com.opentv.homenova.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.opentv.homenova.core.MediaEntry
import com.opentv.homenova.ui.components.ContentRow
import com.opentv.homenova.ui.theme.LocalNovaPalette

@Composable
fun DiscoverScreen(
    catalogue: List<MediaEntry>,
    onPlay: (MediaEntry) -> Unit,
    onDetails: (MediaEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalNovaPalette.current
    val state = rememberLazyListState()

    LazyColumn(
        state = state,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 42.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item(key = "header") {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 40.dp),
            ) {
                Text(
                    text = "Descubrir",
                    style = MaterialTheme.typography.displayMedium,
                    color = palette.textPrimary,
                )
                Text(
                    text = "Tendencias, películas y series del catálogo, por género.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary,
                )
            }
        }

        if (catalogue.isEmpty()) {
            item(key = "empty") {
                com.opentv.homenova.ui.components.EmptyState(
                    icon = Icons.Rounded.Tv,
                    title = "El catálogo está vacío",
                    body = "Abrí el catálogo dentro de OpenTV con tu clave de TMDB para descargarlo; después aparece aquí.",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item(key = "latest") {
            ContentRow(
                title = "Recién llegados",
                subtitle = "Catálogo TMDB (información)",
                items = catalogue.filter { it.year > 0 }.sortedByDescending { it.year }.take(12),
                onSelect = onPlay,
                onLongSelect = onDetails,
            )
        }

        val topGenres = catalogue.flatMap { it.genres }.groupingBy { it }.eachCount()
            .filter { it.value >= 3 }.entries.sortedByDescending { it.value }.take(6).map { it.key }
        topGenres.forEach { genre ->
            item(key = "genre-$genre") {
                ContentRow(
                    title = genre,
                    items = catalogue.filter { genre in it.genres },
                    onSelect = onPlay,
                    onLongSelect = onDetails,
                )
            }
        }
    }
}
