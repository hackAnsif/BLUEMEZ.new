package com.example.bluemez.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PhotoCamera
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
import com.example.bluemez.ui.components.MinimalScreenHeader
import com.example.bluemez.ui.components.UserAvatar
import com.example.bluemez.ui.components.cleanLocalImagePath
import com.example.bluemez.ui.components.topSafeAreaPadding
import com.example.ui.theme.CyanAccent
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
    onDeleteAllData: () -> Unit,
    onSetSelfAvatar: (Uri) -> Unit = {},
    onRemoveSelfAvatar: () -> Unit = {},
    onViewAvatar: (MediaViewerTarget) -> Unit = {}
) {
    var nameDraft by remember(settings.displayName) { mutableStateOf(settings.displayName) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var expandMesh by remember { mutableStateOf(false) }
    var expandMedia by remember { mutableStateOf(false) }
    var expandPrivacy by remember { mutableStateOf(false) }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onSetSelfAvatar(uri)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .topSafeAreaPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            MinimalScreenHeader(
                title = "Settings",
                subtitle = "Node ID ${localPeerId.take(10)}"
            )
        }

        // Identity & Appearance (Primary visible card)
        item {
            SettingsCard("Profile & Theme") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    UserAvatar(
                        avatarPath = settings.selfAvatarPath,
                        updatedAt = settings.selfAvatarUpdatedAt,
                        fallbackText = settings.displayName.ifBlank { "BM" },
                        size = 72.dp,
                        ringWidth = 2.2.dp,
                        ringColor = CyanAccent,
                        isActive = true,
                        onClick = {
                            val clean = cleanLocalImagePath(settings.selfAvatarPath)
                            if (clean != null) {
                                onViewAvatar(
                                    MediaViewerTarget(
                                        filePath = clean,
                                        fileName = "${settings.displayName} Avatar",
                                        mimeType = "image/jpeg",
                                        isVideo = false
                                    )
                                )
                            } else {
                                avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        }
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Profile Picture",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Stored locally on this device only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                shape = CircleShape,
                                modifier = Modifier.testTag("change_self_avatar_button")
                            ) {
                                Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (settings.selfAvatarPath.isNullOrBlank()) "Choose" else "Change")
                            }
                            if (!settings.selfAvatarPath.isNullOrBlank()) {
                                TextButton(
                                    onClick = onRemoveSelfAvatar,
                                    modifier = Modifier.testTag("remove_self_avatar_button")
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(2.dp))
                                    Text("Remove")
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onUpdateDisplayName(nameDraft) },
                    shape = CircleShape,
                    modifier = Modifier.testTag("save_display_name_btn")
                ) {
                    Text("Save Name")
                }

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

        // Mesh & Relay (Collapsible to reduce visual clutter)
        item {
            ExpandableSettingsCard(
                title = "Mesh & Relay",
                summary = "${if (settings.relayEnabled) "Relay ON" else "Relay OFF"} • Max ${settings.maxHopCount} hops • ${settings.maxConnections} links",
                expanded = expandMesh,
                onToggle = { expandMesh = !expandMesh }
            ) {
                ToggleRow(
                    title = "Enable Encrypted Relay",
                    subtitle = "Forward opaque packets for out-of-range peers.",
                    checked = settings.relayEnabled,
                    onCheckedChange = onUpdateRelayEnabled
                )
                Text("Max Hops: ${settings.maxHopCount}", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = settings.maxHopCount.toFloat(),
                    onValueChange = { onUpdateMaxHops(it.roundToInt()) },
                    valueRange = 1f..8f,
                    steps = 6
                )
                Text("Max Connections: ${settings.maxConnections}", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = settings.maxConnections.toFloat(),
                    onValueChange = { onUpdateMaxConnections(it.roundToInt()) },
                    valueRange = 1f..7f,
                    steps = 5
                )
                Text("Relay Storage: ${settings.relayStorageLimitMb} MB", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = settings.relayStorageLimitMb.toFloat(),
                    onValueChange = { onUpdateRelayStorageLimitMb(it.roundToInt()) },
                    valueRange = 25f..500f,
                    steps = 18
                )
                ToggleRow(
                    title = "Auto-Reconnect Friends",
                    subtitle = "Retry saved friends while mesh node is active.",
                    checked = settings.autoReconnect,
                    onCheckedChange = onUpdateAutoReconnect
                )
            }
        }

        // Media & Transfer Limits (Collapsible)
        item {
            ExpandableSettingsCard(
                title = "Media Limits",
                summary = "Images ${settings.maxImageSizeMb} MB • Videos ${settings.maxVideoSizeMb} MB",
                expanded = expandMedia,
                onToggle = { expandMedia = !expandMedia }
            ) {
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
                Text(
                    text = "Photos are automatically resized (max 1600px) and compressed before Bluetooth sending.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Privacy & Permissions (Collapsible)
        item {
            ExpandableSettingsCard(
                title = "Privacy & Permissions",
                summary = "$trustedPeerCount trusted • BT ${if (bluetoothState.scanPermissionGranted && bluetoothState.connectPermissionGranted) "OK" else "Needs access"}",
                expanded = expandPrivacy,
                onToggle = { expandPrivacy = !expandPrivacy }
            ) {
                ToggleRow(
                    title = "Require Peer Approval",
                    subtitle = "Verify SAS code before trusting new peers.",
                    checked = settings.requirePeerApproval,
                    onCheckedChange = onUpdateRequireApproval
                )
                ToggleRow(
                    title = "Read Receipts",
                    subtitle = "Notify peers when messages are read.",
                    checked = settings.readReceiptsEnabled,
                    onCheckedChange = onUpdateReadReceipts
                )
                ToggleRow(
                    title = "Message Notifications",
                    subtitle = "Show alerts for incoming messages.",
                    checked = settings.notificationsEnabled,
                    onCheckedChange = onUpdateNotifications
                )
                Text(
                    text = "Fingerprint: $localFingerprint",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = onRequestPermissions, shape = CircleShape) {
                    Text("Check Permissions")
                }
            }
        }

        // Storage & Wipe
        item {
            SettingsCard("Storage") {
                Text(
                    text = "Relay: ${formatFileSizeLabel(relayStorageUsedBytes)} • Local Media & Voice: ${formatFileSizeLabel(mediaStorageUsedBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onClearRelayQueue,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Clear Queue")
                    }
                    Button(
                        onClick = { showDeleteConfirm = true },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("delete_all_data_btn")
                    ) {
                        Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Wipe Data")
                    }
                }
            }
        }

        // Compact About
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Default.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text("BlueMez Offline Mesh v1.0.4", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Local Storage Only • ECDH P-256 • AES-256-GCM",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete All Data?") },
            text = { Text("This permanently deletes all local chats, peers, files, and queued relay packets.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDeleteAllData()
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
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
        shape = MaterialTheme.shapes.large,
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
private fun ExpandableSettingsCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(text = title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    content()
                }
            }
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
