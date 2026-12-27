package io.github.lwnz71.reinschrift.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.lwnz71.reinschrift.R
import io.github.lwnz71.reinschrift.ui.MainActivity

/** Meldet eine neue Version; Antippen öffnet die App, dort steht der Knopf zum Installieren. */
object UpdateNotification {
    private const val CHANNEL = "updates"
    private const val ID = 1

    fun allowed(context: Context) = manager(context).areNotificationsEnabled()

    fun show(context: Context, release: Release) {
        manager(context).createNotificationChannel(
            NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        manager(context).notify(
            ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle("Reinschrift ${release.version} ist da")
                .setContentText("Tippen, um das Update zu installieren.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)
}
