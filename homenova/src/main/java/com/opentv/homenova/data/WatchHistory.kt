package com.opentv.homenova.data

import android.content.Context
import com.opentv.homenova.core.MediaEntry
import org.json.JSONArray
import org.json.JSONObject

/** «Seguir viendo»: guarda el avance de lo que se reproduce en el player del home (no de otras apps). */
class WatchHistory(context: Context) {
    private val prefs = context.getSharedPreferences("nova_history", Context.MODE_PRIVATE)

    private fun read(): MutableList<JSONObject> {
        val arr = try { JSONArray(prefs.getString(KEY, "[]")) } catch (e: Exception) { JSONArray() }
        val out = ArrayList<JSONObject>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(it) }
        return out
    }

    private fun write(list: List<JSONObject>) {
        val arr = JSONArray()
        list.take(MAX).forEach { arr.put(it) }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    fun save(media: MediaEntry, positionMs: Long, durationMs: Long) {
        if (media.isLive || media.videoUrl == null || durationMs <= 0L) return
        val list = read()
        list.removeAll { it.optString("id") == media.id }
        val ratio = positionMs.toDouble() / durationMs.toDouble()
        if (ratio < 0.95 && positionMs >= 10_000L) {
            list.add(
                0,
                JSONObject()
                    .put("id", media.id).put("title", media.title).put("subtitle", media.subtitle)
                    .put("url", media.videoUrl).put("pos", positionMs).put("dur", durationMs).put("seed", media.paletteSeed),
            )
        }
        write(list)
    }

    fun positionOf(id: String): Long = read().firstOrNull { it.optString("id") == id }?.optLong("pos", 0L) ?: 0L

    fun items(): List<MediaEntry> = read().map {
        val dur = it.optLong("dur", 1L).coerceAtLeast(1L)
        MediaEntry(
            id = it.optString("id"),
            title = it.optString("title"),
            subtitle = it.optString("subtitle"),
            description = "Seguís donde lo dejaste.",
            year = 0,
            rating = "",
            durationMinutes = (dur / 60_000L).toInt(),
            genres = emptyList(),
            paletteSeed = it.optInt("seed", 0),
            videoUrl = it.optString("url").ifEmpty { null },
            progress = (it.optLong("pos", 0L).toFloat() / dur.toFloat()).coerceIn(0f, 1f),
        )
    }

    private companion object {
        const val KEY = "items"
        const val MAX = 20
    }
}
