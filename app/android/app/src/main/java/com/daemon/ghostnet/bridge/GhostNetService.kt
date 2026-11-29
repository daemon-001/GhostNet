package com.daemon.ghostnet.bridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.daemon.ghostnet.MainActivity
import com.daemon.ghostnet.R
import kotlinx.coroutines.launch

/** Started only after the user explicitly enables background nearby operation. */
class GhostNetService : Service() {
    private var stopNetwork = true
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        EngineHolder.get(this).backgroundActive = false
        if (intent?.action == STOP_KEEP) { stopNetwork = false; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        if (intent?.action == STOP_ALL) {
            val engine = EngineHolder.get(this)
            engine.scope.launch {
                val settings = engine.mesh.state.value
                engine.mesh.configure(settings.relayEnabled, settings.emergencyMuted, false)
                engine.stopNetwork()
            }
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Nearby network", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, GhostNetService::class.java).setAction(STOP_ALL), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ghostnet_icon)
            .setContentTitle("GhostNet background mode")
            .setContentText("Nearby connections may stay active. Tap to open GhostNet.")
            .setContentIntent(open).setOngoing(true).addAction(Notification.Action.Builder(null, "Stop network", stop).build()).build()
        startForeground(7410, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        EngineHolder.get(this).backgroundActive = true
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        EngineHolder.get(this).backgroundActive = false
        if (stopNetwork) { val engine = EngineHolder.get(this); engine.scope.launch { engine.stopNetwork() } }
        super.onDestroy()
    }
    companion object {
        const val CHANNEL = "ghostnet_nearby"
        const val STOP_ALL = "com.daemon.ghostnet.STOP_NETWORK"
        const val STOP_KEEP = "com.daemon.ghostnet.STOP_FOREGROUND_ONLY"
    }
}
