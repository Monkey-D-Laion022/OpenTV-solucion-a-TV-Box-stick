package com.opentv.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Qué «home» usa la app (ronda 37): el original de siempre (Legacy), el Home 2 (estilo Nova TV) o el Home 3 (el v3).
 * Los tres viven en el mismo APK; se elige en el cartel de bienvenida y se cambia en Ajustes > Sistema.
 */
object HomeChoice {
    const val LEGACY = "legacy"
    const val HOME2 = "home2"
    const val HOME3 = "home3"

    /** Extra que pide mostrar el selector de home (lo usan los ajustes de cada home). */
    const val EXTRA_CHOOSE = "opentv_choose_home"

    val ALL = listOf(LEGACY, HOME2, HOME3)

    private const val PREFS = "opentv_home_choice"
    private const val KEY = "choice"
    private const val HOME2_CLASS = "com.opentv.homenova.MainActivity"
    private const val HOME3_CLASS = "com.opentv.home.OpenTvHomeActivity"

    fun label(choice: String): String = when (choice) {
        HOME2 -> "Home 2 (estilo Nova TV)"
        HOME3 -> "Home 3 (el que tiene Seguir viendo y perfiles)"
        else -> "Legacy (el original de OpenTV)"
    }

    /** `null` = todavía no eligió (primer uso). */
    fun get(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)?.takeIf { it in ALL }

    fun set(context: Context, choice: String) {
        if (choice in ALL) context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, choice).apply()
    }

    private fun component(context: Context, choice: String): ComponentName? = when (choice) {
        HOME2 -> ComponentName(context.packageName, HOME2_CLASS)
        HOME3 -> ComponentName(context.packageName, HOME3_CLASS)
        else -> null
    }

    /** El Home 2 solo está si el APK se compiló con withNova=true. */
    fun isAvailable(context: Context, choice: String): Boolean {
        if (choice == LEGACY) return true
        val comp = component(context, choice) ?: return false
        return try {
            context.packageManager.getActivityInfo(comp, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    /** Abre el home elegido (si no es Legacy y está disponible). Devuelve si lo pudo abrir. */
    fun launch(context: Context, choice: String): Boolean {
        val comp = component(context, choice) ?: return false
        if (!isAvailable(context, choice)) return false
        return runCatching { context.startActivity(Intent(Intent.ACTION_MAIN).setComponent(comp)) }.isSuccess
    }

    /** Intent que abre OpenTV mostrando el selector de home. */
    fun chooserIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).putExtra(EXTRA_CHOOSE, true)
}
