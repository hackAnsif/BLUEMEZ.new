package com.example.bluemez.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.bluemez.transport.PeerLink
import com.example.bluemez.transport.StreamPeerLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID

data class DiscoveredBluetoothDevice(
    val address: String,
    val name: String,
    val isBonded: Boolean,
    val rssi: Int? = null,
    val lastSeenAt: Long = System.currentTimeMillis()
)

data class BluetoothTransportState(
    val isSupported: Boolean = false,
    val isEnabled: Boolean = false,
    val isDiscovering: Boolean = false,
    val isServerListening: Boolean = false,
    val isDiscoverable: Boolean = false,
    val scanPermissionGranted: Boolean = false,
    val connectPermissionGranted: Boolean = false,
    val advertisePermissionGranted: Boolean = false,
    val notificationPermissionGranted: Boolean = true,
    val statusMessage: String = "Bluetooth idle"
)

sealed interface TransportEvent {
    data class LinkEstablished(val link: PeerLink) : TransportEvent
    data class Error(val message: String) : TransportEvent
}

/**
 * Native Android Bluetooth Classic RFCOMM Transport Manager.
 *
 * Manages:
 * - Adapter capability & permission state across Android <= 11 and Android 12+
 * - Single managed RFCOMM server socket accepting multiple simultaneous client connections
 * - Outgoing RFCOMM client socket connections with discovery cancellation and timeout
 * - Real device discovery and bonded device enumeration (zero simulated devices)
 */
class BluetoothTransportManager(
    private val context: Context
) {
    companion object {
        val BLUEMEZ_SERVICE_UUID: UUID = UUID.fromString("8d4b7c20-3f9e-4b88-9b71-3e5f8a220101")
        const val BLUEMEZ_SERVICE_NAME = "BlueMezMeshV1"
        private const val CONNECT_TIMEOUT_MS = 12_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val _state = MutableStateFlow(BluetoothTransportState())
    val state: StateFlow<BluetoothTransportState> = _state.asStateFlow()

    private val _discoveredDevices = MutableStateFlow<List<DiscoveredBluetoothDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<DiscoveredBluetoothDevice>> = _discoveredDevices.asStateFlow()

    private val _bondedDevices = MutableStateFlow<List<DiscoveredBluetoothDevice>>(emptyList())
    val bondedDevices: StateFlow<List<DiscoveredBluetoothDevice>> = _bondedDevices.asStateFlow()

    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<TransportEvent> = _events.asSharedFlow()

    @Volatile
    private var serverSocket: BluetoothServerSocket? = null
    private var acceptJob: Job? = null
    private var receiverRegistered = false

    @Volatile
    private var maxConnectionsAllowed: Int = 4
    private var activeConnectionCountProvider: () -> Int = { 0 }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    val enabled = btState == BluetoothAdapter.STATE_ON
                    refreshState()
                    if (!enabled) {
                        stopServer()
                        _state.value = _state.value.copy(
                            isEnabled = false,
                            isDiscovering = false,
                            isServerListening = false,
                            statusMessage = "Bluetooth was turned off"
                        )
                    }
                }
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                    _state.value = _state.value.copy(
                        isDiscovering = true,
                        statusMessage = "Scanning for nearby Bluetooth devices..."
                    )
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    _state.value = _state.value.copy(
                        isDiscovering = false,
                        statusMessage = "Discovery scan finished (${_discoveredDevices.value.size} found)"
                    )
                }
                BluetoothAdapter.ACTION_SCAN_MODE_CHANGED -> {
                    val scanMode = intent.getIntExtra(
                        BluetoothAdapter.EXTRA_SCAN_MODE,
                        BluetoothAdapter.SCAN_MODE_NONE
                    )
                    _state.value = _state.value.copy(
                        isDiscoverable = scanMode == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE
                    )
                }
                BluetoothDevice.ACTION_FOUND -> {
                    val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    if (device != null && hasConnectPermission()) {
                        val rssi = if (intent.hasExtra(BluetoothDevice.EXTRA_RSSI)) {
                            intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt()
                        } else null
                        val entry = DiscoveredBluetoothDevice(
                            address = device.address,
                            name = device.name?.takeIf { it.isNotBlank() } ?: "Bluetooth Device (${device.address.takeLast(5)})",
                            isBonded = device.bondState == BluetoothDevice.BOND_BONDED,
                            rssi = rssi,
                            lastSeenAt = System.currentTimeMillis()
                        )
                        val current = _discoveredDevices.value.toMutableList()
                        val idx = current.indexOfFirst { it.address == entry.address }
                        if (idx >= 0) current[idx] = entry else current.add(0, entry)
                        _discoveredDevices.value = current
                    }
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    refreshBondedDevices()
                }
            }
        }
    }

    fun setConnectionCapacityPolicy(maxConnections: Int, activeCountProvider: () -> Int) {
        this.maxConnectionsAllowed = maxConnections.coerceIn(1, 7)
        this.activeConnectionCountProvider = activeCountProvider
    }

    fun registerReceivers() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothAdapter.ACTION_SCAN_MODE_CHANGED)
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            context,
            bluetoothReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        receiverRegistered = true
        refreshState()
    }

    fun unregisterReceivers() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(bluetoothReceiver) }
        receiverRegistered = false
    }

    fun requiredRuntimePermissions(): Array<String> {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms += Manifest.permission.BLUETOOTH_SCAN
            perms += Manifest.permission.BLUETOOTH_CONNECT
            perms += Manifest.permission.BLUETOOTH_ADVERTISE
        } else {
            perms += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += Manifest.permission.POST_NOTIFICATIONS
        }
        return perms.toTypedArray()
    }

    fun hasScanPermission(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        isGranted(Manifest.permission.BLUETOOTH_SCAN)
    } else {
        isGranted(Manifest.permission.ACCESS_FINE_LOCATION) || isGranted(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    fun hasConnectPermission(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        isGranted(Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        true
    }

    fun hasAdvertisePermission(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        isGranted(Manifest.permission.BLUETOOTH_ADVERTISE)
    } else {
        true
    }

    fun hasNotificationPermission(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        isGranted(Manifest.permission.POST_NOTIFICATIONS)
    } else {
        true
    }

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun refreshState() {
        val supported = adapter != null
        val enabled = adapter?.isEnabled == true
        val scanOk = hasScanPermission()
        val connectOk = hasConnectPermission()
        val advOk = hasAdvertisePermission()
        val notifOk = hasNotificationPermission()
        val discovering = if (supported && enabled && scanOk) {
            runCatching { adapter?.isDiscovering == true }.getOrDefault(false)
        } else false
        val discoverable = if (supported && enabled && connectOk) {
            runCatching {
                adapter?.scanMode == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE
            }.getOrDefault(false)
        } else false

        val status = when {
            !supported -> "Bluetooth hardware unavailable on this device"
            !scanOk || !connectOk -> "Nearby Devices permission required"
            !enabled -> "Bluetooth is turned off"
            _state.value.isServerListening -> "Mesh RFCOMM listener active"
            else -> "Bluetooth ready"
        }

        _state.value = _state.value.copy(
            isSupported = supported,
            isEnabled = enabled,
            isDiscovering = discovering,
            isDiscoverable = discoverable,
            scanPermissionGranted = scanOk,
            connectPermissionGranted = connectOk,
            advertisePermissionGranted = advOk,
            notificationPermissionGranted = notifOk,
            statusMessage = status
        )
        refreshBondedDevices()
    }

    @SuppressLint("MissingPermission")
    fun refreshBondedDevices() {
        val btAdapter = adapter
        if (btAdapter == null || !btAdapter.isEnabled || !hasConnectPermission()) {
            _bondedDevices.value = emptyList()
            return
        }
        val bonded = runCatching {
            btAdapter.bondedDevices.orEmpty().map { device ->
                DiscoveredBluetoothDevice(
                    address = device.address,
                    name = device.name?.takeIf { it.isNotBlank() } ?: device.address,
                    isBonded = true
                )
            }.sortedBy { it.name.lowercase() }
        }.getOrDefault(emptyList())
        _bondedDevices.value = bonded
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(): Boolean {
        refreshState()
        if (adapter == null || !adapter.isEnabled) {
            _events.tryEmit(TransportEvent.Error("Enable Bluetooth before scanning"))
            return false
        }
        if (!hasScanPermission() || !hasConnectPermission()) {
            _events.tryEmit(TransportEvent.Error("Grant Nearby Devices permissions to scan"))
            return false
        }
        return try {
            if (adapter.isDiscovering) adapter.cancelDiscovery()
            _discoveredDevices.value = emptyList()
            val started = adapter.startDiscovery()
            if (!started) {
                _events.tryEmit(TransportEvent.Error("Android rejected Bluetooth discovery start"))
            }
            started
        } catch (e: SecurityException) {
            _events.tryEmit(TransportEvent.Error("Bluetooth scan permission denied: ${e.message}"))
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        val btAdapter = adapter ?: return
        if (!hasScanPermission()) return
        runCatching {
            if (btAdapter.isDiscovering) btAdapter.cancelDiscovery()
        }
        _state.value = _state.value.copy(isDiscovering = false)
    }

    @SuppressLint("MissingPermission")
    fun startServer(): Boolean {
        refreshState()
        if (adapter == null || !adapter.isEnabled) {
            _events.tryEmit(TransportEvent.Error("Cannot start RFCOMM server while Bluetooth is off"))
            return false
        }
        if (!hasConnectPermission()) {
            _events.tryEmit(TransportEvent.Error("Missing BLUETOOTH_CONNECT permission"))
            return false
        }
        if (acceptJob?.isActive == true) return true

        return try {
            val srv = adapter.listenUsingRfcommWithServiceRecord(BLUEMEZ_SERVICE_NAME, BLUEMEZ_SERVICE_UUID)
            serverSocket = srv
            _state.value = _state.value.copy(
                isServerListening = true,
                statusMessage = "Listening for incoming BlueMez peers"
            )
            acceptJob = scope.launch {
                while (isActive) {
                    val socket: BluetoothSocket? = try {
                        srv.accept()
                    } catch (_: IOException) {
                        null
                    }
                    if (socket == null) break

                    val currentCount = activeConnectionCountProvider()
                    if (currentCount >= maxConnectionsAllowed) {
                        runCatching { socket.close() }
                        _events.tryEmit(
                            TransportEvent.Error(
                                "Rejected incoming peer: active connection limit ($currentCount/$maxConnectionsAllowed) reached"
                            )
                        )
                        continue
                    }

                    val remoteDevice = socket.remoteDevice
                    val link = StreamPeerLink(
                        remoteAddress = remoteDevice?.address,
                        remoteDeviceName = runCatching { remoteDevice?.name }.getOrNull()
                            ?.takeIf { it.isNotBlank() } ?: (remoteDevice?.address ?: "Peer"),
                        isOutgoing = false,
                        inputStream = socket.inputStream,
                        outputStream = socket.outputStream,
                        closeableResource = socket
                    )
                    _events.emit(TransportEvent.LinkEstablished(link))
                }
                _state.value = _state.value.copy(isServerListening = false)
            }
            true
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                isServerListening = false,
                statusMessage = "RFCOMM listener failed: ${e.message}"
            )
            _events.tryEmit(TransportEvent.Error("Failed to start RFCOMM server: ${e.message}"))
            false
        }
    }

    fun stopServer() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = _state.value.copy(isServerListening = false)
    }

    @SuppressLint("MissingPermission")
    suspend fun connectToDevice(address: String): Result<PeerLink> = withContext(Dispatchers.IO) {
        val btAdapter = adapter
        if (btAdapter == null || !btAdapter.isEnabled) {
            return@withContext Result.failure(IllegalStateException("Bluetooth is disabled"))
        }
        if (!hasConnectPermission()) {
            return@withContext Result.failure(SecurityException("BLUETOOTH_CONNECT permission denied"))
        }
        val activeCount = activeConnectionCountProvider()
        if (activeCount >= maxConnectionsAllowed) {
            return@withContext Result.failure(
                IllegalStateException(
                    "Connection limit reached ($activeCount/$maxConnectionsAllowed). Disconnect a peer or raise the hardware limit in Settings."
                )
            )
        }

        // Cancel active discovery before RFCOMM connect per Android Bluetooth best practices
        if (hasScanPermission()) {
            runCatching { if (btAdapter.isDiscovering) btAdapter.cancelDiscovery() }
        }

        val device = runCatching { btAdapter.getRemoteDevice(address) }.getOrElse {
            return@withContext Result.failure(IllegalArgumentException("Invalid Bluetooth address: $address"))
        }

        var socket: BluetoothSocket? = null
        try {
            socket = device.createRfcommSocketToServiceRecord(BLUEMEZ_SERVICE_UUID)
            val connected = withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
                socket.connect()
                true
            } ?: false

            if (!connected) {
                runCatching { socket.close() }
                return@withContext Result.failure(
                    IOException("Connection timed out after ${CONNECT_TIMEOUT_MS / 1000}s")
                )
            }

            val link = StreamPeerLink(
                remoteAddress = device.address,
                remoteDeviceName = runCatching { device.name }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: device.address,
                isOutgoing = true,
                inputStream = socket.inputStream,
                outputStream = socket.outputStream,
                closeableResource = socket
            )
            _events.emit(TransportEvent.LinkEstablished(link))
            Result.success(link)
        } catch (e: CancellationException) {
            runCatching { socket?.close() }
            throw e
        } catch (e: Exception) {
            runCatching { socket?.close() }
            Result.failure(IOException("Could not connect to ${device.address}: ${e.message}", e))
        }
    }

    @SuppressLint("MissingPermission")
    fun pairDevice(address: String): Boolean {
        val btAdapter = adapter ?: return false
        if (!hasConnectPermission()) return false
        return runCatching {
            val device = btAdapter.getRemoteDevice(address)
            device.createBond()
        }.getOrDefault(false)
    }

    fun buildDiscoverableIntent(durationSeconds: Int = 180): Intent {
        return Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, durationSeconds.coerceIn(30, 300))
        }
    }

    fun buildEnableBluetoothIntent(): Intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
}
