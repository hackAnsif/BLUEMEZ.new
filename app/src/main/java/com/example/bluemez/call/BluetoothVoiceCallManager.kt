package com.example.bluemez.call

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.util.Base64
import com.example.bluemez.crypto.CryptoEngine
import com.example.bluemez.crypto.IdentityKeyPairBundle
import com.example.bluemez.data.PeerDao
import com.example.bluemez.data.TrustStatus
import com.example.bluemez.mesh.MeshEvent
import com.example.bluemez.mesh.MeshRouter
import com.example.bluemez.protocol.MeshPacket
import com.example.bluemez.protocol.PacketType
import com.example.bluemez.protocol.PayloadCodecs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.abs

enum class CallPhase {
    IDLE,
    OUTGOING_RINGING,
    INCOMING_RINGING,
    ACTIVE,
    ENDED
}

data class VoiceCallUiState(
    val phase: CallPhase = CallPhase.IDLE,
    val callId: String? = null,
    val peerId: String? = null,
    val peerName: String = "",
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val elapsedSeconds: Long = 0L,
    val localAudioLevel: Float = 0f,
    val remoteAudioLevel: Float = 0f,
    val endReason: String? = null
)

/**
 * Pure-Kotlin G.711 µ-law codec for ultra-low-CPU 2:1 voice compression over Bluetooth RFCOMM.
 * 16 kHz 16-bit PCM (32 KB/s) -> 8-bit µ-law (16 KB/s), 40 ms frames (640 bytes/frame).
 */
object MuLawCodec {
    private const val BIAS = 0x84
    private const val CLIP = 32635

    private val expLut = intArrayOf(
        0, 0, 1, 1, 2, 2, 2, 2,
        3, 3, 3, 3, 3, 3, 3, 3,
        4, 4, 4, 4, 4, 4, 4, 4,
        4, 4, 4, 4, 4, 4, 4, 4,
        5, 5, 5, 5, 5, 5, 5, 5,
        5, 5, 5, 5, 5, 5, 5, 5,
        5, 5, 5, 5, 5, 5, 5, 5,
        5, 5, 5, 5, 5, 5, 5, 5,
        6, 6, 6, 6, 6, 6, 6, 6,
        6, 6, 6, 6, 6, 6, 6, 6,
        6, 6, 6, 6, 6, 6, 6, 6,
        6, 6, 6, 6, 6, 6, 6, 6,
        6, 6, 6, 6, 6, 6, 6, 6,
        6, 6, 6, 6, 6, 6, 6, 6,
        6, 6, 6, 6, 6, 6, 6, 6,
        6, 6, 6, 6, 6, 6, 6, 6,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7
    )

    fun encode(pcm: ShortArray, sampleCount: Int = pcm.size): ByteArray {
        val out = ByteArray(sampleCount)
        for (i in 0 until sampleCount) {
            var sample = pcm[i].toInt()
            val sign = (sample shr 8) and 0x80
            if (sign != 0) sample = -sample
            if (sample > CLIP) sample = CLIP
            sample += BIAS
            val exponent = expLut[(sample shr 7) and 0xFF]
            val mantissa = (sample shr (exponent + 3)) and 0x0F
            out[i] = (sign or (exponent shl 4) or mantissa).inv().toByte()
        }
        return out
    }

    fun decode(encoded: ByteArray, dest: ShortArray = ShortArray(encoded.size)): ShortArray {
        for (i in encoded.indices) {
            val ulaw = encoded[i].toInt().inv() and 0xFF
            val sign = ulaw and 0x80
            val exponent = (ulaw and 0x70) shr 4
            val mantissa = ulaw and 0x0F
            var sample = ((mantissa shl 3) + BIAS) shl exponent
            sample -= BIAS
            dest[i] = (if (sign != 0) -sample else sample).coerceIn(-32768, 32767).toShort()
        }
        return dest
    }
}

/**
 * Direct low-latency encrypted Bluetooth Classic RFCOMM voice call manager.
 *
 * Security: Fresh per-call ECDH P-256 + HKDF-SHA256 + AES-256-GCM session key.
 * Performance: 16 kHz mono G.711 µ-law (16 KB/s), 40 ms frames, skips SQLite dedup/relay queues,
 * attaches hardware AcousticEchoCanceler and NoiseSuppressor when available.
 */
class BluetoothVoiceCallManager(
    private val context: Context,
    private val localIdentity: IdentityKeyPairBundle,
    private val peerDao: PeerDao,
    private val meshRouter: MeshRouter,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val FRAME_SAMPLES = 640 // 40 ms at 16 kHz
        private const val RING_TIMEOUT_MS = 35_000L
        private const val ENDED_BANNER_MS = 1_800L
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _state = MutableStateFlow(VoiceCallUiState())
    val state: StateFlow<VoiceCallUiState> = _state.asStateFlow()

    @Volatile
    private var activeSessionKey: ByteArray? = null
    @Volatile
    private var sendSeq: Int = 0
    @Volatile
    private var lastPlayedSeq: Int = -1
    @Volatile
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    @Volatile
    private var previousSpeakerState: Boolean = false

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    private var captureJob: Job? = null
    private var timerJob: Job? = null
    private var ringTimeoutJob: Job? = null
    private var endClearJob: Job? = null
    private var pcmDecodeScratch = ShortArray(FRAME_SAMPLES)

    init {
        meshRouter.events
            .onEach { event ->
                when (event) {
                    is MeshEvent.CallPacketArrived -> handleIncomingPacket(event.packet)
                    is MeshEvent.RelayRecoveryNeeded -> {
                        val currentPeer = _state.value.peerId
                        if (currentPeer != null && currentPeer == event.failedNeighborId &&
                            _state.value.phase != CallPhase.IDLE && _state.value.phase != CallPhase.ENDED
                        ) {
                            endCallInternal(notifyRemote = false, reason = "Bluetooth connection lost")
                        }
                    }
                    else -> Unit
                }
            }
            .launchIn(scope)
    }

    fun startOutgoingCall(peerId: String): Result<Unit> {
        if (_state.value.phase != CallPhase.IDLE) {
            return Result.failure(IllegalStateException("Another call is already in progress"))
        }
        if (!meshRouter.isDirectlyConnected(peerId)) {
            return Result.failure(IllegalStateException("Voice calling requires a direct Bluetooth connection"))
        }

        endClearJob?.cancel()
        val callId = UUID.randomUUID().toString()
        scope.launch {
            val peer = peerDao.getPeer(peerId)
            if (peer == null || peer.trustStatus == TrustStatus.REVOKED || peer.trustStatus == TrustStatus.KEY_CHANGED) {
                endCallInternal(notifyRemote = false, reason = "Verify peer trust before calling")
                return@launch
            }
            val agrPub = runCatching { Base64.decode(peer.agreementPublicKeyBase64, Base64.NO_WRAP) }.getOrNull()
            if (agrPub == null || agrPub.isEmpty()) {
                endCallInternal(notifyRemote = false, reason = "Peer encryption key unavailable")
                return@launch
            }

            val (sessionKey, ephPub, keySig) = CryptoEngine.deriveTransferSessionKeySender(
                senderIdentity = localIdentity,
                recipientId = peerId,
                recipientAgreementPubKey = agrPub,
                transferId = "call-$callId"
            )
            activeSessionKey = sessionKey
            sendSeq = 0
            lastPlayedSeq = -1

            _state.value = VoiceCallUiState(
                phase = CallPhase.OUTGOING_RINGING,
                callId = callId,
                peerId = peerId,
                peerName = peer.displayTitle
            )

            val invite = MeshPacket(
                type = PacketType.CALL_INVITE,
                packetId = "cinv-$callId",
                senderId = localIdentity.peerId,
                recipientId = peerId,
                ttl = 1,
                payload = PayloadCodecs.encodeCallSignal(
                    PayloadCodecs.CallSignalPayload(
                        callId = callId,
                        callerName = meshRouter.config.displayName,
                        sampleRate = SAMPLE_RATE_HZ,
                        ephemeralPublicKey = ephPub,
                        keySignature = keySig
                    )
                )
            )
            if (!meshRouter.sendDirectPacket(peerId, invite)) {
                endCallInternal(notifyRemote = false, reason = "Could not reach peer directly")
                return@launch
            }
            startRingTimeout(callId)
        }
        return Result.success(Unit)
    }

    fun acceptIncomingCall() {
        val current = _state.value
        val callId = current.callId ?: return
        val peerId = current.peerId ?: return
        if (current.phase != CallPhase.INCOMING_RINGING) return
        ringTimeoutJob?.cancel()

        scope.launch {
            val accept = MeshPacket(
                type = PacketType.CALL_ACCEPT,
                packetId = "cacc-$callId",
                senderId = localIdentity.peerId,
                recipientId = peerId,
                ttl = 1,
                payload = PayloadCodecs.encodeCallSignal(
                    PayloadCodecs.CallSignalPayload(
                        callId = callId,
                        callerName = meshRouter.config.displayName,
                        sampleRate = SAMPLE_RATE_HZ
                    )
                )
            )
            if (!meshRouter.sendDirectPacket(peerId, accept)) {
                endCallInternal(notifyRemote = false, reason = "Peer disconnected")
                return@launch
            }
            activateCallAudio(callId, peerId)
        }
    }

    fun rejectIncomingCall(reason: String = "Declined") {
        val current = _state.value
        val callId = current.callId ?: return
        val peerId = current.peerId ?: return
        scope.launch {
            meshRouter.sendDirectPacket(
                peerId,
                MeshPacket(
                    type = PacketType.CALL_REJECT,
                    packetId = "crej-$callId",
                    senderId = localIdentity.peerId,
                    recipientId = peerId,
                    ttl = 1,
                    payload = PayloadCodecs.encodeCallSignal(
                        PayloadCodecs.CallSignalPayload(callId = callId, callerName = meshRouter.config.displayName, reason = reason)
                    )
                )
            )
            endCallInternal(notifyRemote = false, reason = reason)
        }
    }

    fun endCall() {
        endCallInternal(notifyRemote = true, reason = "Call ended")
    }

    fun toggleMute() {
        _state.value = _state.value.copy(isMuted = !_state.value.isMuted)
    }

    fun toggleSpeaker() {
        val next = !_state.value.isSpeakerOn
        applySpeakerRoute(next)
        _state.value = _state.value.copy(isSpeakerOn = next)
    }

    fun dismissEndedState() {
        if (_state.value.phase == CallPhase.ENDED) {
            endClearJob?.cancel()
            _state.value = VoiceCallUiState()
        }
    }

    private suspend fun handleIncomingPacket(packet: MeshPacket) {
        when (packet.type) {
            PacketType.CALL_INVITE -> {
                val signal = runCatching { PayloadCodecs.decodeCallSignal(packet.payload) }.getOrNull() ?: return
                if (_state.value.phase != CallPhase.IDLE) {
                    // Automatically reply busy
                    meshRouter.sendDirectPacket(
                        packet.senderId,
                        MeshPacket(
                            type = PacketType.CALL_REJECT,
                            packetId = "cbusy-${signal.callId}",
                            senderId = localIdentity.peerId,
                            recipientId = packet.senderId,
                            ttl = 1,
                            payload = PayloadCodecs.encodeCallSignal(
                                PayloadCodecs.CallSignalPayload(signal.callId, meshRouter.config.displayName, reason = "Busy")
                            )
                        )
                    )
                    return
                }

                val peer = peerDao.getPeer(packet.senderId)
                if (peer == null || peer.trustStatus == TrustStatus.REVOKED || peer.trustStatus == TrustStatus.KEY_CHANGED) {
                    return
                }
                val senderSigPub = runCatching { Base64.decode(peer.signingPublicKeyBase64, Base64.NO_WRAP) }.getOrNull() ?: return
                val sessionKey = runCatching {
                    CryptoEngine.deriveTransferSessionKeyRecipient(
                        recipientIdentity = localIdentity,
                        senderId = packet.senderId,
                        senderSigningPubKey = senderSigPub,
                        transferId = "call-${signal.callId}",
                        ephemeralPublicKey = signal.ephemeralPublicKey,
                        keySignature = signal.keySignature
                    )
                }.getOrNull() ?: return

                endClearJob?.cancel()
                activeSessionKey = sessionKey
                sendSeq = 0
                lastPlayedSeq = -1
                _state.value = VoiceCallUiState(
                    phase = CallPhase.INCOMING_RINGING,
                    callId = signal.callId,
                    peerId = packet.senderId,
                    peerName = peer.displayTitle.ifBlank { signal.callerName }
                )
                startRingTimeout(signal.callId)
            }

            PacketType.CALL_ACCEPT -> {
                val signal = runCatching { PayloadCodecs.decodeCallSignal(packet.payload) }.getOrNull() ?: return
                val current = _state.value
                if (current.phase == CallPhase.OUTGOING_RINGING && current.callId == signal.callId && current.peerId == packet.senderId) {
                    ringTimeoutJob?.cancel()
                    activateCallAudio(signal.callId, packet.senderId)
                }
            }

            PacketType.CALL_REJECT -> {
                val signal = runCatching { PayloadCodecs.decodeCallSignal(packet.payload) }.getOrNull() ?: return
                if (_state.value.callId == signal.callId) {
                    endCallInternal(notifyRemote = false, reason = signal.reason.ifBlank { "Call declined" })
                }
            }

            PacketType.CALL_END -> {
                val signal = runCatching { PayloadCodecs.decodeCallSignal(packet.payload) }.getOrNull() ?: return
                if (_state.value.callId == signal.callId) {
                    endCallInternal(notifyRemote = false, reason = "Call ended")
                }
            }

            PacketType.CALL_AUDIO -> {
                handleIncomingAudioFrame(packet)
            }

            else -> Unit
        }
    }

    private fun handleIncomingAudioFrame(packet: MeshPacket) {
        val current = _state.value
        val key = activeSessionKey ?: return
        val track = audioTrack ?: return
        if (current.phase != CallPhase.ACTIVE || packet.senderId != current.peerId) return

        val audio = runCatching { PayloadCodecs.decodeCallAudio(packet.payload) }.getOrNull() ?: return
        if (audio.callId != current.callId) return
        if (audio.sequence <= lastPlayedSeq) return
        lastPlayedSeq = audio.sequence

        val ulawBytes = runCatching {
            CryptoEngine.decryptChunk(
                sessionKey = key,
                transferId = "call-${audio.callId}",
                chunkIndex = audio.sequence,
                iv = audio.iv,
                encryptedChunk = audio.encryptedFrame
            )
        }.getOrNull() ?: return

        if (pcmDecodeScratch.size != ulawBytes.size) {
            pcmDecodeScratch = ShortArray(ulawBytes.size)
        }
        MuLawCodec.decode(ulawBytes, pcmDecodeScratch)

        // Compute light remote level for UI ring visualization
        var peak = 0
        val step = (pcmDecodeScratch.size / 16).coerceAtLeast(1)
        var i = 0
        while (i < pcmDecodeScratch.size) {
            val v = abs(pcmDecodeScratch[i].toInt())
            if (v > peak) peak = v
            i += step
        }
        val level = (peak / 18_000f).coerceIn(0f, 1f)
        _state.value = _state.value.copy(remoteAudioLevel = level)

        runCatching {
            track.write(pcmDecodeScratch, 0, pcmDecodeScratch.size, AudioTrack.WRITE_NON_BLOCKING)
        }
    }

    @SuppressLint("MissingPermission")
    private fun activateCallAudio(callId: String, peerId: String) {
        val key = activeSessionKey ?: run {
            endCallInternal(notifyRemote = true, reason = "Audio encryption error")
            return
        }

        previousAudioMode = audioManager.mode
        @Suppress("DEPRECATION")
        previousSpeakerState = audioManager.isSpeakerphoneOn
        runCatching { audioManager.mode = AudioManager.MODE_IN_COMMUNICATION }
        applySpeakerRoute(_state.value.isSpeakerOn)

        val minRecBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_SAMPLES * 2)

        val minPlayBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_SAMPLES * 4)

        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minRecBuf * 2
            )
        }.getOrNull()

        val trackBuilder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE_HZ)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(minPlayBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }
        val track = runCatching { trackBuilder.build() }.getOrNull()

        if (record == null || record.state != AudioRecord.STATE_INITIALIZED ||
            track == null || track.state != AudioTrack.STATE_INITIALIZED
        ) {
            runCatching { record?.release() }
            runCatching { track?.release() }
            endCallInternal(notifyRemote = true, reason = "Microphone unavailable")
            return
        }

        // Attach hardware echo cancellation & noise suppression when present
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = runCatching { AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true } }.getOrNull()
        }
        if (NoiseSuppressor.isAvailable()) {
            noiseSuppressor = runCatching { NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true } }.getOrNull()
        }

        audioRecord = record
        audioTrack = track
        runCatching { track.play() }
        runCatching { record.startRecording() }

        _state.value = _state.value.copy(
            phase = CallPhase.ACTIVE,
            elapsedSeconds = 0L
        )

        timerJob?.cancel()
        timerJob = scope.launch {
            val started = System.currentTimeMillis()
            while (isActive && _state.value.phase == CallPhase.ACTIVE) {
                delay(1_000L)
                _state.value = _state.value.copy(elapsedSeconds = (System.currentTimeMillis() - started) / 1000L)
            }
        }

        captureJob?.cancel()
        captureJob = scope.launch(Dispatchers.IO) {
            val pcmBuf = ShortArray(FRAME_SAMPLES)
            while (isActive && _state.value.phase == CallPhase.ACTIVE) {
                val read = runCatching { record.read(pcmBuf, 0, FRAME_SAMPLES) }.getOrDefault(-1)
                if (read <= 0) {
                    delay(10L)
                    continue
                }
                if (_state.value.isMuted) {
                    _state.value = _state.value.copy(localAudioLevel = 0f)
                    continue
                }

                // Light peak meter for live pulsing UI
                var peak = 0
                val step = (read / 16).coerceAtLeast(1)
                var i = 0
                while (i < read) {
                    val v = abs(pcmBuf[i].toInt())
                    if (v > peak) peak = v
                    i += step
                }
                _state.value = _state.value.copy(localAudioLevel = (peak / 18_000f).coerceIn(0f, 1f))

                val ulaw = MuLawCodec.encode(pcmBuf, read)
                val seq = sendSeq++
                val (iv, enc) = CryptoEngine.encryptChunk(
                    sessionKey = key,
                    transferId = "call-$callId",
                    chunkIndex = seq,
                    plainChunk = ulaw
                )
                val pkt = MeshPacket(
                    type = PacketType.CALL_AUDIO,
                    packetId = "caud-${callId.take(8)}-$seq",
                    senderId = localIdentity.peerId,
                    recipientId = peerId,
                    ttl = 1,
                    payload = PayloadCodecs.encodeCallAudio(
                        PayloadCodecs.CallAudioPayload(
                            callId = callId,
                            sequence = seq,
                            iv = iv,
                            encryptedFrame = enc
                        )
                    )
                )
                meshRouter.sendDirectPacket(peerId, pkt)
            }
        }
    }

    private fun startRingTimeout(callId: String) {
        ringTimeoutJob?.cancel()
        ringTimeoutJob = scope.launch {
            delay(RING_TIMEOUT_MS)
            val current = _state.value
            if (current.callId == callId &&
                (current.phase == CallPhase.OUTGOING_RINGING || current.phase == CallPhase.INCOMING_RINGING)
            ) {
                endCallInternal(notifyRemote = true, reason = "No answer")
            }
        }
    }

    private fun endCallInternal(notifyRemote: Boolean, reason: String) {
        val current = _state.value
        val callId = current.callId
        val peerId = current.peerId

        ringTimeoutJob?.cancel()
        timerJob?.cancel()
        captureJob?.cancel()
        ringTimeoutJob = null
        timerJob = null
        captureJob = null

        releaseAudio()

        if (notifyRemote && callId != null && peerId != null) {
            scope.launch {
                meshRouter.sendDirectPacket(
                    peerId,
                    MeshPacket(
                        type = PacketType.CALL_END,
                        packetId = "cend-$callId-${System.currentTimeMillis()}",
                        senderId = localIdentity.peerId,
                        recipientId = peerId,
                        ttl = 1,
                        payload = PayloadCodecs.encodeCallSignal(
                            PayloadCodecs.CallSignalPayload(callId, meshRouter.config.displayName, reason = reason)
                        )
                    )
                )
            }
        }

        activeSessionKey = null
        _state.value = current.copy(
            phase = CallPhase.ENDED,
            localAudioLevel = 0f,
            remoteAudioLevel = 0f,
            endReason = reason
        )

        endClearJob?.cancel()
        endClearJob = scope.launch {
            delay(ENDED_BANNER_MS)
            if (_state.value.phase == CallPhase.ENDED) {
                _state.value = VoiceCallUiState()
            }
        }
    }

    private fun releaseAudio() {
        runCatching { echoCanceler?.release() }
        runCatching { noiseSuppressor?.release() }
        echoCanceler = null
        noiseSuppressor = null

        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null

        runCatching { audioTrack?.pause() }
        runCatching { audioTrack?.flush() }
        runCatching { audioTrack?.release() }
        audioTrack = null

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = previousSpeakerState
            }
            audioManager.mode = previousAudioMode
        }
    }

    private fun applySpeakerRoute(enabled: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (enabled) {
                    val speaker = audioManager.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    if (speaker != null) audioManager.setCommunicationDevice(speaker)
                } else {
                    val earpiece = audioManager.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                    }
                    if (earpiece != null) audioManager.setCommunicationDevice(earpiece)
                    else audioManager.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = enabled
            }
        }
    }

    fun release() {
        if (_state.value.phase != CallPhase.IDLE) {
            endCallInternal(notifyRemote = true, reason = "Call ended")
        }
        releaseAudio()
    }
}
