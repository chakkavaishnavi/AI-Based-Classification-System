package com.mini.gallerycleaner

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

object Notifier {
    private const val CHANNEL_ID = "pixsweep_cleanup"
    private const val NOTIFICATION_ID = 1001

    private fun ensureChannel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID, "Cleanup suggestions", NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "Tells you when photos are ready to review for deletion" }
        nm.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission")
    fun notifyResults(context: Context, count: Int, bytes: Long) {
        val c = context.applicationContext
        if (count <= 0) return
        if (!Prefs.notifications(c)) return
        if (!PermissionHelper.hasNotificationPermission(c)) return
        ensureChannel(c)

        val intent = Intent(c, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            c, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = "Review them to free about ${Format.bytes(bytes)}. " +
            "Nothing is deleted until you confirm."
        val n = NotificationCompat.Builder(c, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sweep)
            .setContentTitle("$count photos ready to review")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(c).notify(NOTIFICATION_ID, n)
    }
}
