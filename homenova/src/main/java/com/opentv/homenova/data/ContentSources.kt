package com.opentv.homenova.data

import android.content.Context
import com.opentv.homenova.core.MediaEntry
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Contenido REAL del home (ronda 36): reemplaza las películas y canales de ejemplo.
 *  - En vivo: la lista M3U que el usuario pega en Ajustes > Contenido.
 *  - Catálogo (Descubrir/Tendencias): filas TMDB que la app OpenTV ya descargó (cacheDir/catalog/row-*.json). Es solo información: no se reproduce.
 */
class ContentSources(private val context: Context) {

    data class Catalog(
        val featured: List<MediaEntry>,
        val trending: List<MediaEntry>,
        val upcoming: List<MediaEntry>,
        val all: List<MediaEntry>,
    )

    suspend fun loadLive(listUrl: String): List<MediaEntry> = withContext(Dispatchers.IO) {
        val url = listUrl.trim()
        if (url.isEmpty()) return@withContext emptyList()
        val cache = File(context.filesDir, "nova_live.m3u")
        val text = try {
            val body = fetch(url)
            runCatching { cache.writeText(url + "\n" + body) }
            body
        } catch (e: Exception) {
            runCatching {
                val saved = cache.readText()
                val nl = saved.indexOf('\n')
                if (nl > 0 && saved.substring(0, nl) == url) saved.substring(nl + 1) else ""
            }.getOrDefault("")
        }
        M3uParser.parse(text)
            .distinctBy { it.url }
            .map { ch ->
                MediaEntry(
                    id = "live-" + Integer.toHexString(ch.url.hashCode()),
                    title = ch.name,
                    subtitle = ch.group ?: "Canal en vivo",
                    description = "Canal de tu lista IPTV.",
                    year = 0,
                    rating = "",
                    durationMinutes = 0,
                    genres = listOfNotNull(ch.group),
                    paletteSeed = abs(ch.url.hashCode()) % 200,
                    videoUrl = ch.url,
                    isLive = true,
                    liveProgram = ch.group,
                )
            }
    }

    private fun fetch(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 15_000
        conn.instanceFollowRedirects = true
        try {
            if (conn.responseCode !in 200..299) throw java.io.IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { r ->
                val sb = StringBuilder()
                val buf = CharArray(8192)
                while (true) {
                    val n = r.read(buf)
                    if (n < 0) break
                    sb.append(buf, 0, n)
                    if (sb.length > 6_000_000) break
                }
                sb.toString()
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun loadCatalog(): Catalog = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "catalog")
        val trending = readRow(File(dir, "row-trending.json"), null)
        val movies = readRow(File(dir, "row-movies.json"), "movie")
        val series = readRow(File(dir, "row-series.json"), "tv")
        val upcoming = readRow(File(dir, "row-upcoming.json"), "movie")
        val all = (trending + movies + series + upcoming).distinctBy { it.id }
        Catalog(featured = trending.take(4), trending = trending, upcoming = upcoming, all = all)
    }

    private fun readRow(file: File, defaultKind: String?): List<MediaEntry> = try {
        if (!file.isFile) {
            emptyList()
        } else {
            val text = file.readText(Charsets.UTF_8)
            val body = text.substring(text.indexOf('\n') + 1)
            val results = JSONObject(body).optJSONArray("results")
            val out = ArrayList<MediaEntry>()
            if (results != null) {
                for (i in 0 until results.length()) {
                    val m = results.optJSONObject(i) ?: continue
                    val kind = m.optString("media_type", "").ifEmpty { defaultKind ?: "" }
                    if (kind != "movie" && kind != "tv") continue
                    val id = m.optLong("id", -1L)
                    val title = m.optString("title", "").ifEmpty { m.optString("name", "") }.trim()
                    if (id < 0 || title.isEmpty()) continue
                    val date = m.optString("release_date", "").ifEmpty { m.optString("first_air_date", "") }
                    val vote = m.optDouble("vote_average", 0.0)
                    val genresArr = m.optJSONArray("genre_ids")
                    val genres = ArrayList<String>()
                    if (genresArr != null) for (g in 0 until genresArr.length()) GENRES[genresArr.optInt(g)]?.let { genres.add(it) }
                    out.add(
                        MediaEntry(
                            id = "tmdb-$kind-$id",
                            title = title,
                            subtitle = (if (kind == "tv") "Serie" else "Película") + (if (date.length >= 4) " · ${date.substring(0, 4)}" else ""),
                            description = m.optString("overview", "").trim().ifEmpty { "Sin descripción disponible." },
                            year = date.take(4).toIntOrNull() ?: 0,
                            rating = if (vote > 0.0) "★ " + String.format(java.util.Locale.US, "%.1f", vote) else "",
                            durationMinutes = 0,
                            genres = genres,
                            paletteSeed = (id % 200).toInt(),
                            videoUrl = null,
                            badge = null,
                        ),
                    )
                }
            }
            out
        }
    } catch (e: Exception) {
        emptyList()
    }

    private companion object {
        val GENRES = mapOf(
            28 to "Acción", 12 to "Aventura", 16 to "Animación", 35 to "Comedia", 80 to "Crimen", 99 to "Documental",
            18 to "Drama", 10751 to "Familia", 14 to "Fantasía", 36 to "Historia", 27 to "Terror", 10402 to "Música",
            9648 to "Misterio", 10749 to "Romance", 878 to "Ciencia ficción", 10770 to "Película de TV", 53 to "Suspense",
            10752 to "Bélica", 37 to "Western", 10759 to "Acción y aventura", 10762 to "Infantil", 10763 to "Noticias",
            10764 to "Reality", 10765 to "Ciencia ficción", 10766 to "Telenovela", 10767 to "Charla", 10768 to "Guerra y política",
        )
    }
}
