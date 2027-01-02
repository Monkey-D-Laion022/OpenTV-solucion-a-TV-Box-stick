package com.opentv.app

import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.opentv.app.navigation.OpenTvNavHost
import com.opentv.app.navigation.RouteRequest
import com.opentv.app.ui.theme.OpenTvTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Funciones de OpenTV para CUALQUIER home (Legacy, Home 2, Home 3): abre directo la pantalla pedida (IPTV, DLNA, Miracast, receptor…)
 * sin mostrar el Inicio Legacy. Al salir de la primera pantalla se cierra y se vuelve al home desde el que se abrió.
 * Las pantallas son las mismas de siempre (una sola app, un solo conjunto de funciones); el home es solo la portada.
 */
class FunctionHostActivity : ComponentActivity() {
    private val routeRequests = MutableStateFlow(RouteRequest(0, null))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val first = RouteRequest.accept(intent?.getStringExtra(RouteRequest.EXTRA))
        if (first == null) { finish(); return }
        addOnNewIntentListener { i ->
            RouteRequest.accept(i.getStringExtra(RouteRequest.EXTRA))?.let { r -> routeRequests.update { RouteRequest(it.id + 1, r) } }
        }
        setContent {
            OpenTvTheme {
                OpenTvNavHost(routeRequests = routeRequests, startRoute = first, onExit = { finish() })
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            val c = WindowCompat.getInsetsController(window, window.decorView)
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) { onBackPressedDispatcher.onBackPressed(); return true }
        return super.onKeyDown(keyCode, event)
    }
}
