package com.showtracker.app.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.showtracker.app.R
import com.showtracker.app.data.Episode
import com.showtracker.app.data.Store
import com.showtracker.app.data.TrackedShow

object Notifier {
    const val CHANNEL_NEW = "new_episodes"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_NEW, "New episodes", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Alerts when a new episode of a show you track comes out"
            }
        )
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun newEpisode(context: Context, show: TrackedShow, ep: Episode, serviceName: String) {
        if (!canNotify(context)) return
        val service = Store.get(context).service(show.serviceId)
        // Tapping the notification opens the show on its streaming service.
        val open = Intent(Intent.ACTION_VIEW, Uri.parse(service.urlFor(show.name)))
        val pi = PendingIntent.getActivity(
            context, show.id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = "New episode: ${show.name}"
        val text = buildString {
            append(ep.code)
            if (!ep.name.isNullOrBlank()) append(" · ").append(ep.name)
            append(" is out on ").append(serviceName)
        }
        val n = NotificationCompat.Builder(context, CHANNEL_NEW)
            .setSmallIcon(R.drawable.ic_stat_tv)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ep.id, n)
        } catch (_: SecurityException) {
        }
    }
}
