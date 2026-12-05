package com.example.bluemez.transport

import com.example.bluemez.protocol.MeshPacket
import com.example.bluemez.protocol.PacketCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Abstraction for an active, full-duplex framed link to a directly connected peer.
 * Backed by [RfcommPeerLink] for Android Bluetooth Classic RFCOMM sockets,
 * and by in-memory pipe streams in deterministic multi-hop integration tests.
 */
interface PeerLink : Closeable {
    val linkId: String
    val remoteAddress: String?
    val remoteDeviceName: String
    val isOutgoing: Boolean
    val isOpen: Boolean

    suspend fun sendPacket(packet: MeshPacket): Boolean
    suspend fun readPacket(): MeshPacket?
}

class StreamPeerLink(
    override val linkId: String = UUID.randomUUID().toString(),
    override val remoteAddress: String?,
    override val remoteDeviceName: String,
    override val isOutgoing: Boolean,
    private val inputStream: InputStream,
    private val outputStream: OutputStream,
    private val closeableResource: Closeable? = null
) : PeerLink {

    private val writeMutex = Mutex()
    @Volatile
    private var closed = false

    override val isOpen: Boolean
        get() = !closed

    override suspend fun sendPacket(packet: MeshPacket): Boolean = withContext(Dispatchers.IO) {
        if (closed) return@withContext false
        writeMutex.withLock {
            if (closed) return@withLock false
            try {
                val frame = PacketCodec.encode(packet)
                outputStream.write(frame)
                outputStream.flush()
                true
            } catch (_: Exception) {
                close()
                false
            }
        }
    }

    override suspend fun readPacket(): MeshPacket? = withContext(Dispatchers.IO) {
        if (closed) return@withContext null
        try {
            PacketCodec.readFrame(inputStream)
        } catch (_: Exception) {
            close()
            null
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { inputStream.close() }
        runCatching { outputStream.close() }
        runCatching { closeableResource?.close() }
    }
}
