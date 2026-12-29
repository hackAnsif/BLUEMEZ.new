package com.example.bluemez.ui.screens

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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.bluemez.data.FileTransferEntity
import com.example.bluemez.data.PeerEntity
import com.example.bluemez.data.TransferDirection
import com.example.bluemez.data.TransferStatus
import com.example.bluemez.ui.components.CircularLedRing
import com.example.bluemez.ui.components.LedStatusPill
import com.example.bluemez.ui.components.MinimalScreenHeader
import com.example.bluemez.ui.components.topSafeAreaPadding
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.RelayAmber
import com.example.ui.theme.VerifiedEmerald
import java.io.File

/**
 * Transfers screen separated cleanly into two independent tabs:
 *  - Incoming Files (received from peers)
 *  - Outgoing Files (sent to peers)
 * Supports direct in-app image/video viewing and accurate FileProvider document opening.
 */
@Composable
fun TransfersScreen(
    transfers: List<FileTransferEntity>,
    peers: List<PeerEntity>,
    onCancelTransfer: (String) -> Unit,
    onRetryTransfer: (String) -> Unit,
    onOpenMediaViewer: (MediaViewerTarget) -> Unit = {},
    onOpenFailed: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val peerById = remember(peers) { peers.associateBy { it.peerId } }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Incoming, 1 = Outgoing

    val incomingTransfers = remember(transfers) {
        transfers.filter { it.direction == TransferDirection.INCOMING }
    }
    val outgoingTransfers = remember(transfers) {
        transfers.filter { it.direction == TransferDirection.OUTGOING }
    }
    val activeList = if (selectedTab == 0) incomingTransfers else outgoingTransfers
    val activeBytes = remember(activeList) { activeList.sumOf { it.totalSize } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .topSafeAreaPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MinimalScreenHeader(
            title = "Transfers",
            subtitle = "Incoming ${incomingTransfers.size} • Outgoing ${outgoingTransfers.size} • Local only"
        )

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = CyanAccent
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    modifier = Modifier.testTag("transfers_tab_incoming"),
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.ArrowDownward, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Incoming (${incomingTransfers.size})",
                                maxLines = 1,
                                fontWeight = if (selectedTab == 0) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    modifier = Modifier.testTag("transfers_tab_outgoing"),
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Outgoing (${outgoingTransfers.size})",
                                maxLines = 1,
                                fontWeight = if (selectedTab == 1) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                )
            }
        }

        if (activeList.isNotEmpty()) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (selectedTab == 0) "Incoming Files" else "Outgoing Files",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selectedTab == 0) VerifiedEmerald else CyanAccent
                    )
                    Text(
                        text = "${activeList.size} file${if (activeList.size == 1) "" else "s"} • ${formatFileSizeLabel(activeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (activeList.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularLedRing(
                        size = 84.dp,
                        ringWidth = 2.dp,
                        accentColor = if (selectedTab == 0) VerifiedEmerald else ElectricBlue,
                        isActive = false
                    ) {
                        Icon(
                            imageVector = if (selectedTab == 0) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                            contentDescription = null,
                            tint = if (selectedTab == 0) VerifiedEmerald else CyanAccent,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = if (selectedTab == 0) "No incoming files yet" else "No outgoing files yet",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (selectedTab == 0) "Files, voice notes, photos, and videos received from peers appear here."
                        else "Photos, videos, voice notes, and documents you send appear here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                items(activeList, key = { it.transferId }) { transfer ->
                    val peerName = peerById[transfer.peerId]?.displayTitle ?: transfer.peerId.take(8)
                    val dirLabel = if (transfer.direction == TransferDirection.OUTGOING) "To $peerName" else "From $peerName"
                    val isImage = transfer.mimeType.startsWith("image/")
                    val isVideo = transfer.mimeType.startsWith("video/")
                    val isAudio = transfer.mimeType.startsWith("audio/")

                    val statusColor = when (transfer.status) {
                        TransferStatus.COMPLETED -> VerifiedEmerald
                        TransferStatus.FAILED, TransferStatus.CANCELLED -> MaterialTheme.colorScheme.error
                        TransferStatus.TRANSFERRING -> CyanAccent
                        else -> RelayAmber
                    }
                    val mediaIcon = when {
                        isImage -> Icons.Default.Image
                        isVideo -> Icons.Default.Videocam
                        isAudio -> Icons.Default.Audiotrack
                        else -> Icons.Default.Description
                    }
                    val localFile = transfer.localFilePath?.let { File(it.substringBefore('?')) }
                    val fileReady = transfer.status == TransferStatus.COMPLETED && localFile?.exists() == true

                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (isImage && localFile?.exists() == true) {
                                    AsyncImage(
                                        model = localFile,
                                        contentDescription = transfer.fileName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                } else {
                                    CircularLedRing(
                                        size = 46.dp,
                                        ringWidth = 1.6.dp,
                                        accentColor = statusColor,
                                        isActive = transfer.status == TransferStatus.TRANSFERRING,
                                        showSoftGlow = transfer.status == TransferStatus.TRANSFERRING,
                                        coreColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        Icon(
                                            mediaIcon,
                                            contentDescription = null,
                                            tint = statusColor,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = transfer.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$dirLabel • ${formatFileSizeLabel(transfer.totalSize)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                LedStatusPill(
                                    label = when (transfer.status) {
                                        TransferStatus.COMPLETED -> "DONE"
                                        TransferStatus.TRANSFERRING -> "${transfer.progressPercent}%"
                                        TransferStatus.PENDING_ACCEPTANCE -> "WAIT"
                                        TransferStatus.CANCELLED -> "STOP"
                                        TransferStatus.FAILED -> "FAIL"
                                        else -> transfer.status.name
                                    },
                                    color = statusColor,
                                    isPulsing = transfer.status == TransferStatus.TRANSFERRING
                                )
                            }

                            if (transfer.status == TransferStatus.TRANSFERRING) {
                                LinearProgressIndicator(
                                    progress = { transfer.progressPercent / 100f },
                                    color = CyanAccent,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                )
                                Text(
                                    text = "${transfer.verifiedChunks}/${transfer.totalChunks} chunks • ${transfer.speedBytesPerSec / 1024L} KB/s",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (!transfer.errorMessage.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Error,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = transfer.errorMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (transfer.status == TransferStatus.TRANSFERRING || transfer.status == TransferStatus.PENDING_ACCEPTANCE) {
                                    OutlinedButton(
                                        onClick = { onCancelTransfer(transfer.transferId) },
                                        shape = CircleShape
                                    ) {
                                        Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Cancel")
                                    }
                                }
                                if (transfer.status == TransferStatus.FAILED || transfer.status == TransferStatus.CANCELLED) {
                                    OutlinedButton(
                                        onClick = { onRetryTransfer(transfer.transferId) },
                                        shape = CircleShape
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Retry")
                                    }
                                }
                                if (fileReady && localFile != null) {
                                    OutlinedButton(
                                        shape = CircleShape,
                                        onClick = {
                                            if (isImage || isVideo) {
                                                onOpenMediaViewer(
                                                    MediaViewerTarget(
                                                        filePath = localFile.absolutePath,
                                                        fileName = transfer.fileName,
                                                        mimeType = transfer.mimeType,
                                                        isVideo = isVideo,
                                                        fileSize = transfer.totalSize
                                                    )
                                                )
                                            } else {
                                                val ok = openLocalFileExternally(
                                                    context = context,
                                                    filePath = localFile.absolutePath,
                                                    fileName = transfer.fileName,
                                                    fallbackMime = transfer.mimeType
                                                )
                                                if (!ok) onOpenFailed("No compatible app found to open ${transfer.fileName}")
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (isVideo) Icons.Default.PlayArrow else Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (isImage) "View" else if (isVideo) "Play" else "Open")
                                    }
                                }
                                if (transfer.status == TransferStatus.COMPLETED) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = "SHA-256 verified",
                                        tint = VerifiedEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Verified",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = VerifiedEmerald
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
