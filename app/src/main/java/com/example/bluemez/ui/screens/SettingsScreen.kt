package com.example.bluemez.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.bluemez.bluetooth.BluetoothTransportState
import com.example.bluemez.data.BlueMezSettings
import com.example.bluemez.data.LanguagePreference
import com.example.ui.theme.ThemePreference
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    localPeerId: String,
    localFingerprint: String,
    settings: BlueMezSettings,
    bluetoothState: BluetoothTransportState,
    relayStorageUsedBytes: Long,
    mediaStorageUsedBytes: Long,
    trustedPeerCount: Int,
    onUpdateDisplayName: (String) -> Unit,
    onUpdateTheme: (ThemePreference) -> Unit,
    onUpdateLanguage: (LanguagePreference) -> Unit,
    onRequestPermissions: () -> Unit,
    onUpdateRelayEnabled: (Boolean) -> Unit,
    onUpdateMaxHops: (Int) -> Unit,
    onUpdateMaxConnections: (Int) -> Unit,
    onUpdateRelayStorageLimitMb: (Int) -> Unit,
    onUpdateFileLimits: (Int, Int, Int) -> Unit,
    onUpdateAutoReconnect: (Boolean) -> Unit,
    onUpdateReadReceipts: (Boolean) -> Unit,
    onUpdateNotifications: (Boolean) -> Unit,
    onUpdateRequireApproval: (Boolean) -> Unit,
    onClearRelayQueue: () -> Unit,
    onDeleteAllData: () -> Unit
) {
    var nameDraft by remember(settings.displayName) { mutableStateOf(settings.displayName) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(text = "Settings", style = MaterialTheme.typography.headlineMedium)
        }

        // Identity & Profile
        item {
            SettingsCard("Identity & Appearance") {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    label = { Text("BlueMez Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onUpdateDisplayName(nameDraft) },
                    modifier = Modifier.testTag("save_display_name_btn")
                ) {
                    Text("Save Name")
                }
                Text("Peer ID: $localPeerId", style = MaterialTheme.typography.labelSmall)
                Text("Fingerprint: $localFingerprint", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Text("Theme", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemePreference.entries.forEach { theme ->
                        FilterChip(
                            selected = settings.themePreference == theme,
                            onClick = { onUpdateTheme(theme) },
                            label = { Text(theme.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }

                Text("Language", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LanguagePreference.entries.forEach { lang ->
                        FilterChip(
                            selected = settings.languagePreference == lang,
                            onClick = { onUpdateLanguage(lang) },
                            label = { Text(lang.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
            }
        }

        // Bluetooth & Mesh Relay Limits
        item {
            SettingsCard("Mesh & Relay Engineering") {
                ToggleRow(
                    title = "Enable Encrypted Relay",
                    subtitle = "Forward opaque packets for out-of-range peers.",
                    checked = settings.relayEnabled,
                    onCheckedChange = onUpdateRelayEnabled
                )
                Text("Maximum Hop Count: ${settings.maxHopCount}", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = settings.maxHopCount.toFloat(),
                    onValueChange = { onUpdateMaxHops(it.roundToInt()) },
                    valueRange = 1f..8f,
                    steps = 6
                )
                Text("Max Simultaneous Connections: ${settings.maxConnections}", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = settings.maxConnections.toFloat(),
                    onValueChange = { onUpdateMaxConnections(it.roundToInt()) },
                    valueRange = 1f..7f,
                    steps = 5
                )
                Text("Relay Storage Limit: ${settings.relayStorageLimitMb} MB", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = settings.relayStorageLimitMb.toFloat(),
                    onValueChange = { onUpdateRelayStorageLimitMb(it.roundToInt()) },
                    valueRange = 25f..500f,
                    steps = 18
                )
                ToggleRow(
                    title = "Auto-Reconnect Saved Friends",
                    subtitle = "Bounded background retry when mesh node is active.",
                    checked = settings.autoReconnect,
                    onCheckedChange = onUpdateAutoReconnect
                )
            }
        }

        // Media Limits
        item {
            SettingsCard("Media & File Size Limits") {
                Text(
                    text = "Images: ${settings.maxImageSizeMb} MB • Videos: ${settings.maxVideoSizeMb} MB • Docs: ${settings.maxDocumentSizeMb} MB",
                    style = MaterialTheme.typography.bodySmall
                )
                Text("Max Image Size: ${settings.maxImageSizeMb} MB", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = settings.maxImageSizeMb.toFloat(),
                    onValueChange = { onUpdateFileLimits(it.roundToInt(), settings.maxVideoSizeMb, settings.maxDocumentSizeMb) },
                    valueRange = 5f..50f,
                    steps = 8
                )
                Text("Max Video Size: ${settings.maxVideoSizeMb} MB", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = settings.maxVideoSizeMb.toFloat(),
                    onValueChange = { onUpdateFileLimits(settings.maxImageSizeMb, it.roundToInt(), settings.maxDocumentSizeMb) },
                    valueRange = 10f..250f,
                    steps = 23
                )
            }
        }

        // Privacy, Permissions & Notifications
        item {
            SettingsCard("Privacy, Trust & Permissions") {
                ToggleRow(
                    title = "Require Unknown Peer Approval",
                    subtitle = "Prompt to verify SAS fingerprint before trusting new peers.",
                    checked = settings.requirePeerApproval,
                    onCheckedChange = onUpdateRequireApproval
                )
                ToggleRow(
                    title = "Send Read Receipts",
                    subtitle = "Let friends know when you open their messages.",
                    checked = settings.readReceiptsEnabled,
                    onCheckedChange = onUpdateReadReceipts
                )
                ToggleRow(
                    title = "Message Notifications",
                    subtitle = "Show alerts for incoming decrypted messages.",
                    checked = settings.notificationsEnabled,
                    onCheckedChange = onUpdateNotifications
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Scan: ${if (bluetoothState.scanPermissionGranted) "OK" else "Denied"} • Connect: ${if (bluetoothState.connectPermissionGranted) "OK" else "Denied"} • Trusted Peers: $trustedPeerCount",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onRequestPermissions) {
                        Text("Permissions")
                    }
                }
            }
        }

        // Storage & Wipe
        item {
            SettingsCard("Storage & Data Management") {
                Text(
                    text = "Relay Queue: ${(relayStorageUsedBytes / 1024).coerceAtLeast(0)} KB • Received Media: ${(mediaStorageUsedBytes / 1024).coerceAtLeast(0)} KB",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onClearRelayQueue, modifier = Modifier.weight(1f)) {
                        Text("Clear Relay Queue")
                    }
                    Button(
                        onClick = { showDeleteConfirm = true },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("delete_all_data_btn")
                    ) {
                        Icon(Icons.Default.DeleteForever, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Wipe Data")
                    }
                }
            }
        }

        // App Information
        item {
            SettingsCard("About BlueMez") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Text("BlueMez Offline Mesh Protocol v1", style = MaterialTheme.typography.titleSmall)
                }
                Text(
                    text = "Zero internet, zero servers, zero trackers. Uses Bluetooth Classic RFCOMM sockets with ECDH P-256 + HKDF-SHA256 + AES-256-GCM end-to-end encryption.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete All BlueMez Data?") },
            text = { Text("This permanently deletes all local chats, friends, files, and queued relay packets on this device.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDeleteAllData()
                }) {
                    Text("Delete Everything", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
