package com.example.bluemez.protocol

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.util.zip.CRC32

/**
 * BlueMez Versioned Binary Mesh Protocol (BMZ v1).
 *
 * Frame layout:
 * [4 bytes] Magic: 0x42, 0x4D, 0x5A, 0x01 ("BMZ\x01")
 * [4 bytes] Body length (bytes from version through CRC32)
 * [1 byte ] Protocol version
 * [1 byte ] PacketType code
 * [UTF    ] packetId
 * [UTF    ] senderId
 * [UTF    ] recipientId ("*" for route broadcast)
 * [UTF    ] previousHopId
 * [8 bytes] createdAt (epoch ms)
 * [8 bytes] expiresAt (epoch ms)
 * [4 bytes] hopCount
 * [4 bytes] ttl
 * [4 bytes] payloadLength
 * [N bytes] payload
 * [4 bytes] CRC32 over (version .. payload)
 */
object BlueMezProtocol {
    val MAGIC = byteArrayOf(0x42, 0x4D, 0x5A, 0x01)
    const val PROTOCOL_VERSION: Byte = 1
    const val MAX_BODY_BYTES = 512 * 1024 // 512 KB strict upper bound per frame
    const val MAX_STRING_BYTES = 2048
    const val BROADCAST_RECIPIENT = "*"
    const val DEFAULT_MAX_HOPS = 5
    const val DEFAULT_MESSAGE_TTL_MS = 24L * 60L * 60L * 1000L // 24h store-and-forward retention
}

enum class PacketType(val code: Byte) {
    HANDSHAKE(0x01),
    PROTOCOL_NEGOTIATION(0x02),
    PEER_IDENTITY(0x03),
    TRUST_VERIFICATION(0x04),
    ROUTE_REQUEST(0x05),
    ROUTE_RESPONSE(0x06),
    ROUTE_UPDATE(0x07),
    TEXT_MESSAGE(0x08),
    ENCRYPTED_ENVELOPE(0x09),
    HOP_ACK(0x0A),
    E2E_ACK(0x0B),
    READ_RECEIPT(0x0C),
    TRANSFER_REQUEST(0x0D),
    TRANSFER_METADATA(0x0E),
    FILE_CHUNK(0x0F),
    TRANSFER_ACK(0x10),
    TRANSFER_RESUME(0x11),
    TRANSFER_CANCEL(0x12),
    KEEPALIVE(0x13),
    ERROR_RESPONSE(0x14),
    PEER_DISCONNECT(0x15),
    CALL_INVITE(0x16),
    CALL_ACCEPT(0x17),
    CALL_REJECT(0x18),
    CALL_END(0x19),
    CALL_AUDIO(0x1A),
    AVATAR_UPDATE(0x1B);

    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Byte): PacketType? = byCode[code]
    }
}

data class MeshPacket(
    val version: Byte = BlueMezProtocol.PROTOCOL_VERSION,
    val type: PacketType,
    val packetId: String,
    val senderId: String,
    val recipientId: String,
    val previousHopId: String = senderId,
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = createdAt + BlueMezProtocol.DEFAULT_MESSAGE_TTL_MS,
    val hopCount: Int = 0,
    val ttl: Int = BlueMezProtocol.DEFAULT_MAX_HOPS,
    val payload: ByteArray = ByteArray(0)
) {
    fun withIncrementedHop(relayNodeId: String): MeshPacket = copy(
        previousHopId = relayNodeId,
        hopCount = hopCount + 1,
        ttl = (ttl - 1).coerceAtLeast(0)
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MeshPacket) return false
        return version == other.version &&
            type == other.type &&
            packetId == other.packetId &&
            senderId == other.senderId &&
            recipientId == other.recipientId &&
            previousHopId == other.previousHopId &&
            createdAt == other.createdAt &&
            expiresAt == other.expiresAt &&
            hopCount == other.hopCount &&
            ttl == other.ttl &&
            payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = version.toInt()
        result = 31 * result + type.hashCode()
        result = 31 * result + packetId.hashCode()
        result = 31 * result + senderId.hashCode()
        result = 31 * result + recipientId.hashCode()
        result = 31 * result + previousHopId.hashCode()
        result = 31 * result + createdAt.hashCode()
        result = 31 * result + expiresAt.hashCode()
        result = 31 * result + hopCount
        result = 31 * result + ttl
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

class InvalidPacketException(message: String, cause: Throwable? = null) : IOException(message, cause)

object PacketCodec {

    fun encode(packet: MeshPacket): ByteArray {
        require(packet.packetId.isNotBlank()) { "packetId must not be blank" }
        require(packet.senderId.isNotBlank()) { "senderId must not be blank" }
        require(packet.recipientId.isNotBlank()) { "recipientId must not be blank" }
        require(packet.hopCount >= 0) { "hopCount must be >= 0" }
        require(packet.ttl >= 0) { "ttl must be >= 0" }

        val contentBaos = ByteArrayOutputStream()
        val contentOut = DataOutputStream(contentBaos)
        contentOut.writeByte(packet.version.toInt())
        contentOut.writeByte(packet.type.code.toInt())
        writeBoundedUtf(contentOut, packet.packetId)
        writeBoundedUtf(contentOut, packet.senderId)
        writeBoundedUtf(contentOut, packet.recipientId)
        writeBoundedUtf(contentOut, packet.previousHopId)
        contentOut.writeLong(packet.createdAt)
        contentOut.writeLong(packet.expiresAt)
        contentOut.writeInt(packet.hopCount)
        contentOut.writeInt(packet.ttl)
        contentOut.writeInt(packet.payload.size)
        contentOut.write(packet.payload)
        contentOut.flush()

        val contentBytes = contentBaos.toByteArray()
        val bodyLength = contentBytes.size + 4 // + 4 bytes CRC32
        if (bodyLength > BlueMezProtocol.MAX_BODY_BYTES) {
            throw InvalidPacketException("Encoded packet exceeds MAX_BODY_BYTES: $bodyLength")
        }

        val crc = CRC32().apply { update(contentBytes) }.value.toInt()
        val frameBaos = ByteArrayOutputStream(8 + bodyLength)
        val frameOut = DataOutputStream(frameBaos)
        frameOut.write(BlueMezProtocol.MAGIC)
        frameOut.writeInt(bodyLength)
        frameOut.write(contentBytes)
        frameOut.writeInt(crc)
        frameOut.flush()
        return frameBaos.toByteArray()
    }

    fun decodeFrameBytes(frameBytes: ByteArray): MeshPacket {
        return readFrame(ByteArrayInputStream(frameBytes))
            ?: throw InvalidPacketException("Empty frame stream")
    }

    /**
     * Reads one complete framed packet from [input], handling partial stream reads safely.
     * Returns null only on clean EOF at a frame boundary.
     * Throws [InvalidPacketException] on malformed magic, bounds, version, type, or CRC32 mismatch.
     */
    fun readFrame(input: InputStream): MeshPacket? {
        val header = ByteArray(8)
        val firstRead = input.read(header, 0, 1)
        if (firstRead == -1) return null
        readFully(input, header, 1, 7)

        for (i in BlueMezProtocol.MAGIC.indices) {
            if (header[i] != BlueMezProtocol.MAGIC[i]) {
                throw InvalidPacketException("Invalid BlueMez frame magic")
            }
        }

        val bodyLength = ((header[4].toInt() and 0xFF) shl 24) or
            ((header[5].toInt() and 0xFF) shl 16) or
            ((header[6].toInt() and 0xFF) shl 8) or
            (header[7].toInt() and 0xFF)

        if (bodyLength < 30 || bodyLength > BlueMezProtocol.MAX_BODY_BYTES) {
            throw InvalidPacketException("Out-of-bounds packet body length: $bodyLength")
        }

        val body = ByteArray(bodyLength)
        readFully(input, body, 0, bodyLength)

        val contentLength = bodyLength - 4
        val contentBytes = body.copyOfRange(0, contentLength)
        val expectedCrc = ((body[contentLength].toInt() and 0xFF) shl 24) or
            ((body[contentLength + 1].toInt() and 0xFF) shl 16) or
            ((body[contentLength + 2].toInt() and 0xFF) shl 8) or
            (body[contentLength + 3].toInt() and 0xFF)

        val actualCrc = CRC32().apply { update(contentBytes) }.value.toInt()
        if (actualCrc != expectedCrc) {
            throw InvalidPacketException("CRC32 integrity check failed")
        }

        val dataIn = DataInputStream(ByteArrayInputStream(contentBytes))
        val version = dataIn.readByte()
        if (version != BlueMezProtocol.PROTOCOL_VERSION) {
            throw InvalidPacketException("Unsupported protocol version: $version")
        }

        val typeCode = dataIn.readByte()
        val packetType = PacketType.fromCode(typeCode)
            ?: throw InvalidPacketException("Unknown packet type: $typeCode")

        val packetId = readBoundedUtf(dataIn)
        val senderId = readBoundedUtf(dataIn)
        val recipientId = readBoundedUtf(dataIn)
        val previousHopId = readBoundedUtf(dataIn)
        if (packetId.isBlank() || senderId.isBlank() || recipientId.isBlank()) {
            throw InvalidPacketException("Packet identifiers must not be blank")
        }

        val createdAt = dataIn.readLong()
        val expiresAt = dataIn.readLong()
        val hopCount = dataIn.readInt()
        val ttl = dataIn.readInt()
        if (hopCount < 0 || ttl < 0) {
            throw InvalidPacketException("Invalid hopCount=$hopCount or ttl=$ttl")
        }

        val payloadLen = dataIn.readInt()
        if (payloadLen < 0 || payloadLen > contentLength) {
            throw InvalidPacketException("Invalid payloadLen=$payloadLen")
        }
        val payload = ByteArray(payloadLen)
        dataIn.readFully(payload)

        if (dataIn.available() != 0) {
            throw InvalidPacketException("Trailing unparsed bytes in packet content")
        }

        return MeshPacket(
            version = version,
            type = packetType,
            packetId = packetId,
            senderId = senderId,
            recipientId = recipientId,
            previousHopId = previousHopId,
            createdAt = createdAt,
            expiresAt = expiresAt,
            hopCount = hopCount,
            ttl = ttl,
            payload = payload
        )
    }

    private fun readFully(input: InputStream, buffer: ByteArray, offset: Int, length: Int) {
        var total = 0
        while (total < length) {
            val read = input.read(buffer, offset + total, length - total)
            if (read == -1) {
                throw EOFException("Unexpected EOF while reading frame ($total/$length bytes)")
            }
            total += read
        }
    }

    private fun writeBoundedUtf(out: DataOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        if (bytes.size > BlueMezProtocol.MAX_STRING_BYTES) {
            throw InvalidPacketException("String field exceeds MAX_STRING_BYTES")
        }
        out.writeShort(bytes.size)
        out.write(bytes)
    }

    private fun readBoundedUtf(input: DataInputStream): String {
        val len = input.readUnsignedShort()
        if (len > BlueMezProtocol.MAX_STRING_BYTES) {
            throw InvalidPacketException("String field exceeds MAX_STRING_BYTES: $len")
        }
        val bytes = ByteArray(len)
        input.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }
}
