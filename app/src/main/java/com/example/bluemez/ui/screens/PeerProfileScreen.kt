package com.example.bluemez.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.bluemez.crypto.CryptoEngine
import com.example.bluemez.data.PeerEntity
import com.example.bluemez.data.TrustStatus
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.VerifiedEmerald

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeerProfileScreen(
    peer: PeerEntity?,
    sasCode: String,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onApproveTrust: () -> Unit,
    onRevokeTrust: () -> Unit,
    onToggleFriend: (Boolean) -> Unit,
    onReconnect: (String) -> Unit,
    onRemoveFriend: () -> Unit
) {
    var nameDraft by remember(peer?.customName, peer?.deviceName) {
        mutableStateOf(peer?.customName ?: peer?.deviceName ?: "")
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Peer Identity & Trust") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("peer_profile_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        if (peer == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(20.dp)
            ) {
                Text("Peer not found", style = MaterialTheme.typography.titleMedium)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(peer.displayTitle, style = MaterialTheme.typography.headlineSmall)
                            Text("Remote Device Name: ${peer.deviceName}", style = MaterialTheme.typography.bodySmall)
                            Text("Stable Peer ID: ${peer.peerId}", style = MaterialTheme.typography.labelSmall)
                            Text("Trust Status: ${peer.trustStatus.name}", style = MaterialTheme.typography.labelMedium, color = if (peer.trustStatus == TrustStatus.TRUSTED) VerifiedEmerald else CyanAccent)
                        }
                    }
                }

                // Local Friend Rename
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Local Friend Name", style = MaterialTheme.typography.titleSmall)
                            OutlinedTextField(
                                value = nameDraft,
                                onValueChange = { nameDraft = it },
                                label = { Text("Custom display name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "Custom names are stored locally on your device and never rename the remote phone.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { onRename(nameDraft) }) {
                                    Text("Save Local Name")
                                }
                                FilledTonalButton(onClick = { onToggleFriend(!peer.isFriend) }) {
                                    Icon(Icons.Default.PersonAdd, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (peer.isFriend) "Saved Friend" else "Add Friend")
                                }
                            }
                        }
                    }
                }

                // Cryptographic Verification Matrix & SAS Code
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Identity Fingerprint Verification", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "6-Digit SAS Code: $sasCode",
                                style = MaterialTheme.typography.headlineMedium,
                                color = CyanAccent
                            )
                            FingerprintQrMatrix(
                                seed = peer.fingerprint.ifBlank { peer.peerId },
                                modifier = Modifier.size(160.dp)
                            )
                            Text(
                                text = peer.fingerprint.ifBlank { "Public key not yet exchanged" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = onApproveTrust) {
                                    Icon(Icons.Default.VerifiedUser, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Verify Trust")
                                }
                                OutlinedButton(onClick = onRevokeTrust) {
                                    Icon(Icons.Default.Block, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Revoke")
                                }
                            }
                        }
                    }
                }

                // Connection & Removal Actions
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!peer.bluetoothAddress.isNullOrBlank()) {
                            FilledTonalButton(
                                onClick = { onReconnect(peer.bluetoothAddress) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Reconnect")
                            }
                        }
                        OutlinedButton(
                            onClick = onRemoveFriend,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Remove")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FingerprintQrMatrix(seed: String, modifier: Modifier = Modifier) {
    val bits = remember(seed) {
        CryptoEngine.sha256(seed.toByteArray(Charsets.UTF_8))
    }
    Canvas(modifier = modifier) {
        drawRect(color = DeepNavy)
        val grid = 12
        val cellW = size.width / grid
        val cellH = size.height / grid
        for (r in 0 until grid) {
            for (c in 0 until grid) {
                val bitIdx = (r * grid + c) % (bits.size * 8)
                val isSet = ((bits[bitIdx / 8].toInt() shr (bitIdx % 8)) and 1) == 1
                val isFinder = (r < 3 && c < 3) || (r < 3 && c >= grid - 3) || (r >= grid - 3 && c < 3)
                if (isSet || isFinder) {
                    drawRect(
                        color = if (isFinder) CyanAccent else Color.White,
                        topLeft = Offset(c * cellW + 2f, r * cellH + 2f),
                        size = Size(cellW - 4f, cellH - 4f)
                    )
                }
            }
        }
    }
}
