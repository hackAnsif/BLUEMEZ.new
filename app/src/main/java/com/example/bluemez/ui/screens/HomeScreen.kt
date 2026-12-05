package com.example.bluemez.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.bluemez.bluetooth.BluetoothTransportState
import com.example.bluemez.data.BlueMezSettings
import com.example.bluemez.data.ConversationSummaryRow
import com.example.bluemez.data.PeerConnectivityStatus
import com.example.bluemez.data.PeerEntity
import com.example.bluemez.mesh.DirectConnectionSession
import com.example.bluemez.mesh.RouteEntry
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.MidnightNavy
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Node Card
        item {
            Card(
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = DeepNavy),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        painter = painterResource(id = R.drawable.img_mesh_hero),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = 0.42f,
                        modifier = Modifier
                            .matchParentSize()
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        MidnightNavy.copy(alpha = 0.55f),
                                        DeepNavy.copy(alpha = 0.92f)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_bluemez_fg_src),
                                contentDescription = "BlueMez Logo",
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "BlueMez",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = Color.White
                                )
                                Text(
                                    text = "${settings.displayName} • ID ${localPeerId.take(10)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CyanAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusPill(
                                label = if (isMeshRunning) "MESH ON" else "IDLE",
                                color = if (isMeshRunning) VerifiedEmerald else RelayAmber
                            )
                        }

                        Text(
                            text = bluetoothState.statusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFD6E4FF)
                        )

                        // Quick Action Controls
                        if (!bluetoothState.scanPermissionGranted || !bluetoothState.connectPermissionGranted) {
                            Button(
                                onClick = onRequestPermissions,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("grant_bt_permissions_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue)
                            ) {
                                Icon(Icons.Default.Bluetooth, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Grant Nearby Devices Permissions")
                            }
                        } else if (!bluetoothState.isEnabled) {
                            Button(
                                onClick = onEnableBluetooth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("enable_bt_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue)
                            ) {
                                Icon(Icons.Default.Bluetooth, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Enable Bluetooth")
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = if (isMeshRunning) onStopMesh else onStartMesh,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("toggle_mesh_button"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isMeshRunning) Color(0xFF28467A) else ElectricBlue
                                    )
                                ) {
                                    Icon(
                                        if (isMeshRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                                        contentDescription = null
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isMeshRunning) "Stop Node" else "Start Mesh")
                                }
                                FilledTonalButton(
                                    onClick = onOpenDiscovery,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("quick_scan_button")
                                ) {
                                    Icon(Icons.Default.BluetoothSearching, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Scan Nearby")
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = onMakeDiscoverable,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("make_discoverable_button")
                                ) {
                                    Icon(Icons.Default.Visibility, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (bluetoothState.isDiscoverable) "Visible" else "Discoverable")
                                }
                                FilledTonalButton(
                                    onClick = onOpenMesh,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("open_topology_button")
                                ) {
                                    Icon(Icons.Default.Hub, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Mesh Map")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Mesh Metrics Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    title = "Direct Links",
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
                    title = "Relay Queue",
                    value = "$relayQueueCount",
                    accent = RelayAmber,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Offline E2EE Guarantee Banner
        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "100% Offline • End-to-End Encrypted",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "ECDH P-256 + HKDF-SHA256 + AES-256-GCM. Relay devices forward opaque encrypted packets only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Recent Conversations
        item {
            Text(
                text = "Recent Conversations",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (summaries.isEmpty()) {
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_empty_mesh),
                            contentDescription = "No conversations yet",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp)
                                .clip(MaterialTheme.shapes.medium)
                        )
                        Text(
                            text = "No encrypted conversations yet",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Start your BlueMez node, scan for a nearby phone, or connect through a friend acting as a relay.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilledTonalButton(onClick = onOpenDiscovery) {
                            Icon(Icons.Default.Radar, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Discover Nearby Devices")
                        }
                    }
                }
            }
        } else {
            items(summaries.take(5), key = { it.conversationPeerId }) { row ->
                val peer = peerById[row.conversationPeerId]
                val name = peer?.displayTitle ?: "Peer ${row.conversationPeerId.take(6)}"
                ConversationSummaryCard(
                    peerName = name,
                    peer = peer,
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
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = accent,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StatusPill(label: String, color: Color) {
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.18f)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun ConversationSummaryCard(
    peerName: String,
    peer: PeerEntity?,
    summary: ConversationSummaryRow,
    onClick: () -> Unit
) {
    val routeBadge = when (peer?.connectivityStatus) {
        PeerConnectivityStatus.DIRECTLY_CONNECTED -> "Direct • 1 hop"
        PeerConnectivityStatus.REACHABLE_ONE_RELAY -> "1 Relay • 2 hops"
        PeerConnectivityStatus.REACHABLE_MULTI_RELAY -> "${peer.hopCount} hops"
        PeerConnectivityStatus.TEMPORARILY_UNREACHABLE -> "Temporarily unreachable"
        PeerConnectivityStatus.ROUTE_UNAVAILABLE -> "Route unavailable"
        else -> "Offline"
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = peerName.take(2).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = peerName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = routeBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Text(
                    text = summary.lastBody,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (summary.unreadCount > 0) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary
                ) {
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
