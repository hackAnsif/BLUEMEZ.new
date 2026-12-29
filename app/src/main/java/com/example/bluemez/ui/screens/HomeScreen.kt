package com.example.bluemez.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.bluemez.bluetooth.BluetoothTransportState
import com.example.bluemez.data.BlueMezSettings
import com.example.bluemez.data.ConversationSummaryRow
import com.example.bluemez.data.PeerConnectivityStatus
import com.example.bluemez.data.PeerEntity
import com.example.bluemez.mesh.DirectConnectionSession
import com.example.bluemez.mesh.RouteEntry
import com.example.bluemez.ui.components.CircularLedRing
import com.example.bluemez.ui.components.LedStatusPill
import com.example.bluemez.ui.components.MinimalScreenHeader
import com.example.bluemez.ui.components.UserAvatar
import com.example.bluemez.ui.components.topSafeAreaPadding
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.RelayAmber
import com.example.ui.theme.VerifiedEmerald

@Composable
fun HomeScreen(
    localPeerId: String,
    settings: BlueMezSettings,
    bluetoothState: BluetoothTransportState,
    isMeshRunning: Boolean,
    activeSessions: List<DirectConnectionSession>,
    activeRoutes: List<RouteEntry>,
    relayQueueCount: Int,
    peers: List<PeerEntity>,
    summaries: List<ConversationSummaryRow>,
    onStartMesh: () -> Unit,
    onStopMesh: () -> Unit,
    onOpenDiscovery: () -> Unit,
    onMakeDiscoverable: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenMesh: () -> Unit,
    onOpenChat: (String) -> Unit
) {
    val peerById = peers.associateBy { it.peerId }
    val reachableMultiHop = activeRoutes.count { it.hopCount >= 2 }
    val needsPermissions = !bluetoothState.scanPermissionGranted || !bluetoothState.connectPermissionGranted
    val needsBluetooth = !bluetoothState.isEnabled

    val orbAccent = when {
        needsPermissions || needsBluetooth -> RelayAmber
        isMeshRunning && activeSessions.isNotEmpty() -> VerifiedEmerald
        isMeshRunning -> CyanAccent
        else -> ElectricBlue
    }
    val statusLabel = when {
        needsPermissions -> "PERMISSIONS"
        needsBluetooth -> "BT OFF"
        isMeshRunning && activeSessions.isNotEmpty() -> "CONNECTED"
        isMeshRunning -> "LISTENING"
        else -> "IDLE"
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .topSafeAreaPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            MinimalScreenHeader(
                title = "BlueMez",
                subtitle = "${settings.displayName} • ${localPeerId.take(8)}",
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LedStatusPill(
                            label = statusLabel,
                            color = orbAccent,
                            isPulsing = isMeshRunning
                        )
                        UserAvatar(
                            avatarPath = settings.selfAvatarPath,
                            updatedAt = settings.selfAvatarUpdatedAt,
                            fallbackText = settings.displayName.ifBlank { "BM" },
                            size = 40.dp,
                            ringWidth = 1.6.dp,
                            ringColor = orbAccent,
                            isActive = isMeshRunning
                        )
                    }
                }
            )
        }

        // Centered Circular LED Mesh Control Orb
        item {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularLedRing(
                        size = 156.dp,
                        ringWidth = 3.dp,
                        accentColor = orbAccent,
                        secondaryAccent = ElectricBlue,
                        isActive = isMeshRunning || activeSessions.isNotEmpty(),
                        coreColor = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.testTag("toggle_mesh_button"),
                        onClick = {
                            when {
                                needsPermissions -> onRequestPermissions()
                                needsBluetooth -> onEnableBluetooth()
                                isMeshRunning -> onStopMesh()
                                else -> onStartMesh()
                            }
                        }
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = when {
                                    needsPermissions || needsBluetooth -> Icons.Default.Bluetooth
                                    else -> Icons.Default.PowerSettingsNew
                                },
                                contentDescription = if (isMeshRunning) "Stop Mesh" else "Start Mesh",
                                tint = orbAccent,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = when {
                                    needsPermissions -> "Grant"
                                    needsBluetooth -> "Enable BT"
                                    isMeshRunning -> "Stop Node"
                                    else -> "Start Mesh"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }

                    Text(
                        text = bluetoothState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    if (needsPermissions) {
                        Button(
                            onClick = onRequestPermissions,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("grant_bt_permissions_button")
                        ) {
                            Icon(Icons.Default.Bluetooth, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Grant Nearby Permissions")
                        }
                    } else if (needsBluetooth) {
                        Button(
                            onClick = onEnableBluetooth,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("enable_bt_button")
                        ) {
                            Icon(Icons.Default.Bluetooth, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Turn On Bluetooth")
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onOpenDiscovery,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("quick_scan_button")
                            ) {
                                Icon(Icons.Default.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan Nearby", maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = onMakeDiscoverable,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("make_discoverable_button")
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

        // Compact Metrics Row (tappable to inspect topology)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenMesh),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    title = "Direct",
                    value = "${activeSessions.size}/${settings.maxConnections}",
                    accent = CyanAccent,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Multi-Hop",
                    value = "$reachableMultiHop",
                    accent = VerifiedEmerald,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Queued",
                    value = "$relayQueueCount",
                    accent = RelayAmber,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Concise Offline E2EE Pill
        item {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = CyanAccent,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Offline Only • E2EE (ECDH P-256 + AES-256-GCM)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Recent Conversations
        item {
            Text(
                text = "Recent",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        if (summaries.isEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenDiscovery)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularLedRing(
                            size = 48.dp,
                            ringWidth = 1.6.dp,
                            accentColor = CyanAccent,
                            isActive = false
                        ) {
                            Icon(Icons.Default.Radar, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(20.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("No conversations yet", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Tap to discover nearby BlueMez phones.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            items(summaries.take(5), key = { it.conversationPeerId }) { row ->
                val peer = peerById[row.conversationPeerId]
                ConversationSummaryCard(
                    peerName = peer?.displayTitle ?: "Peer ${row.conversationPeerId.take(6)}",
                    peer = peer,
                    peerAvatarPath = settings.peerAvatarPaths[row.conversationPeerId],
                    summary = row,
                    onClick = { onOpenChat(row.conversationPeerId) }
                )
            }
        }
    }
}

@Composable
fun MetricTile(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = accent,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StatusPill(label: String, color: Color) {
    LedStatusPill(label = label, color = color)
}

@Composable
fun ConversationSummaryCard(
    peerName: String,
    peer: PeerEntity?,
    summary: ConversationSummaryRow,
    peerAvatarPath: String? = null,
    onClick: () -> Unit
) {
    val (ringColor, isLive) = when (peer?.connectivityStatus) {
        PeerConnectivityStatus.DIRECTLY_CONNECTED -> VerifiedEmerald to true
        PeerConnectivityStatus.REACHABLE_ONE_RELAY,
        PeerConnectivityStatus.REACHABLE_MULTI_RELAY -> CyanAccent to true
        else -> MaterialTheme.colorScheme.outline to false
    }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UserAvatar(
                avatarPath = peerAvatarPath,
                fallbackText = peerName,
                size = 46.dp,
                ringWidth = 1.6.dp,
                ringColor = ringColor,
                secondaryAccent = ElectricBlue,
                isActive = isLive,
                showSoftGlow = isLive
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = peerName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summary.lastBody,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (summary.unreadCount > 0) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                    Text(
                        text = summary.unreadCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Chat,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
