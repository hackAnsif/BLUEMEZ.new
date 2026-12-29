package com.example.bluemez.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Wallpaper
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
import androidx.compose.material3.TopAppBarDefaults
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
import com.example.bluemez.data.ChatWallpaperConfig
import com.example.bluemez.data.PeerEntity
import com.example.bluemez.data.TrustStatus
import com.example.bluemez.ui.components.ChatWallpaperPickerDialog
import com.example.bluemez.ui.components.LedStatusPill
import com.example.bluemez.ui.components.UserAvatar
import com.example.bluemez.ui.components.cleanLocalImagePath
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.RelayAmber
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
    onRemoveFriend: () -> Unit,
    peerAvatarPath: String? = null,
    wallpaperConfig: ChatWallpaperConfig = ChatWallpaperConfig(),
    onSetPeerAvatar: (Uri) -> Unit = {},
    onRemovePeerAvatar: () -> Unit = {},
    onViewAvatar: (MediaViewerTarget) -> Unit = {},
    onStartVoiceCall: () -> Unit = {},
    onSelectWallpaperPreset: (String) -> Unit = {},
    onSetWallpaperPhoto: (Uri) -> Unit = {},
    onUpdateWallpaperDim: (Float) -> Unit = {},
    onResetWallpaper: () -> Unit = {}
) {
    var nameDraft by remember(peer?.customName, peer?.deviceName) {
        mutableStateOf(peer?.customName ?: peer?.deviceName ?: "")
    }
    var showWallpaperDialog by remember { mutableStateOf(false) }

    val peerAvatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onSetPeerAvatar(uri)
    }
    val wallpaperPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onSetWallpaperPhoto(uri)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                windowInsets = TopAppBarDefaults.windowInsets,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                title = { Text("Peer Identity") },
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
            val trustColor = when (peer.trustStatus) {
                TrustStatus.TRUSTED -> VerifiedEmerald
                TrustStatus.KEY_CHANGED -> RelayAmber
                TrustStatus.REVOKED -> MaterialTheme.colorScheme.error
                TrustStatus.UNVERIFIED -> CyanAccent
            }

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
                verticalArrangement = Arrangement.spacedBy(14.dp)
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
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            UserAvatar(
                                avatarPath = peerAvatarPath,
                                fallbackText = peer.displayTitle,
                                size = 92.dp,
                                ringWidth = 2.6.dp,
                                ringColor = trustColor,
                                secondaryAccent = ElectricBlue,
                                isActive = peer.trustStatus == TrustStatus.TRUSTED,
                                onClick = {
                                    val clean = cleanLocalImagePath(peerAvatarPath)
                                    if (clean != null) {
                                        onViewAvatar(
                                            MediaViewerTarget(
                                                filePath = clean,
                                                fileName = "${peer.displayTitle} Photo",
                                                mimeType = "image/jpeg",
                                                isVideo = false
                                            )
                                        )
                                    } else {
                                        peerAvatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    }
                                }
                            )
                            Text(peer.displayTitle, style = MaterialTheme.typography.headlineSmall)
                            Text(
                                text = "ID ${peer.peerId.take(16)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LedStatusPill(label = peer.trustStatus.name, color = trustColor)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        peerAvatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                    shape = CircleShape
                                ) {
                                    Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (peerAvatarPath.isNullOrBlank()) "Set Photo" else "Change Photo")
                                }
                                if (!peerAvatarPath.isNullOrBlank()) {
                                    OutlinedButton(onClick = onRemovePeerAvatar, shape = CircleShape) {
                                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Remove")
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = onStartVoiceCall,
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Voice Call")
                                }
                                FilledTonalButton(
                                    onClick = { showWallpaperDialog = true },
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Wallpaper, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Wallpaper")
                                }
                            }
                        }
                    }
                }

                // Local Friend Rename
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
                            Text("Local Name", style = MaterialTheme.typography.titleSmall)
                            OutlinedTextField(
                                value = nameDraft,
                                onValueChange = { nameDraft = it },
                                label = { Text("Custom name on this device") },
                                singleLine = true,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { onRename(nameDraft) }, shape = CircleShape) {
                                    Text("Save")
                                }
                                FilledTonalButton(
                                    onClick = { onToggleFriend(!peer.isFriend) },
                                    shape = CircleShape
                                ) {
                                    Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (peer.isFriend) "Saved" else "Add Friend")
                                }
                            }
                        }
                    }
                }

                // Cryptographic Verification Matrix & SAS Code
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Verification Code", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = sasCode,
                                style = MaterialTheme.typography.headlineMedium,
                                color = CyanAccent
                            )
                            FingerprintQrMatrix(
                                seed = peer.fingerprint.ifBlank { peer.peerId },
                                modifier = Modifier.size(152.dp)
                            )
                            Text(
                                text = peer.fingerprint.ifBlank { "Key not exchanged yet" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = onApproveTrust, shape = CircleShape) {
                                    Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Trust")
                                }
                                OutlinedButton(onClick = onRevokeTrust, shape = CircleShape) {
                                    Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(18.dp))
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
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Reconnect")
                            }
                        }
                        OutlinedButton(
                            onClick = onRemoveFriend,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Remove")
                        }
                    }
                }
            }
        }
    }

    if (showWallpaperDialog) {
        ChatWallpaperPickerDialog(
            currentConfig = wallpaperConfig,
            onSelectPreset = onSelectWallpaperPreset,
            onPickCustomPhoto = {
                wallpaperPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onDimChanged = onUpdateWallpaperDim,
            onResetDefault = onResetWallpaper,
            onDismiss = { showWallpaperDialog = false }
        )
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
