package com.opentv.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.opentv.app.navigation.OpenTvNavHost
import com.opentv.app.navigation.RouteRequest
import com.opentv.app.ui.theme.OpenTvTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

class MainActivity : ComponentActivity() {

    /** Sube cada vez que llega el botón Inicio con OpenTV como launcher (ver HomeAlias). */
    private val homeRequests = MutableStateFlow(0)

    /** Pedidos de abrir una pantalla concreta (extra [RouteRequest.EXTRA]); lo usa el Home 2 de prueba. */
    private val routeRequests = MutableStateFlow(RouteRequest(0, null))

    /** Cartel de elección de home (primer uso o pedido desde Ajustes). */
    private var chooserVisible by mutableStateOf(false)
    private var chooserFirstTime by mutableStateOf(false)

    /** Se abrió otro home en lugar de esta pantalla: no hay que cortar la proyección al cerrarse esta Activity. */
    private var redirected = false

    /** Solo el toque al ícono o el botón Inicio (no los accesos internos de los homes, que traen una ruta) llevan al home elegido. */
    private fun wantsChosenHome(intent: Intent?): Boolean {
        if (intent == null || intent.getStringExtra(RouteRequest.EXTRA) != null) return false
        return intent.hasCategory(Intent.CATEGORY_LAUNCHER) || intent.hasCategory(Intent.CATEGORY_HOME)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Dibujar detrás de las barras del sistema y de la muesca: sin franjas negras propias.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        // Un centro multimedia conectado a un TV no debe apagar la pantalla mientras se usa.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val choice = HomeChoice.get(this)
        if (intent.getBooleanExtra(HomeChoice.EXTRA_CHOOSE, false) || choice == null) {
            chooserVisible = true
            chooserFirstTime = choice == null
        } else if (choice != HomeChoice.LEGACY && savedInstanceState == null && wantsChosenHome(intent) && HomeChoice.launch(this, choice)) {
            redirected = true
            finish()
            return
        }

        // Con launchMode singleTask, el botón Inicio llega como un intent nuevo a esta Activity.
        addOnNewIntentListener { intent ->
            val current = HomeChoice.get(this)
            if (intent.getBooleanExtra(HomeChoice.EXTRA_CHOOSE, false)) {
                chooserVisible = true
                chooserFirstTime = current == null
            } else if (!chooserVisible && current != null && current != HomeChoice.LEGACY && wantsChosenHome(intent) && HomeChoice.launch(this, current)) {
                return@addOnNewIntentListener
            } else {
                if (intent.hasCategory(Intent.CATEGORY_HOME)) homeRequests.update { it + 1 }
                acceptRoute(intent)
            }
        }
        acceptRoute(intent)

        setContent {
            OpenTvTheme {
                if (chooserVisible) {
                    HomeChooserScreen(
                        current = HomeChoice.get(this@MainActivity),
                        firstTime = chooserFirstTime,
                        onPick = { picked ->
                            HomeChoice.set(this@MainActivity, picked)
                            chooserVisible = false
                            if (picked != HomeChoice.LEGACY && HomeChoice.launch(this@MainActivity, picked)) {
                                redirected = true
                                finish()
                            }
                        },
                        onCancel = if (chooserFirstTime) null else ({ chooserVisible = false }),
                    )
                } else {
                    OpenTvNavHost(homeRequests = homeRequests, routeRequests = routeRequests)
                }
            }
        }
    }

    private fun acceptRoute(intent: Intent?) {
        val route = RouteRequest.accept(intent?.getStringExtra(RouteRequest.EXTRA)) ?: return
        routeRequests.update { RouteRequest(it.id + 1, route) }
    }

    override fun onDestroy() {
        // Al cerrar la app de verdad se corta la proyección: no queda ninguna ventana ni servidor vivos.
        if (isFinishing && !redirected) (application as OpenTvApp).container.shutdownProjection()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Escape (teclado o mando) equivale a Atrás. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
