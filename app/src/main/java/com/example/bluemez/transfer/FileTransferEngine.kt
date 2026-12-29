package com.example.bluemez.transfer

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import android.util.Base64
import com.example.bluemez.crypto.CryptoEngine
import com.example.bluemez.crypto.IdentityKeyPairBundle
import com.example.bluemez.data.BlueMezSettings
import com.example.bluemez.data.FileTransferDao
import com.example.bluemez.data.FileTransferEntity
import com.example.bluemez.data.MessageDao
import com.example.bluemez.data.MessageEntity
import com.example.bluemez.data.MessageStatus
import com.example.bluemez.data.PeerDao
import com.example.bluemez.data.TrustStatus
import com.example.bluemez.data.TransferDirection
import com.example.bluemez.data.TransferStatus
import com.example.bluemez.mesh.MeshEvent
import com.example.bluemez.mesh.MeshRouter
import com.example.bluemez.protocol.MeshPacket
import com.example.bluemez.protocol.PacketType
import com.example.bluemez.protocol.PayloadCodecs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Streaming, Chunked, End-to-End Encrypted File Transfer Engine.
 *
 * - Optimizes oversized images (downscaling, EXIF rotation, WebP/JPEG compression,
 *   lightweight preview thumbnails) before Bluetooth transmission.
 * - Encrypts bounded 64 KB chunks (wire-compatible with older chunk sizes) using
 *   ECDH+HKDF session keys and AES-256-GCM.
 * - Uses a persistent buffered output stream on receipt and throttled DB progress writes
 *   to maximize Bluetooth RFCOMM throughput without UI stalls.
 * - Verifies final SHA-256 digest before finalizing received files or marking COMPLETED.
 * - Supports cancellation, resume from verified chunk offset, and multi-hop relay forwarding.
 */
class FileTransferEngine(
    private val context: Context,
    private val localIdentity: IdentityKeyPairBundle,
    private val peerDao: PeerDao,
    private val messageDao: MessageDao,
    private val fileTransferDao: FileTransferDao,
    private val meshRouter: MeshRouter,
    private val settingsProvider: suspend () -> BlueMezSettings,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val mediaDir = File(context.filesDir, "media").apply { mkdirs() }
    private val tempDir = File(context.filesDir, "transfer_tmp").apply { mkdirs() }
    private val thumbsDir = File(context.filesDir, "thumbs").apply { mkdirs() }

    companion object {
        private const val PROGRESS_UPDATE_INTERVAL_MS = 220L
        private const val FLUSH_EVERY_N_CHUNKS = 4
        private const val MAX_CHUNK_SEND_ATTEMPTS = 3
    }

    private data class IncomingSession(
        val transferId: String,
        val senderId: String,
        val sessionKey: ByteArray,
        val fileName: String,
        val mimeType: String,
        val totalSize: Long,
        val totalChunks: Int,
        val expectedSha256: String,
        val tempFile: File,
        var nextExpectedChunk: Int,
        var bytesWritten: Long,
        val startedAt: Long,
        var outputStream: BufferedOutputStream? = null,
        var lastProgressDbUpdateAt: Long = 0L,
        var chunksSinceFlush: Int = 0
    ) {
        fun closeStreamSafely(flush: Boolean = true) {
            runCatching {
                if (flush) outputStream?.flush()
                outputStream?.close()
            }
            outputStream = null
        }
    }

    private data class OutgoingSession(
        val transferId: String,
        val recipientId: String,
        val sourceFile: File,
        val sessionKey: ByteArray,
        val metadata: PayloadCodecs.TransferMetadataPayload,
        val job: Job? = null
    )

    private val incomingSessions = ConcurrentHashMap<String, IncomingSession>()
    private val outgoingSessions = ConcurrentHashMap<String, OutgoingSession>()
    private val cancelledTransfers = ConcurrentHashMap.newKeySet<String>()

    init {
        meshRouter.events
            .onEach { event ->
                if (event is MeshEvent.TransferPacketArrived) {
                    handleIncomingTransferPacket(event.packet)
                }
            }
            .launchIn(scope)
    }

    suspend fun sendUriToPeer(peerId: String, uri: Uri): Result<FileTransferEntity> = withContext(Dispatchers.IO) {
        val peer = peerDao.getPeer(peerId)
            ?: return@withContext Result.failure(IllegalArgumentException("Unknown peer"))
        if (peer.trustStatus == TrustStatus.REVOKED || peer.trustStatus == TrustStatus.KEY_CHANGED) {
            return@withContext Result.failure(IllegalStateException("Verify peer trust before sending files"))
        }

        val resolver = context.contentResolver
        val rawMime = resolver.getType(uri) ?: "application/octet-stream"
        val category = FileValidation.categorizeMime(rawMime)
            ?: return@withContext Result.failure(IllegalArgumentException("Unsupported file type: $rawMime"))

        var rawName = "attachment"
        var reportedSize = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) rawName = cursor.getString(nameIdx) ?: rawName
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) reportedSize = cursor.getLong(sizeIdx)
            }
        }

        val transferId = UUID.randomUUID().toString()
        val settings = settingsProvider()
        val maxAllowedBytes = when (category) {
            FileValidation.MediaCategory.IMAGE -> settings.maxImageSizeMb
            FileValidation.MediaCategory.VIDEO -> settings.maxVideoSizeMb
            FileValidation.MediaCategory.AUDIO -> 25
            FileValidation.MediaCategory.DOCUMENT -> settings.maxDocumentSizeMb
        }.toLong() * 1024L * 1024L

        if (!hasEnoughStorage(maxOf(reportedSize, 1024L * 1024L))) {
            return@withContext Result.failure(IllegalStateException("Insufficient device storage to stage file"))
        }

        // For images, resize oversized camera photos, rotate via EXIF, compress to WebP/JPEG, and build preview thumbnail
        var safeName = FileValidation.sanitizeFilename(rawName)
        var effectiveMime = rawMime
        val stagedFile: File
        var actualSize: Long
        var sha256Hex: String

        val optimizedImage = if (category == FileValidation.MediaCategory.IMAGE) {
            ImageOptimizer.optimizeForTransfer(
                context = context,
                uri = uri,
                rawFileName = rawName,
                rawMimeType = rawMime,
                outputDir = tempDir,
                thumbsDir = thumbsDir,
                transferId = transferId
            )
        } else null

        if (optimizedImage != null) {
            stagedFile = optimizedImage.optimizedFile
            safeName = optimizedImage.fileName
            effectiveMime = optimizedImage.mimeType
            actualSize = optimizedImage.optimizedSizeBytes
            if (actualSize > maxAllowedBytes) {
                stagedFile.delete()
                return@withContext Result.failure(
                    IllegalArgumentException("Optimized image exceeds limit (${maxAllowedBytes / (1024 * 1024)} MB)")
                )
            }
            sha256Hex = computeFileSha256Hex(stagedFile)
        } else {
            if (reportedSize > maxAllowedBytes) {
                return@withContext Result.failure(
                    IllegalArgumentException("File exceeds configured ${category.name.lowercase()} limit (${maxAllowedBytes / (1024 * 1024)} MB)")
                )
            }
            stagedFile = File(tempDir, "out_${transferId}_$safeName")
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            val buffer = ByteArray(FileValidation.DEFAULT_CHUNK_SIZE_BYTES)
            try {
                resolver.openInputStream(uri)?.use { input ->
                    BufferedOutputStream(FileOutputStream(stagedFile), FileValidation.DEFAULT_CHUNK_SIZE_BYTES).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            copied += read
                            if (copied > maxAllowedBytes) {
                                stagedFile.delete()
                                return@withContext Result.failure(
                                    IllegalArgumentException("File exceeds size limit (${maxAllowedBytes / (1024 * 1024)} MB)")
                                )
                            }
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                } ?: return@withContext Result.failure(IllegalStateException("Unable to open selected file"))
            } catch (e: Exception) {
                stagedFile.delete()
                return@withContext Result.failure(e)
            }
            actualSize = copied
            sha256Hex = digest.digest().joinToString("") { "%02x".format(it) }
        }

        if (actualSize <= 0L) {
            stagedFile.delete()
            return@withContext Result.failure(IllegalArgumentException("Selected file is empty"))
        }

        val chunkSize = FileValidation.DEFAULT_CHUNK_SIZE_BYTES
        val totalChunks = ((actualSize + chunkSize - 1) / chunkSize).toInt()
        val recipientAgrPub = Base64.decode(peer.agreementPublicKeyBase64, Base64.NO_WRAP)

        val (sessionKey, ephPub, keySig) = CryptoEngine.deriveTransferSessionKeySender(
            senderIdentity = localIdentity,
            recipientId = peerId,
            recipientAgreementPubKey = recipientAgrPub,
            transferId = transferId
        )

        val metadata = PayloadCodecs.TransferMetadataPayload(
            transferId = transferId,
            fileName = safeName,
            mimeType = effectiveMime,
            totalSize = actualSize,
            chunkSize = chunkSize,
            totalChunks = totalChunks,
            sha256Hex = sha256Hex,
            ephemeralPublicKey = ephPub,
            keySignature = keySig
        )

        val now = System.currentTimeMillis()
        val transferEntity = FileTransferEntity(
            transferId = transferId,
            peerId = peerId,
            direction = TransferDirection.OUTGOING,
            fileName = safeName,
            mimeType = effectiveMime,
            totalSize = actualSize,
            bytesTransferred = 0L,
            chunkSize = chunkSize,
            totalChunks = totalChunks,
            verifiedChunks = 0,
            sha256Hex = sha256Hex,
            localFilePath = stagedFile.absolutePath,
            status = TransferStatus.TRANSFERRING,
            createdAt = now,
            updatedAt = now
        )
        fileTransferDao.upsertTransfer(transferEntity)

        val orderedTs = meshRouter.nextMonotonicTimestamp(peerId)
        // Create chat attachment message immediately in SENDING state
        messageDao.upsertMessage(
            MessageEntity(
                messageId = "att-$transferId",
                conversationPeerId = peerId,
                senderId = localIdentity.peerId,
                recipientId = peerId,
                body = "${category.name.lowercase().replaceFirstChar { it.uppercase() }}: $safeName",
                attachmentTransferId = transferId,
                attachmentType = category.name,
                attachmentName = safeName,
                attachmentPath = stagedFile.absolutePath,
                attachmentSize = actualSize,
                status = MessageStatus.SENDING,
                isOutgoing = true,
                createdAt = orderedTs,
                updatedAt = now,
                isReadLocally = true
            )
        )

        val job = scope.launch {
            streamOutgoingChunks(
                peerId = peerId,
                sourceFile = stagedFile,
                sessionKey = sessionKey,
                metadata = metadata,
                startFromChunk = 0
            )
        }
        outgoingSessions[transferId] = OutgoingSession(
            transferId = transferId,
            recipientId = peerId,
            sourceFile = stagedFile,
            sessionKey = sessionKey,
            metadata = metadata,
            job = job
        )

        Result.success(transferEntity)
    }

    /**
     * Sends an already-created local file (such as a recorded voice message .m4a) over the
     * existing ECDH + AES-256-GCM chunked Bluetooth transfer pipeline.
     */
    suspend fun sendLocalFileToPeer(
        peerId: String,
        localFile: File,
        mimeType: String,
        category: FileValidation.MediaCategory,
        displayName: String = localFile.name,
        bodyLabel: String? = null
    ): Result<FileTransferEntity> = withContext(Dispatchers.IO) {
        val peer = peerDao.getPeer(peerId)
            ?: return@withContext Result.failure(IllegalArgumentException("Unknown peer"))
        if (peer.trustStatus == TrustStatus.REVOKED || peer.trustStatus == TrustStatus.KEY_CHANGED) {
            return@withContext Result.failure(IllegalStateException("Verify peer trust before sending files"))
        }
        if (!localFile.exists() || localFile.length() <= 0L) {
            return@withContext Result.failure(IllegalArgumentException("Recorded file is empty"))
        }

        val transferId = UUID.randomUUID().toString()
        val safeName = FileValidation.sanitizeFilename(displayName)
        val actualSize = localFile.length()
        val sha256Hex = computeFileSha256Hex(localFile)
        val chunkSize = FileValidation.DEFAULT_CHUNK_SIZE_BYTES
        val totalChunks = ((actualSize + chunkSize - 1) / chunkSize).toInt()
        val recipientAgrPub = Base64.decode(peer.agreementPublicKeyBase64, Base64.NO_WRAP)

        val (sessionKey, ephPub, keySig) = CryptoEngine.deriveTransferSessionKeySender(
            senderIdentity = localIdentity,
            recipientId = peerId,
            recipientAgreementPubKey = recipientAgrPub,
            transferId = transferId
        )

        val metadata = PayloadCodecs.TransferMetadataPayload(
            transferId = transferId,
            fileName = safeName,
            mimeType = mimeType,
            totalSize = actualSize,
            chunkSize = chunkSize,
            totalChunks = totalChunks,
            sha256Hex = sha256Hex,
            ephemeralPublicKey = ephPub,
            keySignature = keySig
        )

        val now = System.currentTimeMillis()
        val orderedTs = meshRouter.nextMonotonicTimestamp(peerId)
        val transferEntity = FileTransferEntity(
            transferId = transferId,
            peerId = peerId,
            direction = TransferDirection.OUTGOING,
            fileName = safeName,
            mimeType = mimeType,
            totalSize = actualSize,
            bytesTransferred = 0L,
            chunkSize = chunkSize,
            totalChunks = totalChunks,
            verifiedChunks = 0,
            sha256Hex = sha256Hex,
            localFilePath = localFile.absolutePath,
            status = TransferStatus.TRANSFERRING,
            createdAt = now,
            updatedAt = now
        )
        fileTransferDao.upsertTransfer(transferEntity)

        messageDao.upsertMessage(
            MessageEntity(
                messageId = "att-$transferId",
                conversationPeerId = peerId,
                senderId = localIdentity.peerId,
                recipientId = peerId,
                body = bodyLabel ?: "${category.name.lowercase().replaceFirstChar { it.uppercase() }}: $safeName",
                attachmentTransferId = transferId,
                attachmentType = category.name,
                attachmentName = safeName,
                attachmentPath = localFile.absolutePath,
                attachmentSize = actualSize,
                status = MessageStatus.SENDING,
                isOutgoing = true,
                createdAt = orderedTs,
                updatedAt = now,
                isReadLocally = true
            )
        )

        val job = scope.launch {
            streamOutgoingChunks(
                peerId = peerId,
                sourceFile = localFile,
                sessionKey = sessionKey,
                metadata = metadata,
                startFromChunk = 0
            )
        }
        outgoingSessions[transferId] = OutgoingSession(
            transferId = transferId,
            recipientId = peerId,
            sourceFile = localFile,
            sessionKey = sessionKey,
            metadata = metadata,
            job = job
        )

        Result.success(transferEntity)
    }

    private suspend fun streamOutgoingChunks(
        peerId: String,
        sourceFile: File,
        sessionKey: ByteArray,
        metadata: PayloadCodecs.TransferMetadataPayload,
        startFromChunk: Int
    ) {
        val transferId = metadata.transferId
        if (startFromChunk == 0) {
            val metaPacket = MeshPacket(
                type = PacketType.TRANSFER_METADATA,
                packetId = "tmeta-$transferId",
                senderId = localIdentity.peerId,
                recipientId = peerId,
                previousHopId = localIdentity.peerId,
                ttl = meshRouter.config.maxHopCount,
                payload = PayloadCodecs.encodeTransferMetadata(metadata)
            )
            meshRouter.transmitOrQueuePacket(metaPacket, transferId)
        }

        val startedAt = System.currentTimeMillis()
        var lastDbUpdate = 0L
        var bytesSent = startFromChunk.toLong() * metadata.chunkSize
        val chunkBuf = ByteArray(metadata.chunkSize)

        try {
            FileInputStream(sourceFile).use { fis ->
                val skipBytes = startFromChunk.toLong() * metadata.chunkSize
                if (skipBytes > 0) {
                    var remaining = skipBytes
                    while (remaining > 0) {
                        val skipped = fis.skip(remaining)
                        if (skipped <= 0) break
                        remaining -= skipped
                    }
                }

                for (chunkIdx in startFromChunk until metadata.totalChunks) {
                    if (cancelledTransfers.contains(transferId)) {
                        fileTransferDao.updateStatus(
                            transferId,
                            TransferStatus.CANCELLED,
                            sourceFile.absolutePath,
                            "Cancelled by user",
                            System.currentTimeMillis()
                        )
                        return
                    }

                    val read = readChunkFully(fis, chunkBuf)
                    if (read <= 0) break
                    val plainChunk = if (read == chunkBuf.size) chunkBuf else chunkBuf.copyOf(read)
                    val (iv, encryptedChunk) = CryptoEngine.encryptChunk(
                        sessionKey = sessionKey,
                        transferId = transferId,
                        chunkIndex = chunkIdx,
                        plainChunk = plainChunk
                    )

                    val chunkPacket = MeshPacket(
                        type = PacketType.FILE_CHUNK,
                        packetId = "tchk-$transferId-$chunkIdx",
                        senderId = localIdentity.peerId,
                        recipientId = peerId,
                        previousHopId = localIdentity.peerId,
                        ttl = meshRouter.config.maxHopCount,
                        payload = PayloadCodecs.encodeFileChunk(
                            PayloadCodecs.FileChunkPayload(
                                transferId = transferId,
                                chunkIndex = chunkIdx,
                                totalChunks = metadata.totalChunks,
                                iv = iv,
                                encryptedChunk = encryptedChunk
                            )
                        )
                    )

                    var sentOk = false
                    for (attempt in 1..MAX_CHUNK_SEND_ATTEMPTS) {
                        if (cancelledTransfers.contains(transferId)) break
                        sentOk = meshRouter.transmitOrQueuePacket(
                            chunkPacket,
                            transferId,
                            persistIfOffline = false
                        )
                        if (sentOk) break
                        kotlinx.coroutines.delay(160L * attempt)
                    }
                    if (!sentOk && !cancelledTransfers.contains(transferId)) {
                        // Fall back to relay queue only if link is genuinely unavailable so interrupted transfers can recover
                        meshRouter.transmitOrQueuePacket(chunkPacket, transferId, persistIfOffline = true)
                    }

                    bytesSent += read
                    val nowMs = System.currentTimeMillis()
                    val isFinalChunk = chunkIdx + 1 >= metadata.totalChunks
                    if (isFinalChunk || nowMs - lastDbUpdate >= PROGRESS_UPDATE_INTERVAL_MS) {
                        val elapsedSec = ((nowMs - startedAt).coerceAtLeast(200L)) / 1000.0
                        val speed = (bytesSent / elapsedSec).toLong()
                        fileTransferDao.updateProgress(
                            transferId = transferId,
                            bytesTransferred = bytesSent.coerceAtMost(metadata.totalSize),
                            verifiedChunks = chunkIdx + 1,
                            speed = speed,
                            status = TransferStatus.TRANSFERRING,
                            updatedAt = nowMs
                        )
                        lastDbUpdate = nowMs
                    }
                }
            }
            // Wait for recipient's SHA-256 verified TRANSFER_ACK before marking COMPLETED!
            messageDao.updateMessageStatusOnly("att-$transferId", MessageStatus.FORWARDED_TO_NEXT_HOP, System.currentTimeMillis())
        } catch (e: Exception) {
            fileTransferDao.updateStatus(
                transferId,
                TransferStatus.FAILED,
                sourceFile.absolutePath,
                e.message ?: "Stream transfer error",
                System.currentTimeMillis()
            )
            messageDao.updateMessageStatusOnly("att-$transferId", MessageStatus.FAILED, System.currentTimeMillis())
        }
    }

    private suspend fun handleIncomingTransferPacket(packet: MeshPacket) {
        when (packet.type) {
            PacketType.TRANSFER_METADATA -> handleTransferMetadata(packet)
            PacketType.FILE_CHUNK -> handleFileChunk(packet)
            PacketType.TRANSFER_ACK -> handleTransferAck(packet)
            PacketType.TRANSFER_RESUME -> handleTransferResume(packet)
            PacketType.TRANSFER_CANCEL -> handleTransferCancel(packet)
            else -> Unit
        }
    }

    private suspend fun handleTransferMetadata(packet: MeshPacket) {
        val meta = runCatching { PayloadCodecs.decodeTransferMetadata(packet.payload) }.getOrNull() ?: return
        val sender = peerDao.getPeer(packet.senderId) ?: return
        if (sender.trustStatus == TrustStatus.REVOKED || sender.trustStatus == TrustStatus.KEY_CHANGED) return
        if (!FileValidation.isSupportedMime(meta.mimeType)) return

        val safeName = FileValidation.sanitizeFilename(meta.fileName)
        if (!hasEnoughStorage(meta.totalSize + 1024L * 1024L)) {
            sendTransferAck(packet.senderId, meta.transferId, meta.totalChunks, accepted = false, reason = "Insufficient storage on recipient")
            return
        }

        val senderSigPub = Base64.decode(sender.signingPublicKeyBase64, Base64.NO_WRAP)
        val sessionKey = runCatching {
            CryptoEngine.deriveTransferSessionKeyRecipient(
                recipientIdentity = localIdentity,
                senderId = packet.senderId,
                senderSigningPubKey = senderSigPub,
                transferId = meta.transferId,
                ephemeralPublicKey = meta.ephemeralPublicKey,
                keySignature = meta.keySignature
            )
        }.getOrNull() ?: return

        val tempFile = File(tempDir, "in_${meta.transferId}_$safeName")
        val existingChunks = if (tempFile.exists() && meta.chunkSize > 0) {
            (tempFile.length() / meta.chunkSize).toInt().coerceIn(0, meta.totalChunks)
        } else 0
        // Truncate any partial trailing write beyond verified chunk boundary before resuming
        val alignedBytes = existingChunks.toLong() * meta.chunkSize
        if (tempFile.exists() && tempFile.length() > alignedBytes) {
            runCatching {
                RandomAccessFile(tempFile, "rw").use { raf -> raf.setLength(alignedBytes) }
            }
        }
        incomingSessions.remove(meta.transferId)?.closeStreamSafely(flush = false)
        val bufferedOut = BufferedOutputStream(FileOutputStream(tempFile, existingChunks > 0), maxOf(meta.chunkSize, 64 * 1024))

        incomingSessions[meta.transferId] = IncomingSession(
            transferId = meta.transferId,
            senderId = packet.senderId,
            sessionKey = sessionKey,
            fileName = safeName,
            mimeType = meta.mimeType,
            totalSize = meta.totalSize,
            totalChunks = meta.totalChunks,
            expectedSha256 = meta.sha256Hex,
            tempFile = tempFile,
            nextExpectedChunk = existingChunks,
            bytesWritten = alignedBytes,
            startedAt = System.currentTimeMillis(),
            outputStream = bufferedOut
        )

        val now = System.currentTimeMillis()
        fileTransferDao.upsertTransfer(
            FileTransferEntity(
                transferId = meta.transferId,
                peerId = packet.senderId,
                direction = TransferDirection.INCOMING,
                fileName = safeName,
                mimeType = meta.mimeType,
                totalSize = meta.totalSize,
                bytesTransferred = existingChunks.toLong() * meta.chunkSize,
                chunkSize = meta.chunkSize,
                totalChunks = meta.totalChunks,
                verifiedChunks = existingChunks,
                sha256Hex = meta.sha256Hex,
                tempEncryptedPath = tempFile.absolutePath,
                status = TransferStatus.TRANSFERRING,
                createdAt = now,
                updatedAt = now
            )
        )

        if (existingChunks > 0 && existingChunks < meta.totalChunks) {
            val resumePacket = MeshPacket(
                type = PacketType.TRANSFER_RESUME,
                packetId = "tres-${meta.transferId}-$existingChunks",
                senderId = localIdentity.peerId,
                recipientId = packet.senderId,
                ttl = meshRouter.config.maxHopCount,
                payload = PayloadCodecs.encodeTransferControl(
                    PayloadCodecs.TransferControlPayload(
                        transferId = meta.transferId,
                        verifiedChunkCount = existingChunks,
                        accepted = true
                    )
                )
            )
            meshRouter.transmitOrQueuePacket(resumePacket, meta.transferId)
        }
    }

    private suspend fun handleFileChunk(packet: MeshPacket) {
        val chunk = runCatching { PayloadCodecs.decodeFileChunk(packet.payload) }.getOrNull() ?: return
        val session = incomingSessions[chunk.transferId] ?: return
        if (chunk.chunkIndex < session.nextExpectedChunk) {
            return // Already verified and written
        }
        if (chunk.chunkIndex != session.nextExpectedChunk) {
            return // Out-of-order safety guard
        }

        val decrypted = runCatching {
            CryptoEngine.decryptChunk(
                sessionKey = session.sessionKey,
                transferId = chunk.transferId,
                chunkIndex = chunk.chunkIndex,
                iv = chunk.iv,
                encryptedChunk = chunk.encryptedChunk
            )
        }.getOrNull() ?: run {
            failIncomingTransfer(session, "Decryption/integrity authentication failed at chunk ${chunk.chunkIndex}")
            return
        }

        val out = session.outputStream ?: BufferedOutputStream(FileOutputStream(session.tempFile, true), 64 * 1024).also {
            session.outputStream = it
        }
        out.write(decrypted)
        session.chunksSinceFlush += 1
        session.nextExpectedChunk += 1
        session.bytesWritten += decrypted.size

        val isFinalChunk = session.nextExpectedChunk >= session.totalChunks
        if (isFinalChunk || session.chunksSinceFlush >= FLUSH_EVERY_N_CHUNKS) {
            out.flush()
            session.chunksSinceFlush = 0
        }

        val nowMs = System.currentTimeMillis()
        if (isFinalChunk || nowMs - session.lastProgressDbUpdateAt >= PROGRESS_UPDATE_INTERVAL_MS) {
            val elapsedSec = ((nowMs - session.startedAt).coerceAtLeast(200L)) / 1000.0
            val speed = (session.bytesWritten / elapsedSec).toLong()
            fileTransferDao.updateProgress(
                transferId = session.transferId,
                bytesTransferred = session.bytesWritten.coerceAtMost(session.totalSize),
                verifiedChunks = session.nextExpectedChunk,
                speed = speed,
                status = TransferStatus.TRANSFERRING,
                updatedAt = nowMs
            )
            session.lastProgressDbUpdateAt = nowMs
        }

        if (isFinalChunk) {
            finalizeIncomingTransfer(session)
        }
    }

    private suspend fun finalizeIncomingTransfer(session: IncomingSession) {
        session.closeStreamSafely(flush = true)
        val actualSha = computeFileSha256Hex(session.tempFile)
        if (!actualSha.equals(session.expectedSha256, ignoreCase = true)) {
            failIncomingTransfer(session, "SHA-256 verification failed after transfer")
            return
        }

        val finalFile = File(mediaDir, "${session.transferId.take(8)}_${session.fileName}")
        if (finalFile.exists()) finalFile.delete()
        if (!session.tempFile.renameTo(finalFile)) {
            session.tempFile.copyTo(finalFile, overwrite = true)
            session.tempFile.delete()
        }

        val now = System.currentTimeMillis()
        fileTransferDao.updateStatus(
            transferId = session.transferId,
            status = TransferStatus.COMPLETED,
            localFilePath = finalFile.absolutePath,
            errorMessage = null,
            updatedAt = now
        )

        val orderedTs = meshRouter.nextMonotonicTimestamp(session.senderId)
        val category = FileValidation.categorizeMime(session.mimeType)?.name ?: "FILE"
        messageDao.upsertMessage(
            MessageEntity(
                messageId = "att-${session.transferId}",
                conversationPeerId = session.senderId,
                senderId = session.senderId,
                recipientId = localIdentity.peerId,
                body = "${category.lowercase().replaceFirstChar { it.uppercase() }}: ${session.fileName}",
                attachmentTransferId = session.transferId,
                attachmentType = category,
                attachmentName = session.fileName,
                attachmentPath = finalFile.absolutePath,
                attachmentSize = session.totalSize,
                status = MessageStatus.DELIVERED,
                isOutgoing = false,
                createdAt = orderedTs,
                updatedAt = now,
                isReadLocally = false
            )
        )

        sendTransferAck(session.senderId, session.transferId, session.totalChunks, accepted = true, reason = "SHA-256 verified")
        incomingSessions.remove(session.transferId)
    }

    private suspend fun failIncomingTransfer(session: IncomingSession, reason: String) {
        session.closeStreamSafely(flush = false)
        fileTransferDao.updateStatus(
            transferId = session.transferId,
            status = TransferStatus.FAILED,
            localFilePath = null,
            errorMessage = reason,
            updatedAt = System.currentTimeMillis()
        )
        sendTransferAck(session.senderId, session.transferId, session.nextExpectedChunk, accepted = false, reason = reason)
        incomingSessions.remove(session.transferId)
    }

    private suspend fun sendTransferAck(
        senderId: String,
        transferId: String,
        verifiedChunks: Int,
        accepted: Boolean,
        reason: String
    ) {
        val ack = MeshPacket(
            type = PacketType.TRANSFER_ACK,
            packetId = "tack-$transferId-$accepted",
            senderId = localIdentity.peerId,
            recipientId = senderId,
            ttl = meshRouter.config.maxHopCount,
            payload = PayloadCodecs.encodeTransferControl(
                PayloadCodecs.TransferControlPayload(
                    transferId = transferId,
                    verifiedChunkCount = verifiedChunks,
                    accepted = accepted,
                    reason = reason
                )
            )
        )
        meshRouter.transmitOrQueuePacket(ack, transferId)
    }

    private suspend fun handleTransferAck(packet: MeshPacket) {
        val ctrl = runCatching { PayloadCodecs.decodeTransferControl(packet.payload) }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        if (ctrl.accepted) {
            val existing = fileTransferDao.getTransfer(ctrl.transferId)
            fileTransferDao.updateStatus(
                transferId = ctrl.transferId,
                status = TransferStatus.COMPLETED,
                localFilePath = existing?.localFilePath,
                errorMessage = null,
                updatedAt = now
            )
            messageDao.updateMessageStatusOnly("att-${ctrl.transferId}", MessageStatus.DELIVERED, now)
            outgoingSessions.remove(ctrl.transferId)
        } else {
            fileTransferDao.updateStatus(
                transferId = ctrl.transferId,
                status = TransferStatus.FAILED,
                localFilePath = fileTransferDao.getTransfer(ctrl.transferId)?.localFilePath,
                errorMessage = ctrl.reason.ifBlank { "Rejected by recipient" },
                updatedAt = now
            )
            messageDao.updateMessageStatusOnly("att-${ctrl.transferId}", MessageStatus.FAILED, now)
        }
    }

    private suspend fun handleTransferResume(packet: MeshPacket) {
        val ctrl = runCatching { PayloadCodecs.decodeTransferControl(packet.payload) }.getOrNull() ?: return
        val session = outgoingSessions[ctrl.transferId] ?: return
        session.job?.cancel()
        val resumedJob = scope.launch {
            streamOutgoingChunks(
                peerId = session.recipientId,
                sourceFile = session.sourceFile,
                sessionKey = session.sessionKey,
                metadata = session.metadata,
                startFromChunk = ctrl.verifiedChunkCount.coerceIn(0, session.metadata.totalChunks)
            )
        }
        outgoingSessions[ctrl.transferId] = session.copy(job = resumedJob)
    }

    private suspend fun handleTransferCancel(packet: MeshPacket) {
        val ctrl = runCatching { PayloadCodecs.decodeTransferControl(packet.payload) }.getOrNull() ?: return
        cancelledTransfers.add(ctrl.transferId)
        incomingSessions.remove(ctrl.transferId)?.let {
            it.closeStreamSafely(flush = false)
            it.tempFile.delete()
        }
        outgoingSessions.remove(ctrl.transferId)?.job?.cancel()
        fileTransferDao.updateStatus(
            transferId = ctrl.transferId,
            status = TransferStatus.CANCELLED,
            localFilePath = null,
            errorMessage = ctrl.reason.ifBlank { "Cancelled by remote peer" },
            updatedAt = System.currentTimeMillis()
        )
    }

    fun cancelTransfer(transferId: String) {
        cancelledTransfers.add(transferId)
        scope.launch {
            val transfer = fileTransferDao.getTransfer(transferId)
            outgoingSessions.remove(transferId)?.job?.cancel()
            incomingSessions.remove(transferId)?.let {
                it.closeStreamSafely(flush = false)
                it.tempFile.delete()
            }
            fileTransferDao.updateStatus(
                transferId = transferId,
                status = TransferStatus.CANCELLED,
                localFilePath = transfer?.localFilePath,
                errorMessage = "Cancelled",
                updatedAt = System.currentTimeMillis()
            )
            if (transfer != null) {
                meshRouter.transmitOrQueuePacket(
                    MeshPacket(
                        type = PacketType.TRANSFER_CANCEL,
                        packetId = "tcanc-$transferId",
                        senderId = localIdentity.peerId,
                        recipientId = transfer.peerId,
                        ttl = meshRouter.config.maxHopCount,
                        payload = PayloadCodecs.encodeTransferControl(
                            PayloadCodecs.TransferControlPayload(transferId, 0, accepted = false, reason = "Cancelled")
                        )
                    ),
                    transferId,
                    persistIfOffline = false
                )
            }
        }
    }

    fun retryTransfer(transferId: String) {
        cancelledTransfers.remove(transferId)
        scope.launch {
            val session = outgoingSessions[transferId]
            val entity = fileTransferDao.getTransfer(transferId) ?: return@launch
            if (session != null && session.sourceFile.exists()) {
                fileTransferDao.updateStatus(
                    transferId,
                    TransferStatus.TRANSFERRING,
                    session.sourceFile.absolutePath,
                    null,
                    System.currentTimeMillis()
                )
                val job = scope.launch {
                    streamOutgoingChunks(
                        peerId = session.recipientId,
                        sourceFile = session.sourceFile,
                        sessionKey = session.sessionKey,
                        metadata = session.metadata,
                        startFromChunk = entity.verifiedChunks.coerceIn(0, session.metadata.totalChunks)
                    )
                }
                outgoingSessions[transferId] = session.copy(job = job)
            } else {
                fileTransferDao.updateStatus(
                    transferId,
                    TransferStatus.FAILED,
                    entity.localFilePath,
                    "Source stream unavailable after restart; re-select file to send",
                    System.currentTimeMillis()
                )
            }
        }
    }

    private fun readChunkFully(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val r = input.read(buffer, total, buffer.size - total)
            if (r == -1) break
            total += r
        }
        return total
    }

    private fun computeFileSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16384)
        FileInputStream(file).use { fis ->
            while (true) {
                val r = fis.read(buf)
                if (r <= 0) break
                digest.update(buf, 0, r)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun hasEnoughStorage(requiredBytes: Long): Boolean {
        return runCatching {
            val stat = StatFs(context.filesDir.absolutePath)
            stat.availableBytes > requiredBytes
        }.getOrDefault(true)
    }

    fun thumbnailFileFor(transferId: String): File = File(thumbsDir, "$transferId.jpg")

    fun clearTransferFiles() {
        incomingSessions.values.forEach { it.closeStreamSafely(flush = false) }
        incomingSessions.clear()
        mediaDir.listFiles()?.forEach { it.delete() }
        tempDir.listFiles()?.forEach { it.delete() }
        thumbsDir.listFiles()?.forEach { it.delete() }
    }

    fun getMediaStorageUsedBytes(): Long {
        val mediaSize = mediaDir.listFiles()?.sumOf { it.length() } ?: 0L
        val tempSize = tempDir.listFiles()?.sumOf { it.length() } ?: 0L
        val thumbSize = thumbsDir.listFiles()?.sumOf { it.length() } ?: 0L
        return mediaSize + tempSize + thumbSize
    }
}
