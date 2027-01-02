package com.opentv.app

import android.app.Application
import android.content.ComponentCallbacks2

class OpenTvApp : Application() {

    /** Dependencias compartidas; se crean perezosamente al usarse por primera vez. */
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        // Receptor DLNA («Transmitir a OpenTV» desde otras apps): se enciende con la app a la vista. Ver docs/RECEPTOR-DLNA.md.
        com.opentv.app.receiver.ReceiverAutostart.install(this)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Solo ante presión real de memoria; ir a otra app (UI_HIDDEN) no justifica vaciar la caché.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) {
            container.trimMemory()
        }
    }
}
