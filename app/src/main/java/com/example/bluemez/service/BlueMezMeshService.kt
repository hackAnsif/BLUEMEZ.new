package com.example.bluemez.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.bluemez.BlueMezApplication
import com.example.bluemez.notifications.BlueMezNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class BlueMezMeshService : Service() {

    companion object {
        const val ACTION_START = "com.example.bluemez.action.START_MESH"
        const val ACTION_STOP = "com.example.bluemez.action.STOP_MESH"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, BlueMezMeshService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, BlueMezMeshService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var reconnectJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMesh()
            stopSelf()
            return START_NOT_STICKY
        }

        val container = (application as BlueMezApplication).container
        val notification = container.notifier.buildServiceNotification(
            activePeers = container.meshRouter.activeConnectionCount(),
            relayEnabled = container.meshRouter.config.relayEnabled
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                BlueMezNotifier.SERVICE_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(BlueMezNotifier.SERVICE_NOTIFICATION_ID, notification)
        }

        _isRunning.value = true
        container.bluetoothTransport.registerReceivers()
        container.bluetoothTransport.startServer()
        container.meshRouter.startMaintenanceLoop()

        startObservers(container)
        startBoundedAutoReconnect(container)
        return START_STICKY
    }

    private fun startObservers(container: com.example.bluemez.BlueMezContainer) {
        serviceScope.launch {
            container.meshRouter.activeSessions.collect { sessions ->
                container.notifier.updateServiceNotification(
                    activePeers = sessions.size,
                    relayEnabled = container.meshRouter.config.relayEnabled
                )
            }
        }
    }

    private fun startBoundedAutoReconnect(container: com.example.bluemez.BlueMezContainer) {
        reconnectJob?.cancel()
        reconnectJob = serviceScope.launch {
            while (isActive) {
                delay(45_000L)
                val settings = container.settingsRepository.getCurrent()
                val btState = container.bluetoothTransport.state.value
                if (!settings.autoReconnect || !btState.isEnabled || !btState.connectPermissionGranted) {
                    continue
                }
                val activeIds = container.meshRouter.activeSessions.value.map { it.peerId }.toSet()
                if (activeIds.size >= settings.maxConnections) continue

                val friends = container.database.peerDao().getAllPeers()
                    .filter { it.isFriend && it.peerId !in activeIds && !it.bluetoothAddress.isNullOrBlank() }
                    .take(2)

                for (friend in friends) {
                    val addr = friend.bluetoothAddress ?: continue
                    if (container.meshRouter.activeConnectionCount() >= settings.maxConnections) break
                    container.bluetoothTransport.connectToDevice(addr)
                }
            }
        }
    }

    private fun stopMesh() {
        _isRunning.value = false
        reconnectJob?.cancel()
        val container = (application as BlueMezApplication).container
        container.bluetoothTransport.stopDiscovery()
        container.bluetoothTransport.stopServer()
        container.meshRouter.stopAll()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onDestroy() {
        stopMesh()
        serviceScope.cancel()
        super.onDestroy()
    }
}
