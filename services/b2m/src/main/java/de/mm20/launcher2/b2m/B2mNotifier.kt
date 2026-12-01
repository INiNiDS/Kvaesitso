package de.mm20.launcher2.b2m

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat

class B2mNotifier(private val context: Context) {

    private val manager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val events = NotificationChannel(
            CHANNEL_EVENTS,
            "B2M updates",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "New mail, issues, calendar and B2M events"
        }
        val alerts = NotificationChannel(
            CHANNEL_ALERTS,
            "B2M blocker",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Day lock status, emergencies and launcher updates"
        }
        manager.createNotificationChannels(listOf(events, alerts))
    }

    fun notifyEvents(config: B2mConfig, events: List<B2mNotificationEvent>) {
        if (!canNotify() || events.isEmpty()) return
        ensureChannels()
        for (event in events.take(MAX_EVENTS_PER_SYNC)) {
            val url = B2mWebActivity.urlFor(config, event.href)
            val intent = B2mWebActivity.intent(context, url)
            val pending = PendingIntent.getActivity(
                context,
                event.id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val body = event.body.ifBlank { event.source.ifBlank { "B2M" } }
            val notification = Notification.Builder(context, CHANNEL_EVENTS)
                .setSmallIcon(R.drawable.ic_b2m_notification)
                .setContentTitle(event.title.ifBlank { "B2M" })
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .build()
            manager.notify(EVENT_BASE_ID + (event.id and 0x0FFFFFFF), notification)
        }
    }

    fun notifyLocked(config: B2mConfig, locked: Boolean, frozenCount: Int) {
        if (!canNotify()) return
        ensureChannels()
        val title = if (locked) "B2M: focus lock is on" else "B2M: focus lock is off"
        val body = if (locked) {
            if (frozenCount > 0) {
                "$frozenCount procrastination app(s) are frozen until today's plan is complete."
            } else {
                "Your day is not complete. Select apps in B2M settings to freeze them."
            }
        } else {
            "The day is complete. Procrastination apps are available again."
        }
        val builder = Notification.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_b2m_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    1001,
                    B2mWebActivity.intent(context, B2mWebActivity.urlFor(config, null)),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .setAutoCancel(true)
        if (locked) {
            val emergencyIntent = Intent(context, B2mEmergencyUnlockReceiver::class.java)
            val emergency = PendingIntent.getBroadcast(
                context,
                1002,
                emergencyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_b2m_notification),
                    "Emergency unlock",
                    emergency,
                ).build()
            )
        }
        manager.notify(LOCK_NOTIFICATION_ID, builder.build())
    }

    fun notifyUpdate(config: B2mConfig, tag: String, url: String) {
        if (!canNotify()) return
        ensureChannels()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        val pending = PendingIntent.getActivity(
            context,
            1101,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_b2m_notification)
            .setContentTitle("B2M Launcher update")
            .setContentText("$tag is available on GitHub")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        manager.notify(UPDATE_NOTIFICATION_ID, notification)
    }

    fun notifyEmergencyUnlocked() {
        if (!canNotify()) return
        ensureChannels()
        val notification = Notification.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_b2m_notification)
            .setContentTitle("B2M emergency unlock")
            .setContentText("Frozen apps were released. Locking resumes in 4 hours.")
            .setAutoCancel(true)
            .build()
        manager.notify(EMERGENCY_NOTIFICATION_ID, notification)
    }

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        const val CHANNEL_EVENTS = "b2m_events"
        const val CHANNEL_ALERTS = "b2m_alerts"

        private const val EVENT_BASE_ID = 20_000
        private const val LOCK_NOTIFICATION_ID = 19_001
        private const val EMERGENCY_NOTIFICATION_ID = 19_002
        private const val UPDATE_NOTIFICATION_ID = 19_003
        private const val MAX_EVENTS_PER_SYNC = 5
    }
}
