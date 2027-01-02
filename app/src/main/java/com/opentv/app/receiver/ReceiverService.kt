package com.opentv.app.receiver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import com.opentv.app.MainActivity
import com.opentv.app.OpenTvApp
import com.opentv.app.stream.LanIp
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Receptor DLNA de OpenTV: mientras corre, OpenTV aparece como pantalla («Transmitir a…») en las otras apps de la red.
 * Servicio en primer plano (tipo mediaPlayback) con notificación y botón para apagarlo. NO verificado en hardware.
 */
@OptIn(UnstableApi::class)
class ReceiverService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var http: ReceiverHttpServer? = null
    private var ssdp: SsdpAdvertiser? = null
    private var mcLock: WifiManager.MulticastLock? = null
    private var player: ReceiverPlayer? = null
    private var booted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { shutdown(); return START_NOT_STICKY }
        goForeground(notification("Listo para recibir video de otras apps"))
        if (!booted) boot()
        return START_STICKY
    }

    private fun goForeground(n: Notification) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(NOTIF_ID, n)
    }

    private fun boot() {
        booted = true
        val app = application as OpenTvApp
        val c = app.container
        val prefs = ReceiverPrefs(this)
        val udn = prefs.udn
        ReceiverIds.ownUdn = udn
        val ip = LanIp.pick()
        if (ip == null) {
            ReceiverHub.update { it.copy(running = false, error = "No hay una red Wi-Fi local: el receptor no puede anunciarse.") }
            stopSelf(); return
        }
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            mcLock = wm.createMulticastLock("OpenTV:receiver").apply { setReferenceCounted(false); acquire() }
        }
        val pl = ReceiverPlayer(applicationContext, c.dlna, c.output, c.displayMonitor, prefs)
        player = pl
        var server: ReceiverHttpServer? = null
        val core = ReceiverCore(pl) { service -> server?.notifyChanged(service) }
        pl.core = core
        val srv = ReceiverHttpServer(core, udn = { udn }, friendlyName = { prefs.name }, log = { ReceiverLog.add(it) })
        server = srv
        try {
            val port = srv.start(ip)
            http = srv
            val location = "http://${ip.hostAddress}:$port/desc.xml"
            val adv = SsdpAdvertiser(udn, { location }, { ReceiverLog.add(it) })
            adv.start(ip)
            ssdp = adv
            ReceiverRuntime.player = pl
            ReceiverHub.update { it.copy(running = true, name = prefs.name, address = "${ip.hostAddress}:$port", error = null) }
        } catch (e: IOException) {
            ReceiverHub.update { it.copy(running = false, error = "No se pudo abrir el receptor: ${e.message ?: "error de red"}") }
            shutdown(); return
        }
        scope.launch {
            while (isActive) {
                delay(1000)
                val s = http ?: break
                val a = ssdp
                ReceiverHub.update { it.copy(actions = s.actionsHandled, searches = a?.searchesAnswered ?: 0, lastClient = s.lastClient) }
                val st = ReceiverHub.status.value
                val text = if (st.hasMedia) "${st.title} · ${st.transport}" else "Listo para recibir video de otras apps · ${st.name}"
                getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(text))
            }
        }
    }

    private fun shutdown() {
        scope.cancel()
        runCatching { ssdp?.stop() }; ssdp = null
        runCatching { http?.stop() }; http = null
        player?.release(); player = null
        ReceiverRuntime.player = null
        runCatching { mcLock?.let { if (it.isHeld) it.release() } }; mcLock = null
        ReceiverHub.reset()
        booted = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (booted) {
            runCatching { ssdp?.stop() }; runCatching { http?.stop() }
            player?.release(); ReceiverRuntime.player = null
            runCatching { mcLock?.let { if (it.isHeld) it.release() } }
            ReceiverHub.reset()
        }
        super.onDestroy()
    }

    private fun notification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Receptor de video", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, if (ReceiverHub.status.value.hasMedia) ReceiverActivity::class.java else MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ReceiverService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("OpenTV · receptor")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Apagar receptor", stop)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL = "opentv_receiver"
        private const val NOTIF_ID = 4201
        const val ACTION_STOP = "com.opentv.app.receiver.STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, ReceiverService::class.java))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ReceiverService::class.java).setAction(ACTION_STOP))
        }
    }
}
