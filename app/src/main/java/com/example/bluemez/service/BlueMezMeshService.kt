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
    private var observerJob: Job? = null
    private val failedAddressCooldownUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile
    private var urgentRecoveryRequested: Boolean = false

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
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            launch {
                container.meshRouter.activeSessions.collect { sessions ->
                    container.notifier.updateServiceNotification(
                        activePeers = sessions.size,
                        relayEnabled = container.meshRouter.config.relayEnabled
                    )
                }
            }
            launch {
                container.meshRouter.events.collect { event ->
                    if (event is com.example.bluemez.mesh.MeshEvent.RelayRecoveryNeeded) {
                        val failedAddr = container.database.peerDao().getPeer(event.failedNeighborId)?.bluetoothAddress
                        if (!failedAddr.isNullOrBlank()) {
                            // Short cooldown prevents hammering the exact link that just died
                            failedAddressCooldownUntil[failedAddr] = System.currentTimeMillis() + 18_000L
                        }
                        urgentRecoveryRequested = true
                        attemptAlternateRelayRecovery(container)
                    }
                }
            }
        }
    }

    private suspend fun attemptAlternateRelayRecovery(container: com.example.bluemez.BlueMezContainer) {
        val settings = container.settingsRepository.getCurrent()
        val btState = container.bluetoothTransport.state.value
        if (!btState.isEnabled || !btState.connectPermissionGranted) return

        val now = System.currentTimeMillis()
        val activeSessions = container.meshRouter.activeSessions.value
        val activeIds = activeSessions.map { it.peerId }.toSet()
        if (activeIds.size >= settings.maxConnections) return

        // Gather candidate addresses in priority order:
        // 1. Saved/known trusted friends or relay-enabled peers
        // 2. Other known BlueMez peers
        // 3. Recently discovered or bonded Bluetooth devices
        val knownPeers = container.database.peerDao().getAllPeers()
        val activeAddresses = knownPeers
            .filter { it.peerId in activeIds && !it.bluetoothAddress.isNullOrBlank() }
            .mapNotNull { it.bluetoothAddress }
            .toSet()

        val peerCandidates = knownPeers
            .filter { it.peerId !in activeIds && !it.bluetoothAddress.isNullOrBlank() }
            .sortedWith(
                compareByDescending<com.example.bluemez.data.PeerEntity> { it.isFriend }
                    .thenByDescending { it.relayEnabled }
                    .thenByDescending { it.lastConnectedAt }
            )
            .mapNotNull { it.bluetoothAddress }

        val discoveredCandidates = container.bluetoothTransport.discoveredDevices.value
            .sortedByDescending { it.rssi ?: Int.MIN_VALUE }
            .map { it.address }

        val bondedCandidates = container.bluetoothTransport.bondedDevices.value
            .map { it.address }

        val candidateAddresses = (peerCandidates + discoveredCandidates + bondedCandidates)
            .distinct()
            .filter { addr ->
                addr !in activeAddresses && now >= (failedAddressCooldownUntil[addr] ?: 0L)
            }
            .take(3)

        var connectedAny = false
        for (addr in candidateAddresses) {
            if (container.meshRouter.activeConnectionCount() >= settings.maxConnections) break
            val result = container.bluetoothTransport.connectToDevice(addr)
            if (result.isSuccess) {
                failedAddressCooldownUntil.remove(addr)
                connectedAny = true
                // Wait briefly for handshake & route discovery to complete before trying extras
                delay(1_200L)
                if (container.meshRouter.activeConnectionCount() >= 2) break
            } else {
                // Exponential-style short cooldown on unreachable device to save radio battery
                failedAddressCooldownUntil[addr] = System.currentTimeMillis() + 30_000L
            }
        }

        // If no alternate link connected and we still have capacity, trigger a fresh scan to find nearby relays
        if (!connectedAny && container.bluetoothTransport.hasScanPermission() && !btState.isDiscovering) {
            container.bluetoothTransport.startDiscovery()
        }
        if (connectedAny) {
            urgentRecoveryRequested = false
            container.meshRouter.flushQueuesForReachablePeers()
        }
    }

    private fun startBoundedAutoReconnect(container: com.example.bluemez.BlueMezContainer) {
        reconnectJob?.cancel()
        reconnectJob = serviceScope.launch {
            var backoffMs = 8_000L
            while (isActive) {
                val hasQueued = runCatching {
                    container.database.messageDao().getAllQueuedOutgoing().isNotEmpty() ||
                        container.database.relayQueueDao().getActiveRelayStorageBytes() > 0L
                }.getOrDefault(false)

                val waitMs = when {
                    urgentRecoveryRequested -> 5_000L
                    hasQueued -> backoffMs.coerceAtMost(30_000L)
                    else -> 45_000L
                }
                delay(waitMs)

                val settings = container.settingsRepository.getCurrent()
                val btState = container.bluetoothTransport.state.value
                if ((!settings.autoReconnect && !urgentRecoveryRequested && !hasQueued) ||
                    !btState.isEnabled ||
                    !btState.connectPermissionGranted
                ) {
                    continue
                }

                val before = container.meshRouter.activeConnectionCount()
                if (before >= settings.maxConnections) {
                    urgentRecoveryRequested = false
                    backoffMs = 8_000L
                    continue
                }

                // Clear expired cooldowns automatically
                val now = System.currentTimeMillis()
                failedAddressCooldownUntil.entries.removeIf { it.value <= now }

                attemptAlternateRelayRecovery(container)

                val after = container.meshRouter.activeConnectionCount()
                backoffMs = if (after > before) {
                    urgentRecoveryRequested = false
                    8_000L
                } else {
                    (backoffMs * 2L).coerceAtMost(60_000L)
                }
            }
        }
    }

    private fun stopMesh() {
        _isRunning.value = false
        reconnectJob?.cancel()
        observerJob?.cancel()
        urgentRecoveryRequested = false
        failedAddressCooldownUntil.clear()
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
