package com.example.bluemez.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

class BlueMezNotifier(private val context: Context) {

    companion object {
        const val CHANNEL_MESH_SERVICE = "bluemez_mesh_service"
        const val CHANNEL_MESSAGES = "bluemez_messages"
        const val SERVICE_NOTIFICATION_ID = 1001
    }

    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                CHANNEL_MESH_SERVICE,
                context.getString(R.string.service_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.service_notification_channel_desc)
                setShowBadge(false)
            }

            val messageChannel = NotificationChannel(
                CHANNEL_MESSAGES,
                context.getString(R.string.message_notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.message_notification_channel_desc)
            }

            manager.createNotificationChannel(serviceChannel)
            manager.createNotificationChannel(messageChannel)
        }
    }

    fun buildServiceNotification(activePeers: Int, relayEnabled: Boolean): Notification {
        ensureChannels()
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val relayLabel = if (relayEnabled) "Relay Active" else "Relay Paused"
        return NotificationCompat.Builder(context, CHANNEL_MESH_SERVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("BlueMez Mesh Node")
            .setContentText("$activePeers direct link(s) • $relayLabel")
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    fun updateServiceNotification(activePeers: Int, relayEnabled: Boolean) {
        if (hasPostNotificationPermission()) {
            manager.notify(SERVICE_NOTIFICATION_ID, buildServiceNotification(activePeers, relayEnabled))
        }
    }

    fun notifyIncomingMessage(senderName: String, preview: String, notificationsEnabled: Boolean) {
        if (!notificationsEnabled || !hasPostNotificationPermission()) return
        ensureChannels()
        val pendingIntent = PendingIntent.getActivity(
            context,
            senderName.hashCode(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(senderName)
            .setContentText(preview)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        manager.notify(senderName.hashCode(), notification)
    }

    private fun hasPostNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
