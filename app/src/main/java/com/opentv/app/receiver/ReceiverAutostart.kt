package com.opentv.app.receiver

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * Enciende el receptor mientras alguna pantalla de OpenTV (cualquier home, la app o la pantalla del receptor) esté a la vista, y lo apaga
 * unos segundos después de que la última se oculta, salvo que el usuario haya activado «Mantener visible con OpenTV cerrada».
 * No hace nada si el usuario lo desactivó en Ajustes.
 */
object ReceiverAutostart : Application.ActivityLifecycleCallbacks {
    private var started = 0
    private val handler = Handler(Looper.getMainLooper())
    private var app: Application? = null
    private val stopTask = Runnable {
        val a = app ?: return@Runnable
        if (started == 0 && !ReceiverPrefs(a).alwaysOn) ReceiverService.stop(a)
    }

    fun install(application: Application) {
        app = application
        application.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        started++
        if (started == 1) (app as? com.opentv.app.OpenTvApp)?.let { com.opentv.app.connect.ConnectionBridge.start(it) }
        handler.removeCallbacks(stopTask)
        val a = app ?: return
        if (started == 1 && ReceiverPrefs(a).enabled && ReceiverHub.status.value.running.not()) runCatching { ReceiverService.start(a) }
    }

    override fun onActivityStopped(activity: Activity) {
        if (started > 0) started--
        if (started == 0) { handler.postDelayed(stopTask, 5_000); com.opentv.app.connect.ConnectionBridge.stop() }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
