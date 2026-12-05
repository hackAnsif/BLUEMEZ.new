package com.example.bluemez.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.bluemez.bluetooth.BluetoothTransportState
import com.example.bluemez.bluetooth.DiscoveredBluetoothDevice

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
        topBar = {
            TopAppBar(
                title = { Text("Nearby Devices") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("discovery_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = onMakeDiscoverable,
                        modifier = Modifier.testTag("discovery_visible_btn")
                    ) {
                        Icon(Icons.Default.Visibility, contentDescription = "Make Discoverable")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = bluetoothState.statusMessage,
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (bluetoothState.isDiscovering) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        when {
                            !bluetoothState.scanPermissionGranted || !bluetoothState.connectPermissionGranted -> {
                                Button(onClick = onRequestPermissions, modifier = Modifier.fillMaxWidth()) {
                                    Text("Grant Bluetooth Permissions")
                                }
                            }
                            !bluetoothState.isEnabled -> {
                                Button(onClick = onEnableBluetooth, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Default.Bluetooth, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Turn On Bluetooth")
                                }
                            }
                            else -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = if (bluetoothState.isDiscovering) onStopScan else onStartScan,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("scan_toggle_button")
                                    ) {
                                        Icon(
                                            if (bluetoothState.isDiscovering) Icons.Default.Stop else Icons.Default.BluetoothSearching,
                                            contentDescription = null
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (bluetoothState.isDiscovering) "Stop Scan" else "Scan Devices")
                                    }
                                    FilledTonalButton(
                                        onClick = onMakeDiscoverable,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.Visibility, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Discoverable")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Discovered Nearby (${discoveredDevices.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (discoveredDevices.isEmpty()) {
                item {
                    Text(
                        text = if (bluetoothState.isDiscovering) {
                            "Scanning Bluetooth Classic devices in range..."
                        } else {
                            "Tap Scan Devices on this phone and Make Discoverable on the nearby BlueMez phone."
                        },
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
                    text = "Paired Bluetooth Devices (${bondedDevices.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            if (bondedDevices.isEmpty()) {
                item {
                    Text(
                        text = "No paired devices returned by Android BluetoothAdapter.",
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
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Bluetooth,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val rssiText = device.rssi?.let { " • Signal ${it} dBm" } ?: ""
                val bondText = if (device.isBonded) "Paired" else "Unpaired"
                Text(
                    text = "${device.address} • $bondText$rssiText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!device.isBonded) {
                OutlinedButton(onClick = onPair, enabled = !isConnecting) {
                    Text("Pair")
                }
            }
            Button(onClick = onConnect, enabled = !isConnecting) {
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
