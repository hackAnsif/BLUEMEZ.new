package com.example.bluemez.mesh

import android.util.Base64
import com.example.bluemez.crypto.CryptoEngine
import com.example.bluemez.crypto.EncryptedEnvelope
import com.example.bluemez.crypto.IdentityKeyPairBundle
import com.example.bluemez.data.DeduplicationDao
import com.example.bluemez.data.MessageDao
import com.example.bluemez.data.MessageEntity
import com.example.bluemez.data.MessageStatus
import com.example.bluemez.data.PeerConnectivityStatus
import com.example.bluemez.data.PeerDao
import com.example.bluemez.data.PeerEntity
import com.example.bluemez.data.RelayItemStatus
import com.example.bluemez.data.RelayQueueDao
import com.example.bluemez.data.RelayQueueEntity
import com.example.bluemez.data.TrustStatus
import com.example.bluemez.protocol.BlueMezProtocol
import com.example.bluemez.protocol.MeshPacket
import com.example.bluemez.protocol.PacketCodec
import com.example.bluemez.protocol.PacketType
import com.example.bluemez.protocol.PayloadCodecs
import com.example.bluemez.transport.PeerLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class DirectConnectionSession(
    val peerId: String,
    val displayName: String,
    val link: PeerLink,
    val connectedAt: Long,
    val lastKeepaliveAt: Long,
    val relayEnabled: Boolean
)

data class MeshConfigSnapshot(
    val displayName: String = "BlueMez Node",
    val relayEnabled: Boolean = true,
    val maxHopCount: Int = 5,
    val maxConnections: Int = 4,
    val relayStorageLimitBytes: Long = 100L * 1024L * 1024L,
    val readReceiptsEnabled: Boolean = true,
    val requirePeerApproval: Boolean = true
)

data class PendingPeerApproval(
    val peerId: String,
    val deviceName: String,
    val fingerprint: String,
    val sasCode: String,
    val keyChangedWarning: Boolean
)

sealed interface MeshEvent {
    data class MessageReceived(val message: MessageEntity, val senderName: String) : MeshEvent
    data class PeerApprovalNeeded(val approval: PendingPeerApproval) : MeshEvent
    data class TransferPacketArrived(val packet: MeshPacket) : MeshEvent
    data class CallPacketArrived(val packet: MeshPacket) : MeshEvent
    data class AvatarUpdateArrived(val peerId: String, val avatarBytes: ByteArray, val updatedAt: Long) : MeshEvent
    data class RelayRecoveryNeeded(val affectedPeerIds: List<String>, val failedNeighborId: String) : MeshEvent
    data class RouteRecovered(val destinationPeerId: String, val newNextHopPeerId: String, val hopCount: Int) : MeshEvent
    data class Notice(val text: String) : MeshEvent
}

/**
 * Multi-Hop Bluetooth Mesh Router, Connection Registry, and Store-and-Forward Relay Engine.
 *
 * Supports:
 * - Multiple simultaneous direct RFCOMM peer sessions
 * - Signed cryptographic identity handshake & trust verification
 * - On-demand ROUTE_REQUEST / ROUTE_RESPONSE multi-hop discovery (A -> B -> C -> D -> E)
 * - Loop-free packet forwarding with hop count, TTL, and persistent deduplication
 * - Opaque store-and-forward encrypted relay queue (relays never decrypt third-party payloads)
 * - Dual acknowledgement levels: HOP_ACK (next hop accepted) vs E2E_ACK (recipient stored)
 */
class MeshRouter(
    private val localIdentity: IdentityKeyPairBundle,
    private val peerDao: PeerDao,
    private val messageDao: MessageDao,
    private val relayQueueDao: RelayQueueDao,
    private val deduplicationDao: DeduplicationDao,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    val localPeerId: String get() = localIdentity.peerId

    private val routingTable = MeshRoutingTable()
    private val directLinks = ConcurrentHashMap<String, DirectConnectionSession>()
    private val readerJobs = ConcurrentHashMap<String, Job>()
    private val unauthenticatedReaders = ConcurrentHashMap<String, Job>()
    private val configMutex = Mutex()
    private val conversationOrderMutex = Mutex()
    private val lastRouteRequestAt = ConcurrentHashMap<String, Long>()
    @Volatile
    private var needsRecoveryProbe: Boolean = false
    @Volatile
    private var routesDirty: Boolean = true

    @Volatile
    var config = MeshConfigSnapshot()
        private set

    private val _activeSessions = MutableStateFlow<List<DirectConnectionSession>>(emptyList())
    val activeSessions: StateFlow<List<DirectConnectionSession>> = _activeSessions.asStateFlow()

    private val _activeRoutes = MutableStateFlow<List<RouteEntry>>(emptyList())
    val activeRoutes: StateFlow<List<RouteEntry>> = _activeRoutes.asStateFlow()

    private val _pendingApprovals = MutableStateFlow<List<PendingPeerApproval>>(emptyList())
    val pendingApprovals: StateFlow<List<PendingPeerApproval>> = _pendingApprovals.asStateFlow()

    private val _events = MutableSharedFlow<MeshEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<MeshEvent> = _events.asSharedFlow()

    private var maintenanceJob: Job? = null

    fun startMaintenanceLoop() {
        if (maintenanceJob?.isActive == true) return
        maintenanceJob = scope.launch {
            while (isActive) {
                val hasQueued = runCatching {
                    relayQueueDao.getActiveRelayStorageBytes() > 0L ||
                        messageDao.getAllQueuedOutgoing().isNotEmpty()
                }.getOrDefault(false)
                // Adaptive interval: faster recovery when messages wait or a relay dropped;
                // calmer interval when idle to reduce CPU and Bluetooth radio battery drain.
                val intervalMs = if (hasQueued || needsRecoveryProbe) 6_000L else 25_000L
                delay(intervalMs)
                runMaintenanceTick()
            }
        }
    }

    fun stopAll() {
        maintenanceJob?.cancel()
        maintenanceJob = null
        unauthenticatedReaders.values.forEach { it.cancel() }
        unauthenticatedReaders.clear()
        readerJobs.values.forEach { it.cancel() }
        readerJobs.clear()
        directLinks.values.forEach { it.link.close() }
        directLinks.clear()
        routingTable.clear()
        _activeSessions.value = emptyList()
        _activeRoutes.value = emptyList()
        scope.launch { peerDao.resetAllConnectivity() }
    }

    suspend fun updateConfig(newConfig: MeshConfigSnapshot) {
        configMutex.withLock {
            config = newConfig
        }
    }

    fun activeConnectionCount(): Int = directLinks.size

    fun isDirectlyConnected(peerId: String): Boolean = directLinks[peerId]?.link?.isOpen == true

    /**
     * Fast direct-link packet send used by real-time voice calling and compact avatar sync.
     * Returns true if written to the open Bluetooth RFCOMM socket immediately.
     */
    suspend fun sendDirectPacket(peerId: String, packet: MeshPacket): Boolean {
        val session = directLinks[peerId] ?: return false
        if (!session.link.isOpen) return false
        return session.link.sendPacket(packet)
    }

    suspend fun broadcastDirectAvatarUpdate(avatarBytes: ByteArray, updatedAt: Long = System.currentTimeMillis()) {
        if (directLinks.isEmpty() || avatarBytes.isEmpty()) return
        val payload = PayloadCodecs.encodeAvatarUpdate(
            PayloadCodecs.AvatarUpdatePayload(
                mimeType = "image/jpeg",
                avatarBytes = avatarBytes,
                updatedAt = updatedAt
            )
        )
        directLinks.values.forEach { session ->
            if (session.link.isOpen) {
                session.link.sendPacket(
                    MeshPacket(
                        type = PacketType.AVATAR_UPDATE,
                        packetId = "avt-${localPeerId.take(8)}-$updatedAt",
                        senderId = localPeerId,
                        recipientId = session.peerId,
                        ttl = 1,
                        payload = payload
                    )
                )
            }
        }
    }

    /**
     * Attaches a newly established [PeerLink], sends signed BlueMez Handshake,
     * authenticates the remote peer's cryptographic identity, and starts the socket reader loop.
     */
    fun attachLink(link: PeerLink) {
        val job = scope.launch {
            // Send signed handshake immediately
            val nonce = CryptoEngine.randomBytes(16)
            val handshakeBody = buildSignedHandshakePayload(nonce)
            val handshakePacket = MeshPacket(
                type = PacketType.HANDSHAKE,
                packetId = UUID.randomUUID().toString(),
                senderId = localPeerId,
                recipientId = BlueMezProtocol.BROADCAST_RECIPIENT,
                previousHopId = localPeerId,
                ttl = 1,
                payload = handshakeBody
            )
            if (!link.sendPacket(handshakePacket)) {
                link.close()
                return@launch
            }

            // Read first packet expecting HANDSHAKE
            val firstPacket = link.readPacket()
            if (firstPacket == null || firstPacket.type != PacketType.HANDSHAKE) {
                link.close()
                return@launch
            }

            val remotePeerId = handleIncomingHandshake(firstPacket, link) ?: run {
                link.close()
                return@launch
            }

            // Replace any stale link to the same peer
            directLinks[remotePeerId]?.let { old ->
                if (old.link.linkId != link.linkId) {
                    readerJobs.remove(remotePeerId)?.cancel()
                    old.link.close()
                }
            }

            val peer = peerDao.getPeer(remotePeerId)
            val session = DirectConnectionSession(
                peerId = remotePeerId,
                displayName = peer?.displayTitle ?: link.remoteDeviceName,
                link = link,
                connectedAt = System.currentTimeMillis(),
                lastKeepaliveAt = System.currentTimeMillis(),
                relayEnabled = peer?.relayEnabled ?: true
            )
            directLinks[remotePeerId] = session
            _activeSessions.value = directLinks.values.toList()

            // Register direct 1-hop route
            routingTable.updateRoute(
                destinationPeerId = remotePeerId,
                nextHopPeerId = remotePeerId,
                hopCount = 1,
                routePath = listOf(localPeerId, remotePeerId)
            )
            syncRoutesToPeers()

            // Start continuous reader loop for this authenticated peer
            val readerJob = scope.launch {
                try {
                    while (isActive && link.isOpen) {
                        val packet = link.readPacket() ?: break
                        processPacketFromNeighbor(remotePeerId, packet)
                    }
                } finally {
                    onDirectLinkDisconnected(remotePeerId, link.linkId)
                }
            }
            readerJobs[remotePeerId] = readerJob
            unauthenticatedReaders.remove(link.linkId)

            // Trigger immediate mesh discovery (learning backup paths too) & flush queued packets
            routesDirty = true
            discoverPeersAcrossMesh(BlueMezProtocol.BROADCAST_RECIPIENT, force = true)
            flushQueuesForReachablePeers()
        }
        unauthenticatedReaders[link.linkId] = job
    }

    fun disconnectPeer(peerId: String) {
        scope.launch {
            directLinks[peerId]?.let { session ->
                runCatching {
                    session.link.sendPacket(
                        MeshPacket(
                            type = PacketType.PEER_DISCONNECT,
                            packetId = UUID.randomUUID().toString(),
                            senderId = localPeerId,
                            recipientId = peerId,
                            ttl = 1
                        )
                    )
                }
                session.link.close()
            }
            onDirectLinkDisconnected(peerId, null)
        }
    }

    private suspend fun onDirectLinkDisconnected(peerId: String, expectedLinkId: String?) {
        val current = directLinks[peerId] ?: return
        if (expectedLinkId != null && current.link.linkId != expectedLinkId) return
        directLinks.remove(peerId)
        readerJobs.remove(peerId)?.cancel()
        current.link.close()
        _activeSessions.value = directLinks.values.toList()

        val now = System.currentTimeMillis()
        val affected = routingTable.invalidateNextHop(peerId)
        val unroutedDestinations = mutableListOf<String>()

        affected.forEach { destId ->
            // Re-queue any in-flight packets awaiting E2E_ACK via the dead relay so they retry immediately
            relayQueueDao.requeueAwaitingAckForRecipient(destId, now)

            val alt = routingTable.getRoute(destId, now)
            if (alt != null && directLinks.containsKey(alt.nextHopPeerId)) {
                _events.emit(MeshEvent.RouteRecovered(destId, alt.nextHopPeerId, alt.hopCount))
                _events.emit(
                    MeshEvent.Notice("Switched to backup relay (${alt.hopCount} hop${if (alt.hopCount == 1) "" else "s"}) for ${destId.take(6)}")
                )
            } else {
                unroutedDestinations.add(destId)
                peerDao.updateRouteState(
                    peerId = destId,
                    status = PeerConnectivityStatus.TEMPORARILY_UNREACHABLE,
                    hopCount = -1,
                    nextHop = null,
                    routePath = "",
                    lastSeenAt = now
                )
            }
        }

        routesDirty = true
        needsRecoveryProbe = true
        syncRoutesToPeers(force = true)

        // Immediately ask any surviving neighbors for alternate routes and flush promoted backups
        if (directLinks.isNotEmpty()) {
            discoverPeersAcrossMesh(BlueMezProtocol.BROADCAST_RECIPIENT, force = true)
            flushQueuesForReachablePeers()
        }

        // Notify the foreground service so it searches/reconnects via alternative nearby relays automatically
        _events.emit(MeshEvent.RelayRecoveryNeeded(affectedPeerIds = unroutedDestinations.ifEmpty { listOf(peerId) }, failedNeighborId = peerId))
    }

    /**
     * Generates a strictly increasing local timestamp per conversation so outgoing and
     * incoming messages ALWAYS appear in exact send/receive order at the bottom of the chat,
     * even if two phones have skewed wall clocks or send multiple messages within 1 ms.
     */
    suspend fun nextMonotonicTimestamp(conversationPeerId: String): Long {
        return conversationOrderMutex.withLock {
            val now = System.currentTimeMillis()
            val latest = messageDao.getLatestTimestampForConversation(conversationPeerId) ?: 0L
            maxOf(now, latest + 1L)
        }
    }

    private fun buildSignedHandshakePayload(nonce: ByteArray): ByteArray {
        val signedData = "BMZ-HS-v1|${localIdentity.peerId}".toByteArray(Charsets.UTF_8) + nonce
        val sig = CryptoEngine.signData(localIdentity.signingPrivateKey, signedData)
        return PayloadCodecs.encodeHandshake(
            PayloadCodecs.HandshakePayload(
                minSupportedVersion = BlueMezProtocol.PROTOCOL_VERSION,
                maxSupportedVersion = BlueMezProtocol.PROTOCOL_VERSION,
                peerId = localIdentity.peerId,
                displayName = config.displayName,
                signingPublicKey = localIdentity.signingPublicKey,
                agreementPublicKey = localIdentity.agreementPublicKey,
                relayEnabled = config.relayEnabled,
                maxHopsSupported = config.maxHopCount,
                maxConnectionsSupported = config.maxConnections,
                nonce = nonce,
                signature = sig
            )
        )
    }

    private suspend fun handleIncomingHandshake(packet: MeshPacket, link: PeerLink): String? {
        val hs = runCatching { PayloadCodecs.decodeHandshake(packet.payload) }.getOrNull() ?: return null
        val derivedId = CryptoEngine.derivePeerId(hs.signingPublicKey, hs.agreementPublicKey)
        if (derivedId != hs.peerId || hs.peerId == localPeerId) return null

        val signedData = "BMZ-HS-v1|${hs.peerId}".toByteArray(Charsets.UTF_8) + hs.nonce
        if (!CryptoEngine.verifySignature(hs.signingPublicKey, signedData, hs.signature)) {
            return null
        }

        // Send protocol negotiation ack
        val versionOk = BlueMezProtocol.PROTOCOL_VERSION in hs.minSupportedVersion..hs.maxSupportedVersion
        link.sendPacket(
            MeshPacket(
                type = PacketType.PROTOCOL_NEGOTIATION,
                packetId = UUID.randomUUID().toString(),
                senderId = localPeerId,
                recipientId = hs.peerId,
                ttl = 1,
                payload = PayloadCodecs.encodeNegotiation(
                    PayloadCodecs.ProtocolNegotiationPayload(
                        selectedVersion = BlueMezProtocol.PROTOCOL_VERSION,
                        accepted = versionOk,
                        reason = if (versionOk) "OK" else "Unsupported protocol version"
                    )
                )
            )
        )
        if (!versionOk) return null

        val sigB64 = Base64.encodeToString(hs.signingPublicKey, Base64.NO_WRAP)
        val agrB64 = Base64.encodeToString(hs.agreementPublicKey, Base64.NO_WRAP)
        val fingerprint = CryptoEngine.deriveFingerprint(hs.signingPublicKey, hs.agreementPublicKey)
        val sas = CryptoEngine.deriveSasCode(
            localIdentity.signingPublicKey,
            localIdentity.agreementPublicKey,
            hs.signingPublicKey,
            hs.agreementPublicKey
        )

        val now = System.currentTimeMillis()
        val existing = peerDao.getPeer(hs.peerId)
        val keyChanged = existing != null &&
            (existing.signingPublicKeyBase64 != sigB64 || existing.agreementPublicKeyBase64 != agrB64)

        val trustStatus = when {
            keyChanged -> TrustStatus.KEY_CHANGED
            existing != null -> existing.trustStatus
            !config.requirePeerApproval -> TrustStatus.TRUSTED
            else -> TrustStatus.UNVERIFIED
        }

        val updatedPeer = PeerEntity(
            peerId = hs.peerId,
            deviceName = hs.displayName.ifBlank { link.remoteDeviceName },
            customName = existing?.customName,
            bluetoothAddress = link.remoteAddress ?: existing?.bluetoothAddress,
            signingPublicKeyBase64 = sigB64,
            agreementPublicKeyBase64 = agrB64,
            fingerprint = fingerprint,
            trustStatus = trustStatus,
            isFriend = existing?.isFriend ?: (trustStatus == TrustStatus.TRUSTED),
            connectivityStatus = PeerConnectivityStatus.DIRECTLY_CONNECTED,
            hopCount = 1,
            nextHopPeerId = hs.peerId,
            routePath = "$localPeerId,${hs.peerId}",
            relayEnabled = hs.relayEnabled,
            lastSeenAt = now,
            lastConnectedAt = now
        )
        peerDao.upsertPeer(updatedPeer)

        if (trustStatus == TrustStatus.UNVERIFIED || trustStatus == TrustStatus.KEY_CHANGED) {
            val approval = PendingPeerApproval(
                peerId = hs.peerId,
                deviceName = updatedPeer.displayTitle,
                fingerprint = fingerprint,
                sasCode = sas,
                keyChangedWarning = keyChanged
            )
            val currentList = _pendingApprovals.value.filterNot { it.peerId == hs.peerId } + approval
            _pendingApprovals.value = currentList
            _events.emit(MeshEvent.PeerApprovalNeeded(approval))
        }
        return hs.peerId
    }

    suspend fun approvePeer(peerId: String) {
        peerDao.updateTrustStatus(peerId, TrustStatus.TRUSTED)
        peerDao.updateFriendStatus(peerId, true)
        _pendingApprovals.value = _pendingApprovals.value.filterNot { it.peerId == peerId }
        val peer = peerDao.getPeer(peerId)
        if (peer != null) {
            val route = routingTable.getRoute(peerId)
            val nextHop = route?.nextHopPeerId ?: peerId
            directLinks[nextHop]?.link?.sendPacket(
                MeshPacket(
                    type = PacketType.TRUST_VERIFICATION,
                    packetId = UUID.randomUUID().toString(),
                    senderId = localPeerId,
                    recipientId = peerId,
                    ttl = config.maxHopCount,
                    payload = "TRUSTED".toByteArray(Charsets.UTF_8)
                )
            )
        }
        flushQueuesForReachablePeers()
    }

    suspend fun revokePeerTrust(peerId: String) {
        peerDao.updateTrustStatus(peerId, TrustStatus.REVOKED)
        _pendingApprovals.value = _pendingApprovals.value.filterNot { it.peerId == peerId }
        disconnectPeer(peerId)
    }

    /**
     * Broadcasts an on-demand ROUTE_REQUEST across all directly connected peers.
     * Cooldown prevents redundant flooding on bursts unless [force] is true.
     */
    suspend fun discoverPeersAcrossMesh(
        targetPeerId: String = BlueMezProtocol.BROADCAST_RECIPIENT,
        force: Boolean = false
    ) {
        if (directLinks.isEmpty()) return
        val now = System.currentTimeMillis()
        if (!force) {
            val lastAt = lastRouteRequestAt[targetPeerId] ?: 0L
            if (now - lastAt < 3_000L) return
        }
        lastRouteRequestAt[targetPeerId] = now

        val reqId = UUID.randomUUID().toString()
        val payload = PayloadCodecs.encodeRouteRequest(
            PayloadCodecs.RouteRequestPayload(
                requestId = reqId,
                originPeerId = localPeerId,
                originDisplayName = config.displayName,
                targetPeerId = targetPeerId,
                visitedPath = listOf(localPeerId),
                originSigningPublicKey = localIdentity.signingPublicKey,
                originAgreementPublicKey = localIdentity.agreementPublicKey
            )
        )
        val packet = MeshPacket(
            type = PacketType.ROUTE_REQUEST,
            packetId = "rreq-$reqId",
            senderId = localPeerId,
            recipientId = targetPeerId,
            previousHopId = localPeerId,
            hopCount = 0,
            ttl = config.maxHopCount,
            payload = payload
        )
        deduplicationDao.checkAndMarkSeen(packet.packetId, now, 120_000L)
        directLinks.values.forEach { session ->
            session.link.sendPacket(packet)
        }
    }

    /**
     * Sends an end-to-end encrypted chat message to [recipientPeerId], either directly or
     * over a multi-hop route, or queues it locally when offline/unreachable.
     */
    suspend fun sendTextMessage(
        recipientPeerId: String,
        body: String,
        replyToMessageId: String? = null,
        replyToPreview: String? = null
    ): MessageEntity {
        val orderedTs = nextMonotonicTimestamp(recipientPeerId)
        val messageId = UUID.randomUUID().toString()
        val route = routingTable.getRoute(recipientPeerId, orderedTs)

        val initialStatus = if (route != null && directLinks.containsKey(route.nextHopPeerId)) {
            MessageStatus.SENDING
        } else {
            MessageStatus.QUEUED_FOR_RELAY
        }

        val entity = MessageEntity(
            messageId = messageId,
            conversationPeerId = recipientPeerId,
            senderId = localPeerId,
            recipientId = recipientPeerId,
            body = body,
            replyToMessageId = replyToMessageId,
            replyToPreview = replyToPreview,
            status = initialStatus,
            isOutgoing = true,
            createdAt = orderedTs,
            updatedAt = orderedTs,
            hopCount = route?.hopCount ?: 0,
            routeSummary = route?.routePath?.joinToString(" -> ") ?: "Queued (route unavailable)",
            isReadLocally = true
        )
        messageDao.upsertMessage(entity)

        dispatchOrQueueMessage(entity)
        return messageDao.getMessage(messageId) ?: entity
    }

    suspend fun retryMessage(messageId: String) {
        val msg = messageDao.getMessage(messageId) ?: return
        if (!msg.isOutgoing) return
        dispatchOrQueueMessage(msg)
    }

    suspend fun sendReaction(recipientPeerId: String, targetMessageId: String, emoji: String) {
        val now = System.currentTimeMillis()
        messageDao.updateReaction(targetMessageId, emoji, now)
        val recipient = peerDao.getPeer(recipientPeerId) ?: return
        if (recipient.trustStatus == TrustStatus.REVOKED) return

        val content = PayloadCodecs.encodeChatContent(
            PayloadCodecs.EncryptedChatContent(
                messageId = UUID.randomUUID().toString(),
                textBody = "",
                reactionTargetId = targetMessageId,
                reactionEmoji = emoji
            )
        )
        val agrPub = Base64.decode(recipient.agreementPublicKeyBase64, Base64.NO_WRAP)
        val envelope = CryptoEngine.encryptEnvelope(
            senderIdentity = localIdentity,
            recipientId = recipientPeerId,
            recipientAgreementPubKey = agrPub,
            messageId = "react-${UUID.randomUUID()}",
            plaintext = content,
            createdAt = now
        )
        val packet = MeshPacket(
            type = PacketType.ENCRYPTED_ENVELOPE,
            packetId = "pkt-${envelope.messageId}",
            senderId = localPeerId,
            recipientId = recipientPeerId,
            previousHopId = localPeerId,
            ttl = config.maxHopCount,
            payload = envelope.encode()
        )
        transmitOrQueuePacket(packet, envelope.messageId)
    }

    suspend fun sendReadReceipts(peerId: String, messageIds: List<String>) {
        if (!config.readReceiptsEnabled || messageIds.isEmpty()) return
        for (msgId in messageIds) {
            val packet = MeshPacket(
                type = PacketType.READ_RECEIPT,
                packetId = "rr-${UUID.randomUUID()}",
                senderId = localPeerId,
                recipientId = peerId,
                previousHopId = localPeerId,
                ttl = config.maxHopCount,
                payload = PayloadCodecs.encodeAck(
                    PayloadCodecs.AckPayload(referencedPacketId = "", referencedMessageId = msgId)
                )
            )
            transmitOrQueuePacket(packet, msgId, persistIfOffline = false)
        }
    }

    /**
     * Dispatches any packet (including file transfer packets) over the mesh or queues it for relay.
     */
    suspend fun transmitOrQueuePacket(
        packet: MeshPacket,
        logicalMessageId: String = packet.packetId,
        persistIfOffline: Boolean = true
    ): Boolean {
        val now = System.currentTimeMillis()
        val route = routingTable.getRoute(packet.recipientId, now)
        val nextSession = route?.let { directLinks[it.nextHopPeerId] }

        if (nextSession != null && nextSession.link.isOpen) {
            val sent = nextSession.link.sendPacket(packet)
            if (sent) {
                return true
            }
        }

        if (!persistIfOffline) return false

        // Persist opaque encrypted packet in store-and-forward queue
        val encoded = PacketCodec.encode(packet)
        enqueueRelayPacket(
            packet = packet,
            messageId = logicalMessageId,
            encodedBytes = encoded,
            status = RelayItemStatus.QUEUED
        )
        // Proactively probe mesh for a route
        discoverPeersAcrossMesh(packet.recipientId)
        return false
    }

    private suspend fun dispatchOrQueueMessage(entity: MessageEntity) {
        val recipient = peerDao.getPeer(entity.recipientId)
        if (recipient == null) {
            messageDao.updateMessageStatus(
                entity.messageId,
                MessageStatus.FAILED,
                System.currentTimeMillis(),
                "Unknown recipient identity"
            )
            return
        }
        if (recipient.trustStatus == TrustStatus.REVOKED || recipient.trustStatus == TrustStatus.KEY_CHANGED) {
            messageDao.updateMessageStatus(
                entity.messageId,
                MessageStatus.FAILED,
                System.currentTimeMillis(),
                "Blocked: recipient trust requires verification"
            )
            return
        }
        if (recipient.agreementPublicKeyBase64.isBlank()) {
            messageDao.updateMessageStatus(
                entity.messageId,
                MessageStatus.QUEUED_FOR_RELAY,
                System.currentTimeMillis(),
                "Awaiting peer public key via mesh route discovery"
            )
            discoverPeersAcrossMesh(entity.recipientId)
            return
        }

        val agrPub = Base64.decode(recipient.agreementPublicKeyBase64, Base64.NO_WRAP)
        val chatBytes = PayloadCodecs.encodeChatContent(
            PayloadCodecs.EncryptedChatContent(
                messageId = entity.messageId,
                textBody = entity.body,
                replyToMessageId = entity.replyToMessageId,
                replyToPreview = entity.replyToPreview
            )
        )
        val envelope = CryptoEngine.encryptEnvelope(
            senderIdentity = localIdentity,
            recipientId = entity.recipientId,
            recipientAgreementPubKey = agrPub,
            messageId = entity.messageId,
            plaintext = chatBytes,
            createdAt = entity.createdAt
        )
        val packet = MeshPacket(
            type = PacketType.ENCRYPTED_ENVELOPE,
            packetId = "msg-${entity.messageId}",
            senderId = localPeerId,
            recipientId = entity.recipientId,
            previousHopId = localPeerId,
            createdAt = entity.createdAt,
            expiresAt = entity.createdAt + BlueMezProtocol.DEFAULT_MESSAGE_TTL_MS,
            hopCount = 0,
            ttl = config.maxHopCount,
            payload = envelope.encode()
        )

        val now = System.currentTimeMillis()
        val route = routingTable.getRoute(entity.recipientId, now)
        val nextSession = route?.let { directLinks[it.nextHopPeerId] }

        if (nextSession != null && nextSession.link.isOpen && nextSession.link.sendPacket(packet)) {
            messageDao.updateMessageStatus(
                entity.messageId,
                MessageStatus.SENDING,
                now,
                route.routePath.joinToString(" -> ")
            )
            // Keep copy in relay queue awaiting E2E_ACK / HOP_ACK in case link drops mid-flight
            enqueueRelayPacket(packet, entity.messageId, PacketCodec.encode(packet), RelayItemStatus.FORWARDED_AWAITING_ACK)
        } else {
            messageDao.updateMessageStatus(
                entity.messageId,
                MessageStatus.QUEUED_FOR_RELAY,
                now,
                "Queued offline for mesh delivery"
            )
            enqueueRelayPacket(packet, entity.messageId, PacketCodec.encode(packet), RelayItemStatus.QUEUED)
            discoverPeersAcrossMesh(entity.recipientId)
        }
    }

    private suspend fun processPacketFromNeighbor(neighborPeerId: String, packet: MeshPacket) {
        val now = System.currentTimeMillis()
        if (packet.expiresAt <= now) return

        // Update neighbor keepalive timestamp
        directLinks[neighborPeerId]?.let { session ->
            directLinks[neighborPeerId] = session.copy(lastKeepaliveAt = now)
        }

        if (packet.type == PacketType.KEEPALIVE) return
        if (packet.type == PacketType.PEER_DISCONNECT) {
            onDirectLinkDisconnected(neighborPeerId, null)
            return
        }

        // Real-time voice call audio & signaling bypass SQLite dedup/relay storage for ultra-low latency
        if (packet.type == PacketType.CALL_AUDIO ||
            packet.type == PacketType.CALL_INVITE ||
            packet.type == PacketType.CALL_ACCEPT ||
            packet.type == PacketType.CALL_REJECT ||
            packet.type == PacketType.CALL_END
        ) {
            if (packet.recipientId == localPeerId) {
                _events.emit(MeshEvent.CallPacketArrived(packet))
            }
            return
        }

        // Compact avatar sync over direct link
        if (packet.type == PacketType.AVATAR_UPDATE) {
            if (packet.recipientId == localPeerId) {
                val av = runCatching { PayloadCodecs.decodeAvatarUpdate(packet.payload) }.getOrNull()
                if (av != null && av.avatarBytes.isNotEmpty() && av.avatarBytes.size <= 64 * 1024) {
                    _events.emit(MeshEvent.AvatarUpdateArrived(neighborPeerId, av.avatarBytes, av.updatedAt))
                }
            }
            return
        }

        // Duplicate check for all routed/control packets
        val isNew = deduplicationDao.checkAndMarkSeen(packet.packetId, now, BlueMezProtocol.DEFAULT_MESSAGE_TTL_MS)
        if (!isNew) {
            if (packet.type == PacketType.ENCRYPTED_ENVELOPE && packet.recipientId == localPeerId) {
                sendHopAck(neighborPeerId, packet.packetId, packet.packetId.removePrefix("msg-"))
            } else if (packet.type == PacketType.ROUTE_REQUEST) {
                // Record alternate backup route arriving from a different neighbor WITHOUT re-flooding
                recordAlternateRouteWithoutFlood(neighborPeerId, packet)
            }
            return
        }

        when (packet.type) {
            PacketType.ROUTE_REQUEST -> handleRouteRequest(neighborPeerId, packet)
            PacketType.ROUTE_RESPONSE -> handleRouteResponse(neighborPeerId, packet)
            PacketType.ROUTE_UPDATE -> handleRouteResponse(neighborPeerId, packet)
            PacketType.HOP_ACK -> handleHopAck(packet)
            PacketType.E2E_ACK -> handleE2eAck(neighborPeerId, packet)
            PacketType.READ_RECEIPT -> handleReadReceipt(neighborPeerId, packet)
            PacketType.TRUST_VERIFICATION -> {
                if (packet.recipientId == localPeerId) {
                    _events.emit(MeshEvent.Notice("Peer ${packet.senderId.take(8)} verified trust"))
                } else {
                    forwardOrQueuePacket(neighborPeerId, packet)
                }
            }
            PacketType.ENCRYPTED_ENVELOPE -> handleEncryptedEnvelope(neighborPeerId, packet)
            PacketType.TRANSFER_REQUEST,
            PacketType.TRANSFER_METADATA,
            PacketType.FILE_CHUNK,
            PacketType.TRANSFER_ACK,
            PacketType.TRANSFER_RESUME,
            PacketType.TRANSFER_CANCEL -> {
                if (packet.recipientId == localPeerId) {
                    sendHopAck(neighborPeerId, packet.packetId, packet.packetId)
                    _events.emit(MeshEvent.TransferPacketArrived(packet))
                } else {
                    forwardOrQueuePacket(neighborPeerId, packet)
                }
            }
            PacketType.ERROR_RESPONSE -> {
                if (packet.recipientId == localPeerId) {
                    val note = String(packet.payload, Charsets.UTF_8)
                    _events.emit(MeshEvent.Notice(note))
                } else {
                    forwardOrQueuePacket(neighborPeerId, packet)
                }
            }
            else -> Unit
        }
    }

    private suspend fun handleRouteRequest(neighborPeerId: String, packet: MeshPacket) {
        val req = runCatching { PayloadCodecs.decodeRouteRequest(packet.payload) }.getOrNull() ?: return
        // Loop prevention
        if (req.visitedPath.contains(localPeerId) || req.originPeerId == localPeerId) return

        val now = System.currentTimeMillis()
        val reversePath = listOf(localPeerId) + req.visitedPath.reversed()
        val hopsToOrigin = req.visitedPath.size
        val changed = routingTable.updateRoute(
            destinationPeerId = req.originPeerId,
            nextHopPeerId = neighborPeerId,
            hopCount = hopsToOrigin,
            routePath = reversePath,
            now = now
        )
        if (changed) routesDirty = true
        upsertIndirectPeerStub(
            peerId = req.originPeerId,
            displayName = req.originDisplayName,
            signingPublicKey = req.originSigningPublicKey,
            agreementPublicKey = req.originAgreementPublicKey,
            hopCount = hopsToOrigin,
            nextHop = neighborPeerId,
            routePath = reversePath
        )

        val forwardPath = req.visitedPath + localPeerId

        // If this node is the requested target OR this is a general mesh discovery ("*")
        if (req.targetPeerId == localPeerId || req.targetPeerId == BlueMezProtocol.BROADCAST_RECIPIENT) {
            val respPayload = PayloadCodecs.encodeRouteResponse(
                PayloadCodecs.RouteResponsePayload(
                    requestId = req.requestId,
                    responderPeerId = localPeerId,
                    responderDisplayName = config.displayName,
                    signingPublicKey = localIdentity.signingPublicKey,
                    agreementPublicKey = localIdentity.agreementPublicKey,
                    hopCount = forwardPath.size - 1,
                    routePath = forwardPath,
                    relayEnabled = config.relayEnabled
                )
            )
            val respPacket = MeshPacket(
                type = PacketType.ROUTE_RESPONSE,
                packetId = "rresp-${req.requestId}-$localPeerId-$neighborPeerId",
                senderId = localPeerId,
                recipientId = req.originPeerId,
                previousHopId = localPeerId,
                hopCount = 0,
                ttl = config.maxHopCount,
                payload = respPayload
            )
            directLinks[neighborPeerId]?.link?.sendPacket(respPacket)
        }

        // Propagate ROUTE_REQUEST further only if relay is enabled and TTL allows
        if (config.relayEnabled && packet.ttl > 1 && req.visitedPath.size < config.maxHopCount) {
            val nextReq = packet.copy(
                previousHopId = localPeerId,
                hopCount = packet.hopCount + 1,
                ttl = packet.ttl - 1,
                payload = PayloadCodecs.encodeRouteRequest(req.copy(visitedPath = forwardPath))
            )
            directLinks.values.forEach { session ->
                if (session.peerId != neighborPeerId && !forwardPath.contains(session.peerId)) {
                    session.link.sendPacket(nextReq)
                }
            }
        }
        syncRoutesToPeers()
    }

    /**
     * Records a secondary backup route when a duplicate ROUTE_REQUEST arrives over a
     * different neighbor link, and replies unicast back along that neighbor so upstream nodes
     * also learn the backup path without causing a broadcast storm.
     */
    private suspend fun recordAlternateRouteWithoutFlood(neighborPeerId: String, packet: MeshPacket) {
        val req = runCatching { PayloadCodecs.decodeRouteRequest(packet.payload) }.getOrNull() ?: return
        if (req.visitedPath.contains(localPeerId) || req.originPeerId == localPeerId) return

        val now = System.currentTimeMillis()
        val reversePath = listOf(localPeerId) + req.visitedPath.reversed()
        val hopsToOrigin = req.visitedPath.size
        val changed = routingTable.updateRoute(
            destinationPeerId = req.originPeerId,
            nextHopPeerId = neighborPeerId,
            hopCount = hopsToOrigin,
            routePath = reversePath,
            now = now
        )
        if (changed) {
            routesDirty = true
            syncRoutesToPeers()
        }
        if (req.targetPeerId == localPeerId || req.targetPeerId == BlueMezProtocol.BROADCAST_RECIPIENT) {
            val forwardPath = req.visitedPath + localPeerId
            val respPayload = PayloadCodecs.encodeRouteResponse(
                PayloadCodecs.RouteResponsePayload(
                    requestId = req.requestId,
                    responderPeerId = localPeerId,
                    responderDisplayName = config.displayName,
                    signingPublicKey = localIdentity.signingPublicKey,
                    agreementPublicKey = localIdentity.agreementPublicKey,
                    hopCount = forwardPath.size - 1,
                    routePath = forwardPath,
                    relayEnabled = config.relayEnabled
                )
            )
            directLinks[neighborPeerId]?.link?.sendPacket(
                MeshPacket(
                    type = PacketType.ROUTE_RESPONSE,
                    packetId = "rresp-${req.requestId}-$localPeerId-$neighborPeerId",
                    senderId = localPeerId,
                    recipientId = req.originPeerId,
                    previousHopId = localPeerId,
                    hopCount = 0,
                    ttl = config.maxHopCount,
                    payload = respPayload
                )
            )
        }
    }

    private suspend fun handleRouteResponse(neighborPeerId: String, packet: MeshPacket) {
        val resp = runCatching { PayloadCodecs.decodeRouteResponse(packet.payload) }.getOrNull() ?: return
        if (resp.responderPeerId == localPeerId) return

        val now = System.currentTimeMillis()
        // Update route to responder
        val myIdx = resp.routePath.indexOf(localPeerId)
        val subPath = if (myIdx >= 0) resp.routePath.subList(myIdx, resp.routePath.size) else resp.routePath
        val hopCount = (subPath.size - 1).coerceAtLeast(1)

        routingTable.updateRoute(
            destinationPeerId = resp.responderPeerId,
            nextHopPeerId = neighborPeerId,
            hopCount = hopCount,
            routePath = subPath,
            now = now
        )

        // Verify responder PeerId matches public keys before storing
        val derivedId = CryptoEngine.derivePeerId(resp.signingPublicKey, resp.agreementPublicKey)
        if (derivedId == resp.responderPeerId) {
            val existing = peerDao.getPeer(resp.responderPeerId)
            val sigB64 = Base64.encodeToString(resp.signingPublicKey, Base64.NO_WRAP)
            val agrB64 = Base64.encodeToString(resp.agreementPublicKey, Base64.NO_WRAP)
            val fingerprint = CryptoEngine.deriveFingerprint(resp.signingPublicKey, resp.agreementPublicKey)
            val keyChanged = existing != null &&
                (existing.signingPublicKeyBase64 != sigB64 || existing.agreementPublicKeyBase64 != agrB64)

            val trust = when {
                keyChanged -> TrustStatus.KEY_CHANGED
                existing != null -> existing.trustStatus
                !config.requirePeerApproval -> TrustStatus.TRUSTED
                else -> TrustStatus.UNVERIFIED
            }

            peerDao.upsertPeer(
                PeerEntity(
                    peerId = resp.responderPeerId,
                    deviceName = resp.responderDisplayName,
                    customName = existing?.customName,
                    bluetoothAddress = existing?.bluetoothAddress,
                    signingPublicKeyBase64 = sigB64,
                    agreementPublicKeyBase64 = agrB64,
                    fingerprint = fingerprint,
                    trustStatus = trust,
                    isFriend = existing?.isFriend ?: (trust == TrustStatus.TRUSTED),
                    connectivityStatus = connectivityStatusForHops(hopCount),
                    hopCount = hopCount,
                    nextHopPeerId = neighborPeerId,
                    routePath = subPath.joinToString(","),
                    relayEnabled = resp.relayEnabled,
                    lastSeenAt = now,
                    lastConnectedAt = existing?.lastConnectedAt ?: 0L
                )
            )
            if (keyChanged) {
                val sas = CryptoEngine.deriveSasCode(
                    localIdentity.signingPublicKey,
                    localIdentity.agreementPublicKey,
                    resp.signingPublicKey,
                    resp.agreementPublicKey
                )
                _events.emit(
                    MeshEvent.PeerApprovalNeeded(
                        PendingPeerApproval(
                            peerId = resp.responderPeerId,
                            deviceName = existing?.displayTitle ?: resp.responderDisplayName,
                            fingerprint = fingerprint,
                            sasCode = sas,
                            keyChangedWarning = true
                        )
                    )
                )
            }
        }

        syncRoutesToPeers()

        // If this node is an intermediate hop toward packet.recipientId, forward along reverse path
        if (packet.recipientId != localPeerId && config.relayEnabled && packet.ttl > 1) {
            val nextHop = routingTable.getNextHop(packet.recipientId, now)
            if (nextHop != null && nextHop != neighborPeerId) {
                directLinks[nextHop]?.link?.sendPacket(packet.withIncrementedHop(localPeerId))
            }
        }

        // Flush any queued messages waiting for this newly discovered route!
        flushQueuesForReachablePeers()
    }

    private suspend fun handleEncryptedEnvelope(neighborPeerId: String, packet: MeshPacket) {
        if (packet.recipientId == localPeerId) {
            val envelope = runCatching { EncryptedEnvelope.decode(packet.payload) }.getOrNull() ?: return
            val sender = peerDao.getPeer(envelope.senderId)
            if (sender == null || sender.trustStatus == TrustStatus.REVOKED || sender.trustStatus == TrustStatus.KEY_CHANGED) {
                _events.emit(
                    MeshEvent.Notice("Blocked encrypted message from unverified or revoked peer ${envelope.senderId.take(8)}")
                )
                return
            }

            val senderSigPub = Base64.decode(sender.signingPublicKeyBase64, Base64.NO_WRAP)
            val plainBytes = runCatching {
                CryptoEngine.decryptEnvelope(localIdentity, senderSigPub, envelope)
            }.getOrNull() ?: run {
                _events.emit(MeshEvent.Notice("Failed E2EE integrity verification from ${sender.displayTitle}"))
                return
            }

            val chatContent = runCatching { PayloadCodecs.decodeChatContent(plainBytes) }.getOrNull() ?: return
            val now = System.currentTimeMillis()

            // Confirm hop receipt and send genuine end-to-end acknowledgement
            sendHopAck(neighborPeerId, packet.packetId, chatContent.messageId)
            sendE2eAck(envelope.senderId, packet.packetId, chatContent.messageId)

            if (chatContent.reactionTargetId != null && chatContent.reactionEmoji != null) {
                messageDao.updateReaction(chatContent.reactionTargetId, chatContent.reactionEmoji, now)
                return
            }

            val route = routingTable.getRoute(envelope.senderId, now)
            val hops = (packet.hopCount + 1).coerceAtLeast(1)
            // Always order incoming messages strictly at the bottom using local monotonic arrival time
            // instead of the sender phone's potentially skewed wall clock.
            val orderedTs = nextMonotonicTimestamp(envelope.senderId)
            val entity = MessageEntity(
                messageId = chatContent.messageId,
                conversationPeerId = envelope.senderId,
                senderId = envelope.senderId,
                recipientId = localPeerId,
                body = chatContent.textBody,
                replyToMessageId = chatContent.replyToMessageId,
                replyToPreview = chatContent.replyToPreview,
                status = MessageStatus.DELIVERED,
                isOutgoing = false,
                createdAt = orderedTs,
                updatedAt = now,
                hopCount = hops,
                routeSummary = route?.routePath?.joinToString(" -> ") ?: "$hops hop(s)",
                isReadLocally = false
            )
            messageDao.upsertMessage(entity)
            _events.emit(MeshEvent.MessageReceived(entity, sender.displayTitle))
        } else {
            // Relay node: NEVER decrypts payload; forwards opaque encrypted packet
            forwardOrQueuePacket(neighborPeerId, packet)
        }
    }

    private suspend fun forwardOrQueuePacket(neighborPeerId: String, packet: MeshPacket) {
        if (!config.relayEnabled) {
            directLinks[neighborPeerId]?.link?.sendPacket(
                MeshPacket(
                    type = PacketType.ERROR_RESPONSE,
                    packetId = "err-${UUID.randomUUID()}",
                    senderId = localPeerId,
                    recipientId = packet.senderId,
                    ttl = config.maxHopCount,
                    payload = "Intermediate node ${config.displayName} has relay disabled".toByteArray(Charsets.UTF_8)
                )
            )
            return
        }

        if (packet.ttl <= 1 || packet.hopCount >= config.maxHopCount) {
            return
        }

        val forwarded = packet.withIncrementedHop(localPeerId)
        val encoded = PacketCodec.encode(forwarded)
        val logicalId = packet.packetId.removePrefix("msg-")

        // Send hop acknowledgement to previous hop confirming relay accepted packet
        sendHopAck(neighborPeerId, packet.packetId, logicalId)

        val now = System.currentTimeMillis()
        val route = routingTable.getRoute(packet.recipientId, now)
        val nextSession = route?.let { directLinks[it.nextHopPeerId] }

        if (nextSession != null && nextSession.peerId != neighborPeerId && nextSession.link.isOpen) {
            val sent = nextSession.link.sendPacket(forwarded)
            if (sent) {
                // Skip persisting large streaming file chunks on relay nodes once forwarded live
                if (packet.type != PacketType.FILE_CHUNK) {
                    enqueueRelayPacket(forwarded, logicalId, encoded, RelayItemStatus.FORWARDED_AWAITING_ACK)
                }
                return
            }
        }

        // Next hop unavailable: store opaque packet persistently for store-and-forward
        enqueueRelayPacket(forwarded, logicalId, encoded, RelayItemStatus.QUEUED)
        discoverPeersAcrossMesh(packet.recipientId)
    }

    private suspend fun sendHopAck(neighborPeerId: String, packetId: String, messageId: String) {
        val ack = MeshPacket(
            type = PacketType.HOP_ACK,
            packetId = "hack-${UUID.randomUUID()}",
            senderId = localPeerId,
            recipientId = neighborPeerId,
            previousHopId = localPeerId,
            ttl = 1,
            payload = PayloadCodecs.encodeAck(PayloadCodecs.AckPayload(packetId, messageId))
        )
        directLinks[neighborPeerId]?.link?.sendPacket(ack)
    }

    private suspend fun sendE2eAck(originalSenderId: String, packetId: String, messageId: String) {
        val ack = MeshPacket(
            type = PacketType.E2E_ACK,
            packetId = "e2e-${UUID.randomUUID()}",
            senderId = localPeerId,
            recipientId = originalSenderId,
            previousHopId = localPeerId,
            ttl = config.maxHopCount,
            payload = PayloadCodecs.encodeAck(PayloadCodecs.AckPayload(packetId, messageId))
        )
        transmitOrQueuePacket(ack, messageId, persistIfOffline = true)
    }

    private suspend fun handleHopAck(packet: MeshPacket) {
        val ack = runCatching { PayloadCodecs.decodeAck(packet.payload) }.getOrNull() ?: return
        val msg = messageDao.getMessage(ack.referencedMessageId)
        if (msg != null && msg.isOutgoing && (msg.status == MessageStatus.SENDING || msg.status == MessageStatus.QUEUED_FOR_RELAY)) {
            messageDao.updateMessageStatusOnly(msg.messageId, MessageStatus.FORWARDED_TO_NEXT_HOP, System.currentTimeMillis())
        }
    }

    private suspend fun handleE2eAck(neighborPeerId: String, packet: MeshPacket) {
        val ack = runCatching { PayloadCodecs.decodeAck(packet.payload) }.getOrNull() ?: return
        relayQueueDao.markDelivered(ack.referencedPacketId, ack.referencedMessageId)

        if (packet.recipientId == localPeerId) {
            val msg = messageDao.getMessage(ack.referencedMessageId)
            if (msg != null && msg.isOutgoing && msg.status != MessageStatus.READ) {
                messageDao.updateMessageStatusOnly(msg.messageId, MessageStatus.DELIVERED, System.currentTimeMillis())
            }
        } else {
            forwardOrQueuePacket(neighborPeerId, packet)
        }
    }

    private suspend fun handleReadReceipt(neighborPeerId: String, packet: MeshPacket) {
        val ack = runCatching { PayloadCodecs.decodeAck(packet.payload) }.getOrNull() ?: return
        if (packet.recipientId == localPeerId) {
            val msg = messageDao.getMessage(ack.referencedMessageId)
            if (msg != null && msg.isOutgoing) {
                messageDao.updateMessageStatusOnly(msg.messageId, MessageStatus.READ, System.currentTimeMillis())
            }
        } else {
            forwardOrQueuePacket(neighborPeerId, packet)
        }
    }

    private suspend fun enqueueRelayPacket(
        packet: MeshPacket,
        messageId: String,
        encodedBytes: ByteArray,
        status: RelayItemStatus
    ) {
        val now = System.currentTimeMillis()
        val usedBytes = relayQueueDao.getActiveRelayStorageBytes()
        if (usedBytes + encodedBytes.size > config.relayStorageLimitBytes) {
            _events.emit(MeshEvent.Notice("Relay storage limit reached; could not queue additional packets"))
            return
        }
        relayQueueDao.insertRelayItem(
            RelayQueueEntity(
                packetId = packet.packetId,
                messageId = messageId,
                senderId = packet.senderId,
                recipientId = packet.recipientId,
                packetType = packet.type.name,
                encodedPacket = encodedBytes,
                sizeBytes = encodedBytes.size.toLong(),
                hopCount = packet.hopCount,
                ttl = packet.ttl,
                createdAt = now,
                expiresAt = packet.expiresAt,
                nextRetryAt = now,
                retryCount = 0,
                status = status
            )
        )
    }

    suspend fun flushQueuesForReachablePeers() {
        val now = System.currentTimeMillis()
        // 1. Flush queued relay items
        val eligible = relayQueueDao.getEligibleRelayItems(now)
        for (item in eligible) {
            val route = routingTable.getRoute(item.recipientId, now) ?: continue
            val session = directLinks[route.nextHopPeerId] ?: continue
            if (!session.link.isOpen) continue

            val packet = runCatching { PacketCodec.decodeFrameBytes(item.encodedPacket) }.getOrNull() ?: continue
            if (session.link.sendPacket(packet)) {
                relayQueueDao.updateRelayAttempt(
                    packetId = item.packetId,
                    status = RelayItemStatus.FORWARDED_AWAITING_ACK,
                    retryCount = item.retryCount + 1,
                    nextRetryAt = now + 20_000L
                )
                val msg = messageDao.getMessage(item.messageId)
                if (msg != null && msg.isOutgoing && msg.status == MessageStatus.QUEUED_FOR_RELAY) {
                    messageDao.updateMessageStatus(
                        msg.messageId,
                        MessageStatus.FORWARDED_TO_NEXT_HOP,
                        now,
                        route.routePath.joinToString(" -> ")
                    )
                }
            }
        }

        // 2. Retry any locally queued outgoing messages if route now exists
        val queuedMessages = messageDao.getAllQueuedOutgoing()
        for (msg in queuedMessages) {
            if (routingTable.getRoute(msg.recipientId, now) != null) {
                dispatchOrQueueMessage(msg)
            }
        }
    }

    private suspend fun runMaintenanceTick() {
        val now = System.currentTimeMillis()
        val pruned = routingTable.pruneExpired(now)
        if (pruned > 0) routesDirty = true
        relayQueueDao.expireOldItems(now)
        relayQueueDao.pruneCompleted(now - 24L * 60L * 60L * 1000L)
        deduplicationDao.pruneExpired(now)

        if (directLinks.isNotEmpty()) {
            // Send lightweight keepalives to active direct links
            val keepalive = MeshPacket(
                type = PacketType.KEEPALIVE,
                packetId = "ka-${UUID.randomUUID()}",
                senderId = localPeerId,
                recipientId = BlueMezProtocol.BROADCAST_RECIPIENT,
                ttl = 1
            )
            directLinks.values.forEach { session ->
                session.link.sendPacket(keepalive)
            }
            if (needsRecoveryProbe) {
                discoverPeersAcrossMesh(BlueMezProtocol.BROADCAST_RECIPIENT, force = false)
            }
        }
        flushQueuesForReachablePeers()
        val stillQueued = relayQueueDao.getActiveRelayStorageBytes() > 0L ||
            messageDao.getAllQueuedOutgoing().isNotEmpty()
        if (!stillQueued && directLinks.isNotEmpty()) {
            needsRecoveryProbe = false
        }
        syncRoutesToPeers(force = pruned > 0)
    }

    private suspend fun upsertIndirectPeerStub(
        peerId: String,
        displayName: String,
        signingPublicKey: ByteArray,
        agreementPublicKey: ByteArray,
        hopCount: Int,
        nextHop: String,
        routePath: List<String>
    ) {
        val existing = peerDao.getPeer(peerId)
        val now = System.currentTimeMillis()
        val hasValidKeys = signingPublicKey.isNotEmpty() && agreementPublicKey.isNotEmpty() &&
            CryptoEngine.derivePeerId(signingPublicKey, agreementPublicKey) == peerId
        val sigB64 = if (hasValidKeys) Base64.encodeToString(signingPublicKey, Base64.NO_WRAP) else existing?.signingPublicKeyBase64.orEmpty()
        val agrB64 = if (hasValidKeys) Base64.encodeToString(agreementPublicKey, Base64.NO_WRAP) else existing?.agreementPublicKeyBase64.orEmpty()
        val fingerprint = if (hasValidKeys) CryptoEngine.deriveFingerprint(signingPublicKey, agreementPublicKey) else existing?.fingerprint.orEmpty()

        if (existing != null) {
            if (hasValidKeys && existing.agreementPublicKeyBase64.isBlank()) {
                peerDao.upsertPeer(
                    existing.copy(
                        signingPublicKeyBase64 = sigB64,
                        agreementPublicKeyBase64 = agrB64,
                        fingerprint = fingerprint,
                        connectivityStatus = connectivityStatusForHops(hopCount),
                        hopCount = hopCount,
                        nextHopPeerId = nextHop,
                        routePath = routePath.joinToString(","),
                        lastSeenAt = now
                    )
                )
            } else {
                peerDao.updateRouteState(
                    peerId = peerId,
                    status = connectivityStatusForHops(hopCount),
                    hopCount = hopCount,
                    nextHop = nextHop,
                    routePath = routePath.joinToString(","),
                    lastSeenAt = now
                )
            }
        } else if (displayName.isNotBlank()) {
            val trust = if (!config.requirePeerApproval && hasValidKeys) TrustStatus.TRUSTED else TrustStatus.UNVERIFIED
            peerDao.upsertPeer(
                PeerEntity(
                    peerId = peerId,
                    deviceName = displayName,
                    signingPublicKeyBase64 = sigB64,
                    agreementPublicKeyBase64 = agrB64,
                    fingerprint = fingerprint,
                    trustStatus = trust,
                    isFriend = trust == TrustStatus.TRUSTED,
                    connectivityStatus = connectivityStatusForHops(hopCount),
                    hopCount = hopCount,
                    nextHopPeerId = nextHop,
                    routePath = routePath.joinToString(","),
                    lastSeenAt = now
                )
            )
        }
    }

    private suspend fun syncRoutesToPeers(force: Boolean = false) {
        if (!force && !routesDirty) return
        routesDirty = false
        val now = System.currentTimeMillis()
        val routes = routingTable.getAllActiveRoutes(now)
        _activeRoutes.value = routes
        val byDest = routes.associateBy { it.destinationPeerId }
        val allPeers = peerDao.getAllPeers()
        for (peer in allPeers) {
            val route = byDest[peer.peerId]
            val targetStatus = when {
                directLinks.containsKey(peer.peerId) -> PeerConnectivityStatus.DIRECTLY_CONNECTED
                route != null -> connectivityStatusForHops(route.hopCount)
                peer.connectivityStatus == PeerConnectivityStatus.TEMPORARILY_UNREACHABLE ->
                    PeerConnectivityStatus.TEMPORARILY_UNREACHABLE
                else -> PeerConnectivityStatus.OFFLINE
            }
            val targetHops = if (directLinks.containsKey(peer.peerId)) 1 else (route?.hopCount ?: -1)
            val targetNext = if (directLinks.containsKey(peer.peerId)) peer.peerId else route?.nextHopPeerId
            val targetPath = if (directLinks.containsKey(peer.peerId)) "$localPeerId,${peer.peerId}" else (route?.routePath?.joinToString(",") ?: "")

            if (peer.connectivityStatus != targetStatus || peer.hopCount != targetHops || peer.nextHopPeerId != targetNext) {
                peerDao.updateRouteState(
                    peerId = peer.peerId,
                    status = targetStatus,
                    hopCount = targetHops,
                    nextHop = targetNext,
                    routePath = targetPath,
                    lastSeenAt = if (targetHops > 0) now else peer.lastSeenAt
                )
            }
        }
    }

    private fun connectivityStatusForHops(hopCount: Int): PeerConnectivityStatus = when {
        hopCount <= 0 -> PeerConnectivityStatus.ROUTE_UNAVAILABLE
        hopCount == 1 -> PeerConnectivityStatus.DIRECTLY_CONNECTED
        hopCount == 2 -> PeerConnectivityStatus.REACHABLE_ONE_RELAY
        else -> PeerConnectivityStatus.REACHABLE_MULTI_RELAY
    }
}
