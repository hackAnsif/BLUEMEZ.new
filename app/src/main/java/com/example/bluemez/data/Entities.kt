package com.example.bluemez.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TrustStatus {
    UNVERIFIED,
    TRUSTED,
    KEY_CHANGED,
    REVOKED
}

enum class PeerConnectivityStatus {
    DIRECTLY_CONNECTED,
    REACHABLE_ONE_RELAY,
    REACHABLE_MULTI_RELAY,
    TEMPORARILY_UNREACHABLE,
    OFFLINE,
    ROUTE_UNAVAILABLE
}

@Entity(tableName = "peers")
data class PeerEntity(
    @PrimaryKey val peerId: String,
    val deviceName: String,
    val customName: String? = null,
    val bluetoothAddress: String? = null,
    val signingPublicKeyBase64: String,
    val agreementPublicKeyBase64: String,
    val fingerprint: String,
    val trustStatus: TrustStatus = TrustStatus.UNVERIFIED,
    val isFriend: Boolean = false,
    val connectivityStatus: PeerConnectivityStatus = PeerConnectivityStatus.OFFLINE,
    val hopCount: Int = -1,
    val nextHopPeerId: String? = null,
    val routePath: String = "", // Comma-separated peer IDs from local -> target
    val relayEnabled: Boolean = true,
    val lastSeenAt: Long = 0L,
    val lastConnectedAt: Long = 0L
) {
    val displayTitle: String
        get() = customName?.takeIf { it.isNotBlank() } ?: deviceName.ifBlank { "Peer ${peerId.take(6)}" }
}

enum class MessageStatus {
    PENDING,
    QUEUED_FOR_RELAY,
    SENDING,
    FORWARDED_TO_NEXT_HOP,
    DELIVERED,
    READ,
    FAILED
}

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["conversationPeerId", "createdAt"]),
        Index(value = ["status"])
    ]
)
data class MessageEntity(
    @PrimaryKey val messageId: String,
    val conversationPeerId: String,
    val senderId: String,
    val recipientId: String,
    val body: String,
    val replyToMessageId: String? = null,
    val replyToPreview: String? = null,
    val reaction: String? = null,
    val attachmentTransferId: String? = null,
    val attachmentType: String? = null,
    val attachmentName: String? = null,
    val attachmentPath: String? = null,
    val attachmentSize: Long = 0L,
    val status: MessageStatus,
    val isOutgoing: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val hopCount: Int = 0,
    val routeSummary: String = "",
    val isReadLocally: Boolean = false
)

enum class RelayItemStatus {
    QUEUED,
    FORWARDED_AWAITING_ACK,
    DELIVERED,
    EXPIRED,
    FAILED
}

@Entity(
    tableName = "relay_queue",
    indices = [
        Index(value = ["recipientId", "status"]),
        Index(value = ["expiresAt"])
    ]
)
data class RelayQueueEntity(
    @PrimaryKey val packetId: String,
    val messageId: String,
    val senderId: String,
    val recipientId: String,
    val packetType: String,
    val encodedPacket: ByteArray, // Strictly opaque encrypted packet bytes - never plaintext
    val sizeBytes: Long,
    val hopCount: Int,
    val ttl: Int,
    val createdAt: Long,
    val expiresAt: Long,
    val nextRetryAt: Long,
    val retryCount: Int = 0,
    val status: RelayItemStatus = RelayItemStatus.QUEUED
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RelayQueueEntity) return false
        return packetId == other.packetId
    }

    override fun hashCode(): Int = packetId.hashCode()
}

@Entity(
    tableName = "deduplication_records",
    indices = [Index(value = ["expiresAt"])]
)
data class DeduplicationEntity(
    @PrimaryKey val packetId: String,
    val seenAt: Long,
    val expiresAt: Long
)

enum class TransferDirection {
    OUTGOING,
    INCOMING,
    RELAY
}

enum class TransferStatus {
    PENDING_ACCEPTANCE,
    TRANSFERRING,
    PAUSED,
    RELAYING,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Entity(
    tableName = "file_transfers",
    indices = [Index(value = ["peerId", "createdAt"])]
)
data class FileTransferEntity(
    @PrimaryKey val transferId: String,
    val peerId: String,
    val direction: TransferDirection,
    val fileName: String,
    val mimeType: String,
    val totalSize: Long,
    val bytesTransferred: Long,
    val chunkSize: Int,
    val totalChunks: Int,
    val verifiedChunks: Int,
    val sha256Hex: String,
    val localFilePath: String? = null,
    val tempEncryptedPath: String? = null,
    val status: TransferStatus,
    val errorMessage: String? = null,
    val speedBytesPerSec: Long = 0L,
    val createdAt: Long,
    val updatedAt: Long
) {
    val progressPercent: Int
        get() = if (totalSize <= 0L) 0 else ((bytesTransferred * 100L) / totalSize).toInt().coerceIn(0, 100)
}
