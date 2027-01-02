package com.opentv.app.ui.connections

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast

/**
 * Acceso a notificaciones (para «Seguir viendo» de otras apps). El servicio viene DESACTIVADO de fábrica: solo se habilita cuando el
 * usuario lo pide, así la app no declara de entrada una escucha de notificaciones activa.
 *
 * En Android 13+ las apps instaladas fuera de Play Store quedan con los «ajustes restringidos» y el interruptor sale bloqueado
 * («A la app se le negó el acceso»). Se desbloquea en Información de la app > ⋮ > «Permitir ajustes restringidos»; [openAppInfo] lo abre.
 */
object NotificationAccess {
    private const val SERVICE = "com.opentv.home.OpenTvNotificationService"

    private fun component(context: Context) = ComponentName(context.packageName, SERVICE)

    fun isGranted(context: Context): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
        return flat.split(':').any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }
    }

    fun open(context: Context) {
        runCatching {
            context.packageManager.setComponentEnabledSetting(component(context), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        }
        if (Build.VERSION.SDK_INT >= 33 && !isGranted(context)) {
            Toast.makeText(
                context,
                "Si el interruptor sale bloqueado: Info de la app > ⋮ > «Permitir ajustes restringidos» y volvé a intentar.",
                Toast.LENGTH_LONG,
            ).show()
        }
        val intent = if (Build.VERSION.SDK_INT >= 30) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }
        val ok = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (!ok) runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Pantalla «Información de la app» de OpenTV (ahí está «Permitir ajustes restringidos»). */
    fun openAppInfo(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
