package com.opentv.homenova.extras

import android.content.Context
import android.content.Intent

/**
 * Accesos a las funciones de OpenTV (el espíritu del Home original). El Home 2 vive dentro del mismo APK que OpenTV, así que abre la
 * actividad principal de OpenTV pidiéndole una pantalla por el extra [EXTRA_ROUTE]. Las rutas deben coincidir con
 * `RouteRequest.ALLOWED` de la app (ahí se validan; una ruta desconocida se ignora).
 */
enum class OpenTvLink(val title: String, val subtitle: String, val route: String) {
    Iptv("Transmitir (IPTV)", "Pantalla a la TV, 1080p60", "iptv"),
    Dlna("Transmitir por DLNA", "Para TV sin Miracast", "dlna_mirror"),
    Connections("Conexiones", "Miracast, DLNA, PS3", "connections"),
    Media("Multimedia", "Reproducir y catálogo", "media"),
    Apps("Apps de OpenTV", "Administrar y abrir", "apps"),
    Remote("Control remoto", "Usar el celular de mando", "remote"),
    Settings("Ajustes de OpenTV", "Catálogo y herramientas", "settings"),
    ;

    fun launch(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_MAIN)
            .setClassName(context.packageName, MAIN_ACTIVITY)
            .putExtra(EXTRA_ROUTE, route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    companion object {
        const val MAIN_ACTIVITY = "com.opentv.app.FunctionHostActivity"
        const val EXTRA_ROUTE = "opentv_route"
        const val RECEIVER_ACTIVITY = "com.opentv.app.receiver.ReceiverActivity"
        const val HOME3_ACTIVITY = "com.opentv.home.OpenTvHomeActivity"
        const val EXTRA_HOME3_ACTION = "opentv_home_action"

        /** Pantalla del receptor («Transmitir a OpenTV»). */
        fun openReceiver(context: Context): Boolean = runCatching {
            context.startActivity(Intent().setClassName(context.packageName, RECEIVER_ACTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }.isSuccess

        /** Una función del Home 3 (p. ej. `profiles`). */
        fun openHome3Action(context: Context, action: String): Boolean = runCatching {
            context.startActivity(
                Intent(Intent.ACTION_MAIN).setClassName(context.packageName, HOME3_ACTIVITY)
                    .putExtra(EXTRA_HOME3_ACTION, action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }.isSuccess

        /** Habilita el lector de notificaciones (viene desactivado) y abre su pantalla de acceso. */
        fun openNotificationAccess(context: Context): Boolean = runCatching {
            val cn = android.content.ComponentName(context.packageName, "com.opentv.home.OpenTvNotificationService")
            context.packageManager.setComponentEnabledSetting(cn, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP)
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                android.widget.Toast.makeText(context, "Si el interruptor sale bloqueado: Info de la app > ⋮ > «Permitir ajustes restringidos».", android.widget.Toast.LENGTH_LONG).show()
            }
            context.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess

        /** Una pantalla de ajustes del sistema. */
        fun openSystem(context: Context, action: String): Boolean =
            runCatching { context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
}
