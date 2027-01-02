package com.opentv.homenova

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.ComponentActivity
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Home 2 de prueba (inspirado en el launcher de TV, con identidad propia). Horizontal fija por manifest. Sin categoría HOME: no compite con
 * `.HomeAlias` de OpenTV ni cambia el launcher del dispositivo.
 */
class MainActivity : ComponentActivity() {

    /** Sube cuando se pulsa el botón de Asistente/Voz del control remoto. */
    private val voiceRequests = MutableStateFlow(0)

    /** Pantalla pedida por otro home u otra parte de OpenTV (extra [EXTRA_NOVA_ROUTE]); NovaTvApp la atiende y la pone en null. */
    private val routeRequests = MutableStateFlow<String?>(null)

    /** Si otro home abrió esta pantalla (Descubrir, En vivo…), Atrás vuelve a ese home en lugar de quedarse acá. */
    private val backToOrigin = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { finish() }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            AppContainer.get(application).notifyPackagesChanged()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        // Las difusiones de paquetes no se pueden declarar en el manifest desde Android 8: se registra por código mientras la pantalla vive.
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        routeRequests.value = intent?.getStringExtra(EXTRA_NOVA_ROUTE)
        backToOrigin.isEnabled = intent?.getBooleanExtra("nova_from_other", false) == true
        onBackPressedDispatcher.addCallback(this, backToOrigin)
        setContent {
            NovaTvApp(voiceRequests = voiceRequests, routeRequests = routeRequests)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_NOVA_ROUTE)?.let { routeRequests.value = it }
        backToOrigin.isEnabled = intent.getBooleanExtra("nova_from_other", false)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOICE_ASSIST || keyCode == KeyEvent.KEYCODE_SEARCH) {
            voiceRequests.value = voiceRequests.value + 1
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(packageReceiver) }
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    companion object {
        /** Valores: discover, live, search, voice, settings, apps, notifications. */
        const val EXTRA_NOVA_ROUTE = "nova_route"
    }
}
