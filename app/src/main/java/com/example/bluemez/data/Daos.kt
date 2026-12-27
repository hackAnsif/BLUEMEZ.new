package com.example.bluemez.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PeerDao {
    @Query("SELECT * FROM peers ORDER BY isFriend DESC, lastSeenAt DESC")
    fun observeAllPeers(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE isFriend = 1 ORDER BY lastConnectedAt DESC, lastSeenAt DESC")
    fun observeFriends(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE peerId = :peerId LIMIT 1")
    fun observePeer(peerId: String): Flow<PeerEntity?>

    @Query("SELECT * FROM peers WHERE peerId = :peerId LIMIT 1")
    suspend fun getPeer(peerId: String): PeerEntity?

    @Query("SELECT * FROM peers")
    suspend fun getAllPeers(): List<PeerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPeer(peer: PeerEntity)

    @Query("UPDATE peers SET customName = :customName WHERE peerId = :peerId")
    suspend fun updateCustomName(peerId: String, customName: String?)

    @Query("UPDATE peers SET trustStatus = :status WHERE peerId = :peerId")
    suspend fun updateTrustStatus(peerId: String, status: TrustStatus)

    @Query("UPDATE peers SET isFriend = :isFriend WHERE peerId = :peerId")
    suspend fun updateFriendStatus(peerId: String, isFriend: Boolean)

    @Query(
        "UPDATE peers SET connectivityStatus = :status, hopCount = :hopCount, nextHopPeerId = :nextHop, routePath = :routePath, lastSeenAt = :lastSeenAt WHERE peerId = :peerId"
    )
    suspend fun updateRouteState(
        peerId: String,
        status: PeerConnectivityStatus,
        hopCount: Int,
        nextHop: String?,
        routePath: String,
        lastSeenAt: Long
    )

    @Query("UPDATE peers SET connectivityStatus = 'OFFLINE', hopCount = -1, nextHopPeerId = NULL, routePath = ''")
    suspend fun resetAllConnectivity()

    @Query("DELETE FROM peers WHERE peerId = :peerId")
    suspend fun deletePeer(peerId: String)

    @Query("DELETE FROM peers")
    suspend fun deleteAllPeers()
}

data class ConversationSummaryRow(
    val conversationPeerId: String,
    val lastBody: String,
    val lastTimestamp: Long,
    val lastStatus: MessageStatus,
    val lastIsOutgoing: Boolean,
    val unreadCount: Int
)

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationPeerId = :peerId ORDER BY createdAt ASC, rowid ASC")
    fun observeMessagesForPeer(peerId: String): Flow<List<MessageEntity>>

    @Query("SELECT MAX(createdAt) FROM messages WHERE conversationPeerId = :peerId")
    suspend fun getLatestTimestampForConversation(peerId: String): Long?

    @Query(
        """
        SELECT m.conversationPeerId AS conversationPeerId,
               m.body AS lastBody,
               m.createdAt AS lastTimestamp,
               m.status AS lastStatus,
               m.isOutgoing AS lastIsOutgoing,
               (SELECT COUNT(*) FROM messages u WHERE u.conversationPeerId = m.conversationPeerId AND u.isOutgoing = 0 AND u.isReadLocally = 0) AS unreadCount
        FROM messages m
        INNER JOIN (
            SELECT m2.conversationPeerId, MAX(m2.rowid) AS maxRowId
            FROM messages m2
            INNER JOIN (
                SELECT conversationPeerId, MAX(createdAt) AS maxTs
                FROM messages
                GROUP BY conversationPeerId
            ) latestTs ON m2.conversationPeerId = latestTs.conversationPeerId AND m2.createdAt = latestTs.maxTs
            GROUP BY m2.conversationPeerId
        ) latest ON m.rowid = latest.maxRowId
        ORDER BY m.createdAt DESC, m.rowid DESC
        """
    )
    fun observeConversationSummaries(): Flow<List<ConversationSummaryRow>>

    @Query("SELECT * FROM messages WHERE messageId = :messageId LIMIT 1")
    suspend fun getMessage(messageId: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE conversationPeerId = :peerId AND (status = 'PENDING' OR status = 'QUEUED_FOR_RELAY' OR status = 'FAILED') ORDER BY createdAt ASC, rowid ASC")
    suspend fun getPendingOutgoingForPeer(peerId: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE status = 'PENDING' OR status = 'QUEUED_FOR_RELAY' ORDER BY createdAt ASC, rowid ASC")
    suspend fun getAllQueuedOutgoing(): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: MessageEntity)

    @Query("UPDATE messages SET status = :status, updatedAt = :updatedAt, routeSummary = :routeSummary WHERE messageId = :messageId")
    suspend fun updateMessageStatus(messageId: String, status: MessageStatus, updatedAt: Long, routeSummary: String)

    @Query("UPDATE messages SET status = :status, updatedAt = :updatedAt WHERE messageId = :messageId")
    suspend fun updateMessageStatusOnly(messageId: String, status: MessageStatus, updatedAt: Long)

    @Query("UPDATE messages SET reaction = :reaction, updatedAt = :updatedAt WHERE messageId = :messageId")
    suspend fun updateReaction(messageId: String, reaction: String?, updatedAt: Long)

    @Query("UPDATE messages SET isReadLocally = 1 WHERE conversationPeerId = :peerId AND isOutgoing = 0 AND isReadLocally = 0")
    suspend fun markConversationRead(peerId: String)

    @Query("SELECT messageId FROM messages WHERE conversationPeerId = :peerId AND isOutgoing = 0 AND isReadLocally = 0")
    suspend fun getUnreadIncomingMessageIds(peerId: String): List<String>

    @Query("DELETE FROM messages WHERE messageId = :messageId")
    suspend fun deleteMessage(messageId: String)

    @Query("DELETE FROM messages WHERE conversationPeerId = :peerId")
    suspend fun deleteConversation(peerId: String)

    @Query("DELETE FROM messages")
    suspend fun deleteAllMessages()
}

@Dao
interface RelayQueueDao {
    @Query("SELECT * FROM relay_queue ORDER BY createdAt DESC")
    fun observeRelayQueue(): Flow<List<RelayQueueEntity>>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM relay_queue WHERE status IN ('QUEUED', 'FORWARDED_AWAITING_ACK')")
    fun observeActiveRelayStorageBytes(): Flow<Long>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM relay_queue WHERE status IN ('QUEUED', 'FORWARDED_AWAITING_ACK')")
    suspend fun getActiveRelayStorageBytes(): Long

    @Query("SELECT * FROM relay_queue WHERE status = 'QUEUED' AND expiresAt > :now AND nextRetryAt <= :now ORDER BY createdAt ASC")
    suspend fun getEligibleRelayItems(now: Long): List<RelayQueueEntity>

    @Query("SELECT * FROM relay_queue WHERE recipientId = :recipientId AND status IN ('QUEUED', 'FORWARDED_AWAITING_ACK') AND expiresAt > :now ORDER BY createdAt ASC")
    suspend fun getPendingItemsForRecipient(recipientId: String, now: Long): List<RelayQueueEntity>

    @Query("SELECT * FROM relay_queue WHERE packetId = :packetId LIMIT 1")
    suspend fun getRelayItem(packetId: String): RelayQueueEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRelayItem(item: RelayQueueEntity): Long

    @Query("UPDATE relay_queue SET status = :status, retryCount = :retryCount, nextRetryAt = :nextRetryAt WHERE packetId = :packetId")
    suspend fun updateRelayAttempt(packetId: String, status: RelayItemStatus, retryCount: Int, nextRetryAt: Long)

    @Query("UPDATE relay_queue SET status = 'QUEUED', nextRetryAt = :now WHERE recipientId = :recipientId AND status = 'FORWARDED_AWAITING_ACK' AND expiresAt > :now")
    suspend fun requeueAwaitingAckForRecipient(recipientId: String, now: Long): Int

    @Query("UPDATE relay_queue SET status = 'DELIVERED' WHERE messageId = :messageId OR packetId = :packetId")
    suspend fun markDelivered(packetId: String, messageId: String)

    @Query("UPDATE relay_queue SET status = 'EXPIRED' WHERE expiresAt <= :now AND status IN ('QUEUED', 'FORWARDED_AWAITING_ACK')")
    suspend fun expireOldItems(now: Long): Int

    @Query("DELETE FROM relay_queue WHERE status IN ('DELIVERED', 'EXPIRED', 'FAILED') AND createdAt < :olderThan")
    suspend fun pruneCompleted(olderThan: Long): Int

    @Query("DELETE FROM relay_queue")
    suspend fun clearAll()
}

@Dao
interface DeduplicationDao {
    @Query("SELECT EXISTS(SELECT 1 FROM deduplication_records WHERE packetId = :packetId)")
    suspend fun exists(packetId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(record: DeduplicationEntity): Long

    @Query("DELETE FROM deduplication_records WHERE expiresAt <= :now")
    suspend fun pruneExpired(now: Long)

    @Query("DELETE FROM deduplication_records")
    suspend fun clearAll()

    @Transaction
    suspend fun checkAndMarkSeen(packetId: String, now: Long, ttlMs: Long): Boolean {
        if (exists(packetId)) return false
        insert(DeduplicationEntity(packetId = packetId, seenAt = now, expiresAt = now + ttlMs))
        return true
    }
}

@Dao
interface FileTransferDao {
    @Query("SELECT * FROM file_transfers ORDER BY updatedAt DESC")
    fun observeAllTransfers(): Flow<List<FileTransferEntity>>

    @Query("SELECT * FROM file_transfers WHERE transferId = :transferId LIMIT 1")
    suspend fun getTransfer(transferId: String): FileTransferEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTransfer(transfer: FileTransferEntity)

    @Query("UPDATE file_transfers SET bytesTransferred = :bytesTransferred, verifiedChunks = :verifiedChunks, speedBytesPerSec = :speed, status = :status, updatedAt = :updatedAt WHERE transferId = :transferId")
    suspend fun updateProgress(
        transferId: String,
        bytesTransferred: Long,
        verifiedChunks: Int,
        speed: Long,
        status: TransferStatus,
        updatedAt: Long
    )

    @Query("UPDATE file_transfers SET status = :status, localFilePath = :localFilePath, errorMessage = :errorMessage, updatedAt = :updatedAt WHERE transferId = :transferId")
    suspend fun updateStatus(
        transferId: String,
        status: TransferStatus,
        localFilePath: String?,
        errorMessage: String?,
        updatedAt: Long
    )

    @Query("DELETE FROM file_transfers WHERE transferId = :transferId")
    suspend fun deleteTransfer(transferId: String)

    @Query("DELETE FROM file_transfers")
    suspend fun clearAll()
}
