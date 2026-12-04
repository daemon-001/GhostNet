package com.daemon.ghostnet.bridge

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import com.daemon.ghostnet.MainActivity
import com.daemon.ghostnet.R
import com.daemon.ghostnet.core.GhostNetEngine
import com.daemon.ghostnet.core.mesh.ActivityAlert
import com.daemon.ghostnet.core.mesh.ActivityAlerts
import com.daemon.ghostnet.core.mesh.AlertKind
import com.daemon.ghostnet.core.mesh.AlertLimiter
import com.daemon.ghostnet.core.mesh.MeshSnapshot
import kotlinx.coroutines.launch

/**
 * Posts Android notifications for connection requests, private messages and nearby broadcasts
 * while no GhostNet screen is visible. While the app is open the UI shows its own popup instead.
 * Private message text is never put in a notification, and the lock screen shows a generic title.
 */
class AlertNotifier(private val context: Context, private val engine: GhostNetEngine) {
    private val limiter = AlertLimiter(max = 6, windowMs = 60_000, clock = SystemClock::elapsedRealtime)
    private var started = false

    fun start() {
        if (started) return
        started = true
        engine.scope.launch {
            var previous: MeshSnapshot? = null
            engine.mesh.state.collect { current ->
                val alerts = ActivityAlerts.plan(previous, current)
                previous = current
                // Open GhostNet shows content on screen already, so only alerts for other screens
                // (or any alert while GhostNet is in the background) become notifications.
                alerts.filterNot { engine.foreground && it.target == engine.viewing }.forEach(::post)
            }
        }
    }

    private fun post(alert: ActivityAlert) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        if (!limiter.allow()) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Requests, messages and broadcasts", NotificationManager.IMPORTANCE_DEFAULT))
        val target = if (alert.kind == AlertKind.BROADCAST) "broadcast" else "messages"
        val open = PendingIntent.getActivity(
            context, alert.id.hashCode(),
            Intent(Intent.ACTION_VIEW, Uri.parse("ghostnet://$target"), context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val generic = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ghostnet_icon)
            .setContentTitle("GhostNet").setContentText("New activity nearby").build()
        val notification = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ghostnet_icon)
            .setContentTitle(alert.title).setContentText(alert.text)
            .setStyle(Notification.BigTextStyle().bigText(alert.text))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(generic)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(open).setAutoCancel(true).build()
        manager.notify(alert.id.hashCode(), notification)
    }

    private companion object {
        const val CHANNEL = "ghostnet_alerts"
    }
}
