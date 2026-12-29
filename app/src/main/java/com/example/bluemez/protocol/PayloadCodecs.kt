package com.example.bluemez.protocol

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Structured binary payloads carried inside [MeshPacket.payload].
 */
object PayloadCodecs {

    data class HandshakePayload(
        val minSupportedVersion: Byte,
        val maxSupportedVersion: Byte,
        val peerId: String,
        val displayName: String,
        val signingPublicKey: ByteArray,
        val agreementPublicKey: ByteArray,
        val relayEnabled: Boolean,
        val maxHopsSupported: Int,
        val maxConnectionsSupported: Int,
        val nonce: ByteArray,
        val signature: ByteArray
    )

    fun encodeHandshake(p: HandshakePayload): ByteArray = write { out ->
        out.writeByte(p.minSupportedVersion.toInt())
        out.writeByte(p.maxSupportedVersion.toInt())
        writeString(out, p.peerId)
        writeString(out, p.displayName)
        writeBytes(out, p.signingPublicKey)
        writeBytes(out, p.agreementPublicKey)
        out.writeBoolean(p.relayEnabled)
        out.writeInt(p.maxHopsSupported)
        out.writeInt(p.maxConnectionsSupported)
        writeBytes(out, p.nonce)
        writeBytes(out, p.signature)
    }

    fun decodeHandshake(bytes: ByteArray): HandshakePayload = read(bytes) { inp ->
        HandshakePayload(
            minSupportedVersion = inp.readByte(),
            maxSupportedVersion = inp.readByte(),
            peerId = readString(inp),
            displayName = readString(inp),
            signingPublicKey = readBytes(inp),
            agreementPublicKey = readBytes(inp),
            relayEnabled = inp.readBoolean(),
            maxHopsSupported = inp.readInt(),
            maxConnectionsSupported = inp.readInt(),
            nonce = readBytes(inp),
            signature = readBytes(inp)
        )
    }

    data class ProtocolNegotiationPayload(
        val selectedVersion: Byte,
        val accepted: Boolean,
        val reason: String
    )

    fun encodeNegotiation(p: ProtocolNegotiationPayload): ByteArray = write { out ->
        out.writeByte(p.selectedVersion.toInt())
        out.writeBoolean(p.accepted)
        writeString(out, p.reason)
    }

    fun decodeNegotiation(bytes: ByteArray): ProtocolNegotiationPayload = read(bytes) { inp ->
        ProtocolNegotiationPayload(
            selectedVersion = inp.readByte(),
            accepted = inp.readBoolean(),
            reason = readString(inp)
        )
    }

    data class RouteRequestPayload(
        val requestId: String,
        val originPeerId: String,
        val originDisplayName: String,
        val targetPeerId: String, // "*" for general mesh topology/peer discovery
        val visitedPath: List<String>,
        val originSigningPublicKey: ByteArray = ByteArray(0),
        val originAgreementPublicKey: ByteArray = ByteArray(0)
    )

    fun encodeRouteRequest(p: RouteRequestPayload): ByteArray = write { out ->
        writeString(out, p.requestId)
        writeString(out, p.originPeerId)
        writeString(out, p.originDisplayName)
        writeString(out, p.targetPeerId)
        out.writeInt(p.visitedPath.size)
        p.visitedPath.forEach { writeString(out, it) }
        writeBytes(out, p.originSigningPublicKey)
        writeBytes(out, p.originAgreementPublicKey)
    }

    fun decodeRouteRequest(bytes: ByteArray): RouteRequestPayload = read(bytes) { inp ->
        val reqId = readString(inp)
        val originId = readString(inp)
        val originName = readString(inp)
        val targetId = readString(inp)
        val count = inp.readInt().coerceIn(0, 64)
        val path = List(count) { readString(inp) }
        val sigKey = if (inp.available() > 0) readBytes(inp) else ByteArray(0)
        val agrKey = if (inp.available() > 0) readBytes(inp) else ByteArray(0)
        RouteRequestPayload(reqId, originId, originName, targetId, path, sigKey, agrKey)
    }

    data class RouteResponsePayload(
        val requestId: String,
        val responderPeerId: String,
        val responderDisplayName: String,
        val signingPublicKey: ByteArray,
        val agreementPublicKey: ByteArray,
        val hopCount: Int,
        val routePath: List<String>, // [origin, ..., responder]
        val relayEnabled: Boolean
    )

    fun encodeRouteResponse(p: RouteResponsePayload): ByteArray = write { out ->
        writeString(out, p.requestId)
        writeString(out, p.responderPeerId)
        writeString(out, p.responderDisplayName)
        writeBytes(out, p.signingPublicKey)
        writeBytes(out, p.agreementPublicKey)
        out.writeInt(p.hopCount)
        out.writeInt(p.routePath.size)
        p.routePath.forEach { writeString(out, it) }
        out.writeBoolean(p.relayEnabled)
    }

    fun decodeRouteResponse(bytes: ByteArray): RouteResponsePayload = read(bytes) { inp ->
        val reqId = readString(inp)
        val peerId = readString(inp)
        val name = readString(inp)
        val sigKey = readBytes(inp)
        val agrKey = readBytes(inp)
        val hops = inp.readInt()
        val pathCount = inp.readInt().coerceIn(0, 64)
        val path = List(pathCount) { readString(inp) }
        val relayEnabled = inp.readBoolean()
        RouteResponsePayload(reqId, peerId, name, sigKey, agrKey, hops, path, relayEnabled)
    }

    data class AckPayload(
        val referencedPacketId: String,
        val referencedMessageId: String,
        val statusNote: String = ""
    )

    fun encodeAck(p: AckPayload): ByteArray = write { out ->
        writeString(out, p.referencedPacketId)
        writeString(out, p.referencedMessageId)
        writeString(out, p.statusNote)
    }

    fun decodeAck(bytes: ByteArray): AckPayload = read(bytes) { inp ->
        AckPayload(readString(inp), readString(inp), readString(inp))
    }

    data class EncryptedChatContent(
        val messageId: String,
        val textBody: String,
        val replyToMessageId: String? = null,
        val replyToPreview: String? = null,
        val reactionTargetId: String? = null,
        val reactionEmoji: String? = null
    )

    fun encodeChatContent(p: EncryptedChatContent): ByteArray = write { out ->
        writeString(out, p.messageId)
        writeString(out, p.textBody)
        writeString(out, p.replyToMessageId.orEmpty())
        writeString(out, p.replyToPreview.orEmpty())
        writeString(out, p.reactionTargetId.orEmpty())
        writeString(out, p.reactionEmoji.orEmpty())
    }

    fun decodeChatContent(bytes: ByteArray): EncryptedChatContent = read(bytes) { inp ->
        EncryptedChatContent(
            messageId = readString(inp),
            textBody = readString(inp),
            replyToMessageId = readString(inp).ifEmpty { null },
            replyToPreview = readString(inp).ifEmpty { null },
            reactionTargetId = readString(inp).ifEmpty { null },
            reactionEmoji = readString(inp).ifEmpty { null }
        )
    }

    data class TransferMetadataPayload(
        val transferId: String,
        val fileName: String,
        val mimeType: String,
        val totalSize: Long,
        val chunkSize: Int,
        val totalChunks: Int,
        val sha256Hex: String,
        val ephemeralPublicKey: ByteArray,
        val keySignature: ByteArray
    )

    fun encodeTransferMetadata(p: TransferMetadataPayload): ByteArray = write { out ->
        writeString(out, p.transferId)
        writeString(out, p.fileName)
        writeString(out, p.mimeType)
        out.writeLong(p.totalSize)
        out.writeInt(p.chunkSize)
        out.writeInt(p.totalChunks)
        writeString(out, p.sha256Hex)
        writeBytes(out, p.ephemeralPublicKey)
        writeBytes(out, p.keySignature)
    }

    fun decodeTransferMetadata(bytes: ByteArray): TransferMetadataPayload = read(bytes) { inp ->
        TransferMetadataPayload(
            transferId = readString(inp),
            fileName = readString(inp),
            mimeType = readString(inp),
            totalSize = inp.readLong(),
            chunkSize = inp.readInt(),
            totalChunks = inp.readInt(),
            sha256Hex = readString(inp),
            ephemeralPublicKey = readBytes(inp),
            keySignature = readBytes(inp)
        )
    }

    data class FileChunkPayload(
        val transferId: String,
        val chunkIndex: Int,
        val totalChunks: Int,
        val iv: ByteArray,
        val encryptedChunk: ByteArray
    )

    fun encodeFileChunk(p: FileChunkPayload): ByteArray = write { out ->
        writeString(out, p.transferId)
        out.writeInt(p.chunkIndex)
        out.writeInt(p.totalChunks)
        writeBytes(out, p.iv)
        writeBytes(out, p.encryptedChunk)
    }

    fun decodeFileChunk(bytes: ByteArray): FileChunkPayload = read(bytes) { inp ->
        FileChunkPayload(
            transferId = readString(inp),
            chunkIndex = inp.readInt(),
            totalChunks = inp.readInt(),
            iv = readBytes(inp),
            encryptedChunk = readBytes(inp)
        )
    }

    data class TransferControlPayload(
        val transferId: String,
        val verifiedChunkCount: Int,
        val accepted: Boolean = true,
        val reason: String = ""
    )

    fun encodeTransferControl(p: TransferControlPayload): ByteArray = write { out ->
        writeString(out, p.transferId)
        out.writeInt(p.verifiedChunkCount)
        out.writeBoolean(p.accepted)
        writeString(out, p.reason)
    }

    fun decodeTransferControl(bytes: ByteArray): TransferControlPayload = read(bytes) { inp ->
        TransferControlPayload(
            transferId = readString(inp),
            verifiedChunkCount = inp.readInt(),
            accepted = inp.readBoolean(),
            reason = readString(inp)
        )
    }

    data class CallSignalPayload(
        val callId: String,
        val callerName: String,
        val sampleRate: Int = 16000,
        val reason: String = "",
        val ephemeralPublicKey: ByteArray = ByteArray(0),
        val keySignature: ByteArray = ByteArray(0)
    )

    fun encodeCallSignal(p: CallSignalPayload): ByteArray = write { out ->
        writeString(out, p.callId)
        writeString(out, p.callerName)
        out.writeInt(p.sampleRate)
        writeString(out, p.reason)
        writeBytes(out, p.ephemeralPublicKey)
        writeBytes(out, p.keySignature)
    }

    fun decodeCallSignal(bytes: ByteArray): CallSignalPayload = read(bytes) { inp ->
        CallSignalPayload(
            callId = readString(inp),
            callerName = readString(inp),
            sampleRate = inp.readInt(),
            reason = readString(inp),
            ephemeralPublicKey = if (inp.available() > 0) readBytes(inp) else ByteArray(0),
            keySignature = if (inp.available() > 0) readBytes(inp) else ByteArray(0)
        )
    }

    data class CallAudioPayload(
        val callId: String,
        val sequence: Int,
        val iv: ByteArray,
        val encryptedFrame: ByteArray
    )

    fun encodeCallAudio(p: CallAudioPayload): ByteArray = write { out ->
        writeString(out, p.callId)
        out.writeInt(p.sequence)
        writeBytes(out, p.iv)
        writeBytes(out, p.encryptedFrame)
    }

    fun decodeCallAudio(bytes: ByteArray): CallAudioPayload = read(bytes) { inp ->
        CallAudioPayload(
            callId = readString(inp),
            sequence = inp.readInt(),
            iv = readBytes(inp),
            encryptedFrame = readBytes(inp)
        )
    }

    data class AvatarUpdatePayload(
        val mimeType: String,
        val avatarBytes: ByteArray,
        val updatedAt: Long
    )

    fun encodeAvatarUpdate(p: AvatarUpdatePayload): ByteArray = write { out ->
        writeString(out, p.mimeType)
        writeBytes(out, p.avatarBytes)
        out.writeLong(p.updatedAt)
    }

    fun decodeAvatarUpdate(bytes: ByteArray): AvatarUpdatePayload = read(bytes) { inp ->
        AvatarUpdatePayload(
            mimeType = readString(inp),
            avatarBytes = readBytes(inp),
            updatedAt = inp.readLong()
        )
    }

    private inline fun write(block: (DataOutputStream) -> Unit): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        block(out)
        out.flush()
        return baos.toByteArray()
    }

    private inline fun <T> read(bytes: ByteArray, block: (DataInputStream) -> T): T {
        val inp = DataInputStream(ByteArrayInputStream(bytes))
        return block(inp)
    }

    private fun writeString(out: DataOutputStream, value: String) {
        val b = value.toByteArray(Charsets.UTF_8)
        out.writeInt(b.size)
        out.write(b)
    }

    private fun readString(inp: DataInputStream): String {
        val len = inp.readInt()
        if (len < 0 || len > BlueMezProtocol.MAX_BODY_BYTES) {
            throw InvalidPacketException("Invalid string length in payload: $len")
        }
        val b = ByteArray(len)
        inp.readFully(b)
        return String(b, Charsets.UTF_8)
    }

    private fun writeBytes(out: DataOutputStream, bytes: ByteArray) {
        out.writeInt(bytes.size)
        out.write(bytes)
    }

    private fun readBytes(inp: DataInputStream): ByteArray {
        val len = inp.readInt()
        if (len < 0 || len > BlueMezProtocol.MAX_BODY_BYTES) {
            throw InvalidPacketException("Invalid byte array length in payload: $len")
        }
        val b = ByteArray(len)
        inp.readFully(b)
        return b
    }
}
