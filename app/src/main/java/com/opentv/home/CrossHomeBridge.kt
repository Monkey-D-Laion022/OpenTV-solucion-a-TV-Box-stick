package com.opentv.home

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Comparte con los otros homes (p. ej. el Home 2, que vive en otro módulo y no puede ver este código) lo que la escucha de notificaciones
 * descubre: las notificaciones de otras apps y lo que se está reproduciendo en ellas («Seguir viendo»). Se guarda en las preferencias
 * privadas `opentv_bridge` (mismo proceso, mismo paquete; no sale del teléfono). Sin «Acceso a notificaciones» las listas quedan vacías.
 */
object CrossHomeBridge {
    const val PREFS = "opentv_bridge"
    const val KEY_NOTIFS = "notifs"
    const val KEY_NOWPLAYING = "nowplaying"

    fun write(context: Context, notifs: List<NotifItem>, media: List<NowPlaying>) {
        val n = JSONArray()
        notifs.take(30).forEach {
            n.put(JSONObject().put("key", it.key).put("pkg", it.packageName).put("app", it.appLabel).put("title", it.title).put("text", it.text).put("at", it.postedAt))
        }
        val m = JSONArray()
        media.take(10).forEach {
            m.put(JSONObject().put("pkg", it.packageName).put("app", it.appLabel).put("title", it.title).put("subtitle", it.subtitle).put("playing", it.playing))
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_NOTIFS, n.toString()).putString(KEY_NOWPLAYING, m.toString()).apply()
    }
}
