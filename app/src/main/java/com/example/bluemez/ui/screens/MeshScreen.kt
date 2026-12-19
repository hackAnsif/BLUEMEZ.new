package com.example.bluemez.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bluemez.data.BlueMezSettings
import com.example.bluemez.data.PeerEntity
import com.example.bluemez.data.RelayQueueEntity
import com.example.bluemez.mesh.DirectConnectionSession
import com.example.bluemez.mesh.RouteEntry
import com.example.bluemez.ui.components.LedStatusPill
import com.example.bluemez.ui.components.MinimalScreenHeader
import com.example.bluemez.ui.components.topSafeAreaPadding
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.VerifiedEmerald
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private data class TopologyNodeUi(
    val peerId: String,
    val label: String,
    val hopCount: Int,
    val isLocal: Boolean,
    val peer: PeerEntity?,
    val route: RouteEntry?
)

@Composable
fun MeshScreen(
    localPeerId: String,
    settings: BlueMezSettings,
    isMeshRunning: Boolean,
    activeSessions: List<DirectConnectionSession>,
    activeRoutes: List<RouteEntry>,
    peers: List<PeerEntity>,
    relayQueue: List<RelayQueueEntity>,
    relayStorageUsedBytes: Long,
    onStartMesh: () -> Unit,
    onStopMesh: () -> Unit,
    onToggleRelay: (Boolean) -> Unit,
    onRefreshTopology: () -> Unit,
    onOpenDiscovery: () -> Unit,
    onOpenChat: (String) -> Unit,
    onOpenPeerProfile: (String) -> Unit,
    onDisconnectPeer: (String) -> Unit
) {
    val peerById = remember(peers) { peers.associateBy { it.peerId } }
    val routeByDest = remember(activeRoutes) { activeRoutes.associateBy { it.destinationPeerId } }
    var selectedNode by remember { mutableStateOf<TopologyNodeUi?>(null) }

    val reachablePeers = remember(activeSessions, activeRoutes, peers) {
        val directIds = activeSessions.map { it.peerId }.toSet()
        val routeIds = activeRoutes.map { it.destinationPeerId }.toSet()
        (directIds + routeIds).distinct().map { id ->
            val p = peerById[id]
            val r = routeByDest[id]
            val hops = if (id in directIds) 1 else (r?.hopCount ?: p?.hopCount ?: 1).coerceAtLeast(1)
            TopologyNodeUi(
                peerId = id,
                label = p?.displayTitle ?: id.take(6),
                hopCount = hops,
                isLocal = false,
                peer = p,
                route = r
            )
        }.sortedBy { it.hopCount }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .topSafeAreaPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            MinimalScreenHeader(
                title = "Mesh",
                subtitle = if (activeSessions.isEmpty()) "No active Bluetooth links"
                else "${activeSessions.size} direct • ${reachablePeers.count { it.hopCount >= 2 }} multi-hop",
                trailing = {
                    IconButton(
                        onClick = onRefreshTopology,
                        modifier = Modifier.testTag("mesh_refresh_button")
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Refresh topology",
                            tint = CyanAccent
                        )
                    }
                }
            )
        }

        // Circular LED Radar Topology Canvas
        item {
            MeshTopologyCanvas(
                localName = settings.displayName,
                localPeerId = localPeerId,
                isMeshRunning = isMeshRunning,
                nodes = reachablePeers,
                onNodeClick = { selectedNode = it }
            )
        }

        // Mesh Controls Card
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = if (isMeshRunning) onStopMesh else onStartMesh,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("mesh_start_stop_button")
                        ) {
                            Icon(
                                if (isMeshRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isMeshRunning) "Stop Mesh" else "Start Mesh")
                        }
                        FilledTonalButton(
                            onClick = onOpenDiscovery,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Discover")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text("Relay Node", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Forwards encrypted packets (max ${settings.maxHopCount} hops)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.relayEnabled,
                            onCheckedChange = onToggleRelay,
                            modifier = Modifier.testTag("mesh_relay_switch")
                        )
                    }
                }
            }
        }

        // Active Routes List
        item {
            Text(
                text = "Routes (${reachablePeers.size})",
                style = MaterialTheme.typography.titleMedium
            )
        }

        if (reachablePeers.isEmpty()) {
            item {
                Text(
                    text = "Connect nearby BlueMez phones (A ↔ B ↔ C) to see live direct and multi-hop paths.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(reachablePeers, key = { it.peerId }) { node ->
                val pathNames = node.route?.routePath?.joinToString(" → ") { pid ->
                    if (pid == localPeerId) "You" else peerById[pid]?.displayTitle ?: pid.take(6)
                } ?: "You → ${node.label}"

                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedNode = node }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(node.label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = pathNames,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        LedStatusPill(
                            label = "${node.hopCount} HOP${if (node.hopCount > 1) "S" else ""}",
                            color = if (node.hopCount == 1) VerifiedEmerald else CyanAccent
                        )
                    }
                }
            }
        }

        // Compact Relay Queue Summary
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Relay Queue", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "${relayQueue.size} items • ${(relayStorageUsedBytes / 1024).coerceAtLeast(0)} KB / ${settings.relayStorageLimitMb} MB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (selectedNode != null) {
        val n = selectedNode!!
        val peer = n.peer
        val pathFormatted = n.route?.routePath?.joinToString(" → ") { pid ->
            if (pid == localPeerId) "My Device" else peerById[pid]?.displayTitle ?: pid.take(6)
        } ?: "My Device → ${n.label}"

        AlertDialog(
            onDismissRequest = { selectedNode = null },
            title = { Text(n.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ID: ${n.peerId.take(16)}...", style = MaterialTheme.typography.labelSmall)
                    Text("Trust: ${peer?.trustStatus?.name ?: "UNVERIFIED"}", style = MaterialTheme.typography.bodySmall)
                    Text("Route: $pathFormatted", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                if (!n.isLocal) {
                    TextButton(onClick = {
                        selectedNode = null
                        onOpenChat(n.peerId)
                    }) { Text("Open Chat") }
                }
            },
            dismissButton = {
                if (!n.isLocal) {
                    Row {
                        if (n.hopCount == 1) {
                            TextButton(onClick = {
                                onDisconnectPeer(n.peerId)
                                selectedNode = null
                            }) { Text("Disconnect") }
                        }
                        TextButton(onClick = {
                            selectedNode = null
                            onOpenPeerProfile(n.peerId)
                        }) { Text("Inspect") }
                    }
                } else {
                    TextButton(onClick = { selectedNode = null }) { Text("Close") }
                }
            }
        )
    }
}

@Composable
private fun MeshTopologyCanvas(
    localName: String,
    localPeerId: String,
    isMeshRunning: Boolean,
    nodes: List<TopologyNodeUi>,
    onNodeClick: (TopologyNodeUi) -> Unit
) {
    val textMeasurer: TextMeasurer = rememberTextMeasurer()
    var positionedNodes by remember { mutableStateOf<List<Pair<TopologyNodeUi, Offset>>>(emptyList()) }

    val pulsePhase: Float = if (isMeshRunning || nodes.isNotEmpty()) {
        val transition = rememberInfiniteTransition(label = "mesh_radar")
        val anim by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "radar_wave"
        )
        anim
    } else 0f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(260.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .background(DeepNavy)
            .pointerInput(positionedNodes) {
                detectTapGestures { tapOffset ->
                    val hit = positionedNodes.firstOrNull { (_, pos) ->
                        hypot(tapOffset.x - pos.x, tapOffset.y - pos.y) <= 56f
                    }
                    if (hit != null) onNodeClick(hit.first)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val r1Radius = size.minDimension * 0.27f
            val r2Radius = size.minDimension * 0.43f

            // Subtle concentric LED rings
            drawCircle(
                color = CyanAccent.copy(alpha = 0.14f),
                radius = r1Radius,
                center = center,
                style = Stroke(width = 2f)
            )
            drawCircle(
                color = ElectricBlueBright.copy(alpha = 0.12f),
                radius = r2Radius,
                center = center,
                style = Stroke(width = 2f)
            )
            if (isMeshRunning || nodes.isNotEmpty()) {
                drawCircle(
                    color = CyanAccent.copy(alpha = (1f - pulsePhase) * 0.28f),
                    radius = r2Radius * pulsePhase,
                    center = center,
                    style = Stroke(width = 2.5f)
                )
            }

            val localNode = TopologyNodeUi(localPeerId, localName, 0, true, null, null)
            val computed = mutableListOf<Pair<TopologyNodeUi, Offset>>()
            computed.add(localNode to center)

            val ring1 = nodes.filter { it.hopCount == 1 }
            val ring2 = nodes.filter { it.hopCount >= 2 }

            val nodeOffsets = mutableMapOf<String, Offset>()
            nodeOffsets[localPeerId] = center

            ring1.forEachIndexed { idx, node ->
                val angle = (2.0 * Math.PI * idx / ring1.size.coerceAtLeast(1)) - Math.PI / 2.0
                val pos = Offset(
                    x = center.x + (r1Radius * cos(angle)).toFloat(),
                    y = center.y + (r1Radius * sin(angle)).toFloat()
                )
                nodeOffsets[node.peerId] = pos
                computed.add(node to pos)

                drawLine(
                    color = VerifiedEmerald.copy(alpha = 0.85f),
                    start = center,
                    end = pos,
                    strokeWidth = 4f
                )
            }

            ring2.forEachIndexed { idx, node ->
                val angle = (2.0 * Math.PI * idx / ring2.size.coerceAtLeast(1)) - Math.PI / 4.0
                val pos = Offset(
                    x = center.x + (r2Radius * cos(angle)).toFloat(),
                    y = center.y + (r2Radius * sin(angle)).toFloat()
                )
                nodeOffsets[node.peerId] = pos
                computed.add(node to pos)

                val viaPos = node.route?.nextHopPeerId?.let { nodeOffsets[it] } ?: center
                drawLine(
                    color = CyanAccent.copy(alpha = 0.8f),
                    start = viaPos,
                    end = pos,
                    strokeWidth = 3.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                )
            }

            positionedNodes = computed

            computed.forEach { (node, pos) ->
                val nodeColor = when {
                    node.isLocal -> ElectricBlueBright
                    node.hopCount == 1 -> VerifiedEmerald
                    else -> CyanAccent
                }
                drawCircle(color = nodeColor.copy(alpha = 0.22f), radius = 32f, center = pos)
                drawCircle(color = nodeColor, radius = 16f, center = pos)

                val labelLayout = textMeasurer.measure(
                    text = if (node.isLocal) "You" else "${node.label.take(10)} (${node.hopCount}h)",
                    style = TextStyle(color = Color.White, fontSize = 11.sp)
                )
                drawText(
                    textLayoutResult = labelLayout,
                    topLeft = Offset(
                        x = (pos.x - labelLayout.size.width / 2f).coerceIn(8f, size.width - labelLayout.size.width - 8f),
                        y = (pos.y + 22f).coerceAtMost(size.height - labelLayout.size.height - 4f)
                    )
                )
            }
        }
    }
}
