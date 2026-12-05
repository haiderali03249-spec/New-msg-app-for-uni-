package com.example.mesh

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.CampusMeshApp
import com.example.MainActivity
import com.example.R
import com.example.notifications.MeshNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MeshRelayForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.campusmesh.app.action.START_RELAY"
        const val ACTION_STOP = "com.campusmesh.app.action.STOP_RELAY"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, MeshRelayForegroundService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, MeshRelayForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var statusJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            _isRunning.value = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val app = application as CampusMeshApp
        app.container.notificationHelper.createChannels()
        startForeground(
            MeshNotificationHelper.RELAY_NOTIFICATION_ID,
            buildStatusNotification("Initializing mesh relay...", 0, 0)
        )
        _isRunning.value = true

        statusJob?.cancel()
        statusJob = serviceScope.launch {
            combine(
                app.container.settingsRepository.settingsFlow,
                app.container.meshRouter.nearbyPeers,
                app.container.database.relayDao().observePendingRelayCount()
            ) { settings, peers, pendingCount ->
                Triple(settings, peers.count { it.connectionState == PeerConnectionState.CONNECTED }, pendingCount)
            }.collect { (settings, connectedCount, pendingCount) ->
                if (!settings.relayEnabled && !settings.discoveryEnabled) {
                    _isRunning.value = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    val statusText = buildString {
                        append(if (settings.relayEnabled) "Relay ON" else "Relay OFF")
                        append(" • ")
                        append(if (settings.batterySaverMode) "Battery Saver" else "Balanced")
                    }
                    val notification = buildStatusNotification(statusText, connectedCount, pendingCount)
                    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
                    manager.notify(MeshNotificationHelper.RELAY_NOTIFICATION_ID, notification)
                }
            }
        }

        serviceScope.launch {
            app.container.meshRouter.processPendingRelayQueue()
        }

        return START_STICKY
    }

    private fun buildStatusNotification(
        statusText: String,
        connectedPeers: Int,
        queuedPackets: Int
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, MeshNotificationHelper.CHANNEL_RELAY_SERVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Campus Mesh Active")
            .setContentText("$statusText • $connectedPeers connected • $queuedPackets queued")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .build()
    }

    override fun onDestroy() {
        _isRunning.value = false
        serviceScope.cancel()
        super.onDestroy()
    }
}
