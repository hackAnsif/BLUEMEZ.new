package com.example.bluemez.ui.screens

import android.content.Intent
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
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.bluemez.data.FileTransferEntity
import com.example.bluemez.data.PeerEntity
import com.example.bluemez.data.TransferDirection
import com.example.bluemez.data.TransferStatus
import com.example.bluemez.ui.components.CircularLedRing
import com.example.bluemez.ui.components.LedStatusPill
import com.example.bluemez.ui.components.MinimalScreenHeader
import com.example.bluemez.ui.components.topSafeAreaPadding
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.RelayAmber
import com.example.ui.theme.VerifiedEmerald
import java.io.File

@Composable
fun TransfersScreen(
    transfers: List<FileTransferEntity>,
    peers: List<PeerEntity>,
    onCancelTransfer: (String) -> Unit,
    onRetryTransfer: (String) -> Unit
) {
    val context = LocalContext.current
    val peerById = remember(peers) { peers.associateBy { it.peerId } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .topSafeAreaPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MinimalScreenHeader(
            title = "Transfers",
            subtitle = if (transfers.isEmpty()) "Encrypted chunked media" else "${transfers.size} item${if (transfers.size == 1) "" else "s"} • SHA-256 verified"
        )

        if (transfers.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularLedRing(
                        size = 84.dp,
                        ringWidth = 2.dp,
                        accentColor = CyanAccent,
                        isActive = false
                    ) {
                        Icon(
                            Icons.Default.SwapVert,
                            contentDescription = null,
                            tint = CyanAccent,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text("No transfers yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Attach photos, videos, or documents inside any chat.",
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
                items(transfers, key = { it.transferId }) { transfer ->
                    val peerName = peerById[transfer.peerId]?.displayTitle ?: transfer.peerId.take(8)
                    val dirLabel = when (transfer.direction) {
                        TransferDirection.OUTGOING -> "To $peerName"
                        TransferDirection.INCOMING -> "From $peerName"
                        TransferDirection.RELAY -> "Relay • $peerName"
                    }
                    val statusColor = when (transfer.status) {
                        TransferStatus.COMPLETED -> VerifiedEmerald
                        TransferStatus.FAILED, TransferStatus.CANCELLED -> MaterialTheme.colorScheme.error
                        TransferStatus.TRANSFERRING -> CyanAccent
                        else -> RelayAmber
                    }
                    val mediaIcon = when {
                        transfer.mimeType.startsWith("image/") -> Icons.Default.Image
                        transfer.mimeType.startsWith("video/") -> Icons.Default.Videocam
                        else -> Icons.Default.Description
                    }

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
                                CircularLedRing(
                                    size = 44.dp,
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
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = transfer.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$dirLabel • ${(transfer.totalSize / 1024).coerceAtLeast(1)} KB",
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
                                if (transfer.status == TransferStatus.COMPLETED && !transfer.localFilePath.isNullOrBlank()) {
                                    OutlinedButton(
                                        shape = CircleShape,
                                        onClick = {
                                            val f = File(transfer.localFilePath)
                                            if (f.exists()) {
                                                runCatching {
                                                    val uri = FileProvider.getUriForFile(
                                                        context,
                                                        "${context.packageName}.fileprovider",
                                                        f
                                                    )
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW).apply {
                                                            setDataAndType(uri, transfer.mimeType)
                                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Open")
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
