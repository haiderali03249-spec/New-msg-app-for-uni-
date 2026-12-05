package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.prefs.AppSettings
import com.example.data.prefs.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MeshNotificationHelper(
    private val context: Context,
    private val settingsRepository: SettingsRepository
) {
    companion object {
        const val CHANNEL_MESSAGES = "campus_mesh_messages"
        const val CHANNEL_EMERGENCY = "campus_mesh_emergency"
        const val CHANNEL_PAIRING = "campus_mesh_pairing"
        const val CHANNEL_RELAY_SERVICE = "campus_mesh_relay"
        const val EXTRA_NAVIGATE_CONTACT_ID = "navigate_contact_id"
        const val EXTRA_OPEN_EMERGENCY = "open_emergency"
        const val EXTRA_OPEN_CONTACTS = "open_contacts"
        const val RELAY_NOTIFICATION_ID = 1001
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val messagesChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            "Mesh Messages",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Encrypted offline peer-to-peer chat notifications"
            enableVibration(true)
        }

        val emergencyChannel = NotificationChannel(
            CHANNEL_EMERGENCY,
            "Campus Emergency Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "High-priority campus emergency messages and broadcasts"
            enableVibration(true)
        }

        val pairingChannel = NotificationChannel(
            CHANNEL_PAIRING,
            "Pairing Requests",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Nearby contact and QR pairing notifications"
        }

        val relayChannel = NotificationChannel(
            CHANNEL_RELAY_SERVICE,
            "Background Mesh Relay",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent status for multi-hop offline message relaying"
            setShowBadge(false)
        }

        manager.createNotificationChannels(
            listOf(messagesChannel, emergencyChannel, pairingChannel, relayChannel)
        )
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun showNewMessageNotification(
        contactId: String,
        senderName: String,
        preview: String,
        unreadCount: Int,
        isEmergency: Boolean
    ) {
        if (!hasNotificationPermission()) return
        scope.launch {
            val settings: AppSettings = settingsRepository.settingsFlow.first()
            if (settings.quietMode && !isEmergency) return@launch

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (contactId == "EMERGENCY_BROADCAST") {
                    putExtra(EXTRA_OPEN_EMERGENCY, true)
                } else {
                    putExtra(EXTRA_NAVIGATE_CONTACT_ID, contactId)
                }
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                contactId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val contentText = if (settings.showMessagePreviews) {
                preview
            } else {
                "New encrypted mesh message"
            }

            val builder = NotificationCompat.Builder(
                context,
                if (isEmergency) CHANNEL_EMERGENCY else CHANNEL_MESSAGES
            )
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(senderName)
                .setContentText(contentText)
                .setNumber(unreadCount.coerceAtLeast(1))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(
                    if (isEmergency) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH
                )

            if (settings.soundEnabled && !settings.quietMode) {
                builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            } else {
                builder.setSilent(true)
            }

            if (settings.vibrationEnabled && !settings.quietMode) {
                builder.setVibrate(longArrayOf(0, 180, 100, 180))
            }

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                try {
                    NotificationManagerCompat.from(context).notify(contactId.hashCode(), builder.build())
                } catch (_: SecurityException) {
                }
            }
        }
    }

    fun showPairingNotification(senderName: String) {
        if (!hasNotificationPermission()) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_CONTACTS, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            "pairing".hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_PAIRING)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Pairing Request")
            .setContentText("$senderName wants to connect on Campus Mesh")
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            try {
                NotificationManagerCompat.from(context).notify(senderName.hashCode() + 500, notification)
            } catch (_: SecurityException) {
            }
        }
    }
}
