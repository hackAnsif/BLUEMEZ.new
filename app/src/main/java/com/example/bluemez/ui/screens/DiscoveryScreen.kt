package com.example.bluemez.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.bluemez.bluetooth.BluetoothTransportState
import com.example.bluemez.bluetooth.DiscoveredBluetoothDevice
import com.example.bluemez.ui.components.CircularLedRing
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.VerifiedEmerald

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoveryScreen(
    bluetoothState: BluetoothTransportState,
    discoveredDevices: List<DiscoveredBluetoothDevice>,
    bondedDevices: List<DiscoveredBluetoothDevice>,
    connectingAddress: String?,
    onBack: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnect: (String) -> Unit,
    onPair: (String) -> Unit,
    onMakeDiscoverable: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onRequestPermissions: () -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                windowInsets = TopAppBarDefaults.windowInsets,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                title = { Text("Nearby Devices") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("discovery_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .windowInsetsPadding(
                    WindowInsets.navigationBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                ),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularLedRing(
                            size = 96.dp,
                            ringWidth = 2.5.dp,
                            accentColor = if (bluetoothState.isDiscovering) CyanAccent else ElectricBlue,
                            secondaryAccent = VerifiedEmerald,
                            isActive = bluetoothState.isDiscovering,
                            coreColor = MaterialTheme.colorScheme.surfaceContainer,
                            onClick = if (bluetoothState.scanPermissionGranted && bluetoothState.connectPermissionGranted && bluetoothState.isEnabled) {
                                { if (bluetoothState.isDiscovering) onStopScan() else onStartScan() }
                            } else null
                        ) {
                            Icon(
                                imageVector = if (bluetoothState.isDiscovering) Icons.Default.Stop else Icons.Default.Radar,
                                contentDescription = if (bluetoothState.isDiscovering) "Stop scan" else "Scan nearby",
                                tint = if (bluetoothState.isDiscovering) CyanAccent else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Text(
                            text = bluetoothState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        when {
                            !bluetoothState.scanPermissionGranted || !bluetoothState.connectPermissionGranted -> {
                                Button(
                                    onClick = onRequestPermissions,
                                    shape = CircleShape,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Grant Bluetooth Permissions")
                                }
                            }
                            !bluetoothState.isEnabled -> {
                                Button(
                                    onClick = onEnableBluetooth,
                                    shape = CircleShape,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.Bluetooth, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Turn On Bluetooth")
                                }
                            }
                            else -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = if (bluetoothState.isDiscovering) onStopScan else onStartScan,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("scan_toggle_button")
                                    ) {
                                        Icon(
                                            if (bluetoothState.isDiscovering) Icons.Default.Stop else Icons.Default.Radar,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (bluetoothState.isDiscovering) "Stop" else "Scan")
                                    }
                                    FilledTonalButton(
                                        onClick = onMakeDiscoverable,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("discovery_visible_btn")
                                    ) {
                                        Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (bluetoothState.isDiscoverable) "Visible" else "Discoverable", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Nearby (${discoveredDevices.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (discoveredDevices.isEmpty()) {
                item {
                    Text(
                        text = if (bluetoothState.isDiscovering) "Scanning Bluetooth Classic devices..."
                        else "Tap Scan here and Discoverable on the nearby phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(discoveredDevices, key = { "disc_${it.address}" }) { device ->
                    BluetoothDeviceRow(
                        device = device,
                        isConnecting = connectingAddress == device.address,
                        onConnect = { onConnect(device.address) },
                        onPair = { onPair(device.address) }
                    )
                }
            }

            item {
                Text(
                    text = "Paired (${bondedDevices.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            if (bondedDevices.isEmpty()) {
                item {
                    Text(
                        text = "No paired devices found.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(bondedDevices, key = { "bond_${it.address}" }) { device ->
                    BluetoothDeviceRow(
                        device = device,
                        isConnecting = connectingAddress == device.address,
                        onConnect = { onConnect(device.address) },
                        onPair = { onPair(device.address) }
                    )
                }
            }
        }
    }
}

@Composable
private fun BluetoothDeviceRow(
    device: DiscoveredBluetoothDevice,
    isConnecting: Boolean,
    onConnect: () -> Unit,
    onPair: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularLedRing(
                size = 42.dp,
                ringWidth = 1.4.dp,
                accentColor = if (device.isBonded) VerifiedEmerald else CyanAccent,
                isActive = isConnecting,
                showSoftGlow = isConnecting,
                coreColor = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Icon(
                    imageVector = Icons.Default.Bluetooth,
                    contentDescription = null,
                    tint = if (device.isBonded) VerifiedEmerald else CyanAccent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val rssiText = device.rssi?.let { " • ${it} dBm" } ?: ""
                val bondText = if (device.isBonded) "Paired" else "Unpaired"
                Text(
                    text = "$bondText$rssiText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!device.isBonded) {
                OutlinedButton(
                    onClick = onPair,
                    enabled = !isConnecting,
                    shape = CircleShape
                ) {
                    Text("Pair")
                }
            }
            Button(
                onClick = onConnect,
                enabled = !isConnecting,
                shape = CircleShape
            ) {
                if (isConnecting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Connect")
                }
            }
        }
    }
}
