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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.bluemez.data.FileTransferEntity
import com.example.bluemez.data.PeerEntity
import com.example.bluemez.data.TransferDirection
import com.example.bluemez.data.TransferStatus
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
    val peerById = peers.associateBy { it.peerId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text = "Encrypted Transfers", style = MaterialTheme.typography.headlineMedium)
        Text(
            text = "Streaming chunked images, videos, and documents verified with SHA-256.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (transfers.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.SwapVert, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Text("No file transfers yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Open any chat and attach a photo, video, or PDF document.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(transfers, key = { it.transferId }) { transfer ->
                    val peerName = peerById[transfer.peerId]?.displayTitle ?: transfer.peerId.take(8)
                    val dirLabel = when (transfer.direction) {
                        TransferDirection.OUTGOING -> "Sending to $peerName"
                        TransferDirection.INCOMING -> "Receiving from $peerName"
                        TransferDirection.RELAY -> "Relaying for $peerName"
                    }

                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = transfer.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = dirLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusPill(
                                    label = transfer.status.name,
                                    color = when (transfer.status) {
                                        TransferStatus.COMPLETED -> VerifiedEmerald
                                        TransferStatus.FAILED, TransferStatus.CANCELLED -> MaterialTheme.colorScheme.error
                                        TransferStatus.TRANSFERRING -> CyanAccent
                                        else -> RelayAmber
                                    }
                                )
                            }

                            LinearProgressIndicator(
                                progress = { transfer.progressPercent / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )

                            val speedKb = transfer.speedBytesPerSec / 1024L
                            Text(
                                text = "${transfer.progressPercent}% • ${transfer.verifiedChunks}/${transfer.totalChunks} chunks • ${speedKb} KB/s • SHA-256 ${transfer.sha256Hex.take(12)}...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (!transfer.errorMessage.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Error,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = transfer.errorMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (transfer.status == TransferStatus.TRANSFERRING || transfer.status == TransferStatus.PENDING_ACCEPTANCE) {
                                    OutlinedButton(onClick = { onCancelTransfer(transfer.transferId) }) {
                                        Icon(Icons.Default.Cancel, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Cancel")
                                    }
                                }
                                if (transfer.status == TransferStatus.FAILED || transfer.status == TransferStatus.CANCELLED) {
                                    OutlinedButton(onClick = { onRetryTransfer(transfer.transferId) }) {
                                        Icon(Icons.Default.Refresh, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Retry")
                                    }
                                }
                                if (transfer.status == TransferStatus.COMPLETED && !transfer.localFilePath.isNullOrBlank()) {
                                    OutlinedButton(onClick = {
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
                                    }) {
                                        Icon(Icons.Default.OpenInNew, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Open")
                                    }
                                }
                                if (transfer.status == TransferStatus.COMPLETED) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = "Integrity verified",
                                        tint = VerifiedEmerald,
                                        modifier = Modifier.align(Alignment.CenterVertically)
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
