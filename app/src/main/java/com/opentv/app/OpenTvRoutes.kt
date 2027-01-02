package com.opentv.app

import android.content.Context
import android.content.Intent
import com.opentv.app.navigation.RouteRequest
import com.opentv.app.receiver.ReceiverActivity

/** Abrir una pantalla de OpenTV desde cualquier home (o desde cualquier parte de la app) sin depender de la navegación interna. */
object OpenTvRoutes {
    fun open(context: Context, route: String): Boolean {
        val r = RouteRequest.accept(route) ?: return false
        val intent = Intent(Intent.ACTION_MAIN).setClass(context, FunctionHostActivity::class.java)
            .putExtra(RouteRequest.EXTRA, r)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    /** Pantalla del receptor («Transmitir a OpenTV»). */
    fun openReceiver(context: Context): Boolean =
        runCatching { context.startActivity(Intent(context, ReceiverActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }.isSuccess
}
