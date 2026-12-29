package com.example.bluemez.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.bluemez.BlueMezApplication
import com.example.bluemez.audio.VoicePlaybackState
import com.example.bluemez.audio.VoiceRecordingState
import com.example.bluemez.bluetooth.BluetoothTransportState
import com.example.bluemez.bluetooth.DiscoveredBluetoothDevice
import com.example.bluemez.call.VoiceCallUiState
import com.example.bluemez.crypto.CryptoEngine
import com.example.bluemez.data.BlueMezSettings
import com.example.bluemez.data.ChatWallpaperConfig
import com.example.bluemez.data.ConversationSummaryRow
import com.example.bluemez.data.FileTransferEntity
import com.example.bluemez.data.LanguagePreference
import com.example.bluemez.data.MessageEntity
import com.example.bluemez.data.PeerEntity
import com.example.bluemez.data.RelayQueueEntity
import com.example.bluemez.data.TrustStatus
import com.example.bluemez.mesh.DirectConnectionSession
import com.example.bluemez.mesh.MeshEvent
import com.example.bluemez.mesh.PendingPeerApproval
import com.example.bluemez.mesh.RouteEntry
import com.example.bluemez.protocol.BlueMezProtocol
import com.example.bluemez.service.BlueMezMeshService
import com.example.bluemez.transfer.FileValidation
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class BlueMezViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as BlueMezApplication).container
    private val db = container.database

    val localIdentity = container.localIdentity

    val settings: StateFlow<BlueMezSettings> = container.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, BlueMezSettings())

    val bluetoothState: StateFlow<BluetoothTransportState> = container.bluetoothTransport.state
    val discoveredDevices: StateFlow<List<DiscoveredBluetoothDevice>> = container.bluetoothTransport.discoveredDevices
    val bondedDevices: StateFlow<List<DiscoveredBluetoothDevice>> = container.bluetoothTransport.bondedDevices

    val isMeshServiceRunning: StateFlow<Boolean> = BlueMezMeshService.isRunning
    val activeSessions: StateFlow<List<DirectConnectionSession>> = container.meshRouter.activeSessions
    val activeRoutes: StateFlow<List<RouteEntry>> = container.meshRouter.activeRoutes
    val pendingApprovals: StateFlow<List<PendingPeerApproval>> = container.meshRouter.pendingApprovals

    val allPeers: StateFlow<List<PeerEntity>> = db.peerDao().observeAllPeers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val friends: StateFlow<List<PeerEntity>> = db.peerDao().observeFriends()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conversationSummaries: StateFlow<List<ConversationSummaryRow>> = db.messageDao().observeConversationSummaries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val relayQueue: StateFlow<List<RelayQueueEntity>> = db.relayQueueDao().observeRelayQueue()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val relayStorageUsedBytes: StateFlow<Long> = db.relayQueueDao().observeActiveRelayStorageBytes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val transfers: StateFlow<List<FileTransferEntity>> = db.fileTransferDao().observeAllTransfers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val voiceRecordingState: StateFlow<VoiceRecordingState> = container.voiceMessageManager.recordingState
    val voicePlaybackState: StateFlow<VoicePlaybackState> = container.voiceMessageManager.playbackState
    val voiceCallState: StateFlow<VoiceCallUiState> = container.voiceCallManager.state

    private val _mediaStorageBytes = MutableStateFlow(computeTotalLocalMediaBytes())
    val mediaStorageBytes: StateFlow<Long> = _mediaStorageBytes.asStateFlow()

    private val _uiNotices = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val uiNotices: SharedFlow<String> = _uiNotices.asSharedFlow()

    private val _connectingAddress = MutableStateFlow<String?>(null)
    val connectingAddress: StateFlow<String?> = _connectingAddress.asStateFlow()

    init {
        viewModelScope.launch {
            container.bluetoothTransport.events.collect { ev ->
                if (ev is com.example.bluemez.bluetooth.TransportEvent.Error) {
                    _uiNotices.emit(ev.message)
                }
            }
        }
        viewModelScope.launch {
            container.meshRouter.events.collect { ev ->
                if (ev is MeshEvent.Notice) {
                    _uiNotices.emit(ev.text)
                }
            }
        }
    }

    fun requiredPermissions(): Array<String> = container.bluetoothTransport.requiredRuntimePermissions()

    fun onPermissionsUpdated() {
        container.bluetoothTransport.refreshState()
    }

    fun refreshBluetoothAndStorage() {
        container.bluetoothTransport.refreshState()
        _mediaStorageBytes.value = computeTotalLocalMediaBytes()
    }

    private fun computeTotalLocalMediaBytes(): Long =
        container.fileTransferEngine.getMediaStorageUsedBytes() +
            container.voiceMessageManager.getVoiceStorageUsedBytes() +
            container.localMediaManager.getStorageUsedBytes()

    fun emitNotice(message: String) {
        _uiNotices.tryEmit(message)
    }

    fun startMeshNode() {
        val bt = container.bluetoothTransport.state.value
        if (!bt.isSupported) {
            _uiNotices.tryEmit("Bluetooth hardware is not available on this device")
            return
        }
        if (!bt.connectPermissionGranted || !bt.scanPermissionGranted) {
            _uiNotices.tryEmit("Grant Nearby Devices permissions first")
            return
        }
        if (!bt.isEnabled) {
            _uiNotices.tryEmit("Turn on Bluetooth to start the BlueMez mesh node")
            return
        }
        BlueMezMeshService.start(getApplication())
        _uiNotices.tryEmit("BlueMez mesh node started")
    }

    fun stopMeshNode() {
        BlueMezMeshService.stop(getApplication())
        _uiNotices.tryEmit("BlueMez mesh node stopped")
    }

    fun startScan() {
        container.bluetoothTransport.startDiscovery()
    }

    fun stopScan() {
        container.bluetoothTransport.stopDiscovery()
    }

    fun connectToBluetoothDevice(address: String) {
        viewModelScope.launch {
            _connectingAddress.value = address
            if (!BlueMezMeshService.isRunning.value) {
                BlueMezMeshService.start(getApplication())
            }
            val result = container.bluetoothTransport.connectToDevice(address)
            _connectingAddress.value = null
            result.onFailure { err ->
                _uiNotices.emit(err.message ?: "Bluetooth connection failed")
            }.onSuccess {
                _uiNotices.emit("Connected; completing encrypted BlueMez handshake...")
            }
        }
    }

    fun pairBluetoothDevice(address: String) {
        val ok = container.bluetoothTransport.pairDevice(address)
        _uiNotices.tryEmit(
            if (ok) "Pairing request sent via Android Bluetooth"
            else "Could not initiate pairing on this device"
        )
    }

    fun buildEnableBluetoothIntent(): Intent = container.bluetoothTransport.buildEnableBluetoothIntent()
    fun buildDiscoverableIntent(seconds: Int = 180): Intent =
        container.bluetoothTransport.buildDiscoverableIntent(seconds)

    fun refreshMeshTopology() {
        viewModelScope.launch {
            container.meshRouter.discoverPeersAcrossMesh(BlueMezProtocol.BROADCAST_RECIPIENT)
            container.meshRouter.flushQueuesForReachablePeers()
            _uiNotices.emit("Mesh route discovery broadcast sent")
        }
    }

    fun approvePeer(peerId: String) {
        viewModelScope.launch {
            container.meshRouter.approvePeer(peerId)
            _uiNotices.emit("Peer verified and added to trusted friends")
        }
    }

    fun revokePeerTrust(peerId: String) {
        viewModelScope.launch {
            container.meshRouter.revokePeerTrust(peerId)
            _uiNotices.emit("Peer trust revoked and link closed")
        }
    }

    fun disconnectPeer(peerId: String) {
        container.meshRouter.disconnectPeer(peerId)
    }

    fun renameFriend(peerId: String, customName: String) {
        viewModelScope.launch {
            db.peerDao().updateCustomName(peerId, customName.trim().ifEmpty { null })
        }
    }

    fun setFriendStatus(peerId: String, isFriend: Boolean) {
        viewModelScope.launch {
            db.peerDao().updateFriendStatus(peerId, isFriend)
        }
    }

    fun removeFriend(peerId: String) {
        viewModelScope.launch {
            container.meshRouter.disconnectPeer(peerId)
            db.messageDao().deleteConversation(peerId)
            db.peerDao().deletePeer(peerId)
            _uiNotices.emit("Friend and conversation removed")
        }
    }

    fun observePeer(peerId: String): Flow<PeerEntity?> = db.peerDao().observePeer(peerId)

    fun observeMessages(peerId: String): Flow<List<MessageEntity>> =
        db.messageDao().observeMessagesForPeer(peerId)

    fun markConversationRead(peerId: String) {
        viewModelScope.launch {
            val unreadIds = db.messageDao().getUnreadIncomingMessageIds(peerId)
            db.messageDao().markConversationRead(peerId)
            if (unreadIds.isNotEmpty()) {
                container.meshRouter.sendReadReceipts(peerId, unreadIds)
            }
        }
    }

    fun sendMessage(
        peerId: String,
        body: String,
        replyToMessageId: String? = null,
        replyToPreview: String? = null
    ) {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            container.meshRouter.sendTextMessage(peerId, trimmed, replyToMessageId, replyToPreview)
        }
    }

    fun retryMessage(messageId: String) {
        viewModelScope.launch {
            container.meshRouter.retryMessage(messageId)
        }
    }

    fun deleteMessage(messageId: String) {
        viewModelScope.launch {
            db.messageDao().deleteMessage(messageId)
        }
    }

    fun deleteConversation(peerId: String) {
        viewModelScope.launch {
            db.messageDao().deleteConversation(peerId)
        }
    }

    fun reactToMessage(peerId: String, messageId: String, emoji: String) {
        viewModelScope.launch {
            container.meshRouter.sendReaction(peerId, messageId, emoji)
        }
    }

    fun thumbnailFileFor(transferId: String): java.io.File =
        container.fileTransferEngine.thumbnailFileFor(transferId)

    fun sendFileUri(peerId: String, uri: Uri) {
        viewModelScope.launch {
            val res = container.fileTransferEngine.sendUriToPeer(peerId, uri)
            res.onFailure { err ->
                _uiNotices.emit(err.message ?: "Failed to queue file transfer")
            }.onSuccess { transfer ->
                _uiNotices.emit("Sending ${transfer.fileName} (${(transfer.totalSize / 1024).coerceAtLeast(1)} KB)")
            }
        }
    }

    fun cancelTransfer(transferId: String) {
        container.fileTransferEngine.cancelTransfer(transferId)
    }

    fun retryTransfer(transferId: String) {
        container.fileTransferEngine.retryTransfer(transferId)
    }

    // --- Voice Messaging ---
    fun startVoiceRecording() {
        if (!container.voiceMessageManager.startRecording()) {
            _uiNotices.tryEmit("Unable to access microphone for voice recording")
        }
    }

    fun cancelVoiceRecording() {
        container.voiceMessageManager.cancelRecording()
    }

    fun stopAndSendVoiceRecording(peerId: String) {
        val completed = container.voiceMessageManager.stopRecording()
        if (completed == null) {
            _uiNotices.tryEmit("Hold a little longer to record a voice message")
            return
        }
        val durationLabel = container.voiceMessageManager.formatDuration(completed.durationMs)
        viewModelScope.launch {
            val res = container.fileTransferEngine.sendLocalFileToPeer(
                peerId = peerId,
                localFile = completed.file,
                mimeType = completed.mimeType,
                category = FileValidation.MediaCategory.AUDIO,
                displayName = "voice_${completed.file.name.substringAfterLast('_')}",
                bodyLabel = "Voice message ($durationLabel)"
            )
            res.onFailure { err ->
                runCatching { completed.file.delete() }
                _uiNotices.emit(err.message ?: "Failed to send voice message")
            }.onSuccess {
                _mediaStorageBytes.value = computeTotalLocalMediaBytes()
            }
        }
    }

    fun toggleVoicePlayback(messageId: String, filePath: String) {
        container.voiceMessageManager.togglePlayback(messageId, filePath)
    }

    fun seekVoicePlayback(messageId: String, fraction: Float) {
        container.voiceMessageManager.seekTo(messageId, fraction)
    }

    fun formatVoiceDuration(ms: Long): String = container.voiceMessageManager.formatDuration(ms)

    // --- Bluetooth Voice Calling ---
    fun startVoiceCall(peerId: String) {
        val res = container.voiceCallManager.startOutgoingCall(peerId)
        res.onFailure { err ->
            _uiNotices.tryEmit(err.message ?: "Unable to start Bluetooth voice call")
        }
    }

    fun acceptVoiceCall() = container.voiceCallManager.acceptIncomingCall()
    fun rejectVoiceCall() = container.voiceCallManager.rejectIncomingCall()
    fun endVoiceCall() = container.voiceCallManager.endCall()
    fun toggleCallMute() = container.voiceCallManager.toggleMute()
    fun toggleCallSpeaker() = container.voiceCallManager.toggleSpeaker()
    fun dismissEndedCall() = container.voiceCallManager.dismissEndedState()

    // --- Local Profile Pictures ---
    fun setSelfAvatar(uri: Uri) {
        viewModelScope.launch {
            val res = container.localMediaManager.saveSelfAvatar(uri)
            res.onSuccess { file ->
                val ts = System.currentTimeMillis()
                container.settingsRepository.updateSelfAvatar(file.absolutePath, ts)
                _mediaStorageBytes.value = computeTotalLocalMediaBytes()
                _uiNotices.emit("Profile picture saved locally")
                launch(Dispatchers.IO) {
                    val compact = container.localMediaManager.buildCompactSelfAvatarBytes(file.absolutePath)
                    if (compact != null) {
                        container.meshRouter.broadcastDirectAvatarUpdate(compact, ts)
                    }
                }
            }.onFailure { err ->
                _uiNotices.emit(err.message ?: "Could not save profile picture")
            }
        }
    }

    fun removeSelfAvatar() {
        viewModelScope.launch {
            container.localMediaManager.removeSelfAvatar()
            container.settingsRepository.updateSelfAvatar(null, System.currentTimeMillis())
            _mediaStorageBytes.value = computeTotalLocalMediaBytes()
            _uiNotices.emit("Profile picture removed")
        }
    }

    fun setPeerAvatar(peerId: String, uri: Uri) {
        viewModelScope.launch {
            val res = container.localMediaManager.savePeerAvatar(peerId, uri)
            res.onSuccess { file ->
                val ts = System.currentTimeMillis()
                container.settingsRepository.updatePeerAvatar(peerId, "${file.absolutePath}?v=$ts")
                _mediaStorageBytes.value = computeTotalLocalMediaBytes()
                _uiNotices.emit("Peer photo saved locally")
            }.onFailure { err ->
                _uiNotices.emit(err.message ?: "Could not save peer photo")
            }
        }
    }

    fun removePeerAvatar(peerId: String) {
        viewModelScope.launch {
            container.localMediaManager.removePeerAvatar(peerId)
            container.settingsRepository.updatePeerAvatar(peerId, null)
            _mediaStorageBytes.value = computeTotalLocalMediaBytes()
            _uiNotices.emit("Peer photo removed")
        }
    }

    // --- Per-Chat Wallpaper Customization ---
    fun setChatWallpaperPreset(peerId: String, presetId: String) {
        viewModelScope.launch {
            val current = settings.value.chatWallpapers[peerId]
            if (!current?.customImagePath.isNullOrBlank()) {
                container.localMediaManager.removeChatWallpaper(peerId)
            }
            val next = if (presetId == "obsidian") null
            else ChatWallpaperConfig(presetId = presetId, customImagePath = null, dimAlpha = current?.dimAlpha ?: 0.45f)
            container.settingsRepository.updateChatWallpaper(peerId, next)
            _mediaStorageBytes.value = computeTotalLocalMediaBytes()
        }
    }

    fun setChatWallpaperPhoto(peerId: String, uri: Uri) {
        viewModelScope.launch {
            val res = container.localMediaManager.saveChatWallpaper(peerId, uri)
            res.onSuccess { file ->
                val ts = System.currentTimeMillis()
                val currentDim = settings.value.chatWallpapers[peerId]?.dimAlpha ?: 0.45f
                container.settingsRepository.updateChatWallpaper(
                    peerId,
                    ChatWallpaperConfig(
                        presetId = "custom",
                        customImagePath = "${file.absolutePath}?v=$ts",
                        dimAlpha = currentDim
                    )
                )
                _mediaStorageBytes.value = computeTotalLocalMediaBytes()
                _uiNotices.emit("Chat wallpaper saved locally")
            }.onFailure { err ->
                _uiNotices.emit(err.message ?: "Could not save wallpaper image")
            }
        }
    }

    fun updateChatWallpaperDim(peerId: String, dimAlpha: Float) {
        viewModelScope.launch {
            val current = settings.value.chatWallpapers[peerId] ?: return@launch
            container.settingsRepository.updateChatWallpaper(
                peerId,
                current.copy(dimAlpha = dimAlpha.coerceIn(0.15f, 0.85f))
            )
        }
    }

    fun resetChatWallpaper(peerId: String) {
        viewModelScope.launch {
            container.localMediaManager.removeChatWallpaper(peerId)
            container.settingsRepository.updateChatWallpaper(peerId, null)
            _mediaStorageBytes.value = computeTotalLocalMediaBytes()
        }
    }

    fun computeSasForPeer(peer: PeerEntity): String {
        if (peer.signingPublicKeyBase64.isBlank() || peer.agreementPublicKeyBase64.isBlank()) {
            return "------"
        }
        return runCatching {
            val sig = Base64.decode(peer.signingPublicKeyBase64, Base64.NO_WRAP)
            val agr = Base64.decode(peer.agreementPublicKeyBase64, Base64.NO_WRAP)
            CryptoEngine.deriveSasCode(
                localIdentity.signingPublicKey,
                localIdentity.agreementPublicKey,
                sig,
                agr
            )
        }.getOrDefault("------")
    }

    fun updateDisplayName(name: String) = viewModelScope.launch {
        container.settingsRepository.updateDisplayName(name)
    }

    fun updateTheme(theme: ThemePreference) = viewModelScope.launch {
        container.settingsRepository.updateTheme(theme)
    }

    fun updateLanguage(language: LanguagePreference) = viewModelScope.launch {
        container.settingsRepository.updateLanguage(language)
    }

    fun updateRelayEnabled(enabled: Boolean) = viewModelScope.launch {
        container.settingsRepository.updateRelayEnabled(enabled)
    }

    fun updateMaxHopCount(hops: Int) = viewModelScope.launch {
        container.settingsRepository.updateMaxHopCount(hops)
    }

    fun updateMaxConnections(count: Int) = viewModelScope.launch {
        container.settingsRepository.updateMaxConnections(count)
    }

    fun updateRelayStorageLimitMb(mb: Int) = viewModelScope.launch {
        container.settingsRepository.updateRelayStorageLimitMb(mb)
    }

    fun updateFileLimits(imageMb: Int, videoMb: Int, docMb: Int) = viewModelScope.launch {
        container.settingsRepository.updateFileLimits(imageMb, videoMb, docMb)
    }

    fun updateAutoReconnect(enabled: Boolean) = viewModelScope.launch {
        container.settingsRepository.updateAutoReconnect(enabled)
    }

    fun updateReadReceipts(enabled: Boolean) = viewModelScope.launch {
        container.settingsRepository.updateReadReceipts(enabled)
    }

    fun updateNotifications(enabled: Boolean) = viewModelScope.launch {
        container.settingsRepository.updateNotifications(enabled)
    }

    fun updateRequireApproval(enabled: Boolean) = viewModelScope.launch {
        container.settingsRepository.updateRequireApproval(enabled)
    }

    fun clearRelayQueue() = viewModelScope.launch(Dispatchers.IO) {
        db.relayQueueDao().clearAll()
        _uiNotices.emit("Relay queue cleared")
    }

    fun deleteAllData() = viewModelScope.launch(Dispatchers.IO) {
        BlueMezMeshService.stop(getApplication())
        container.voiceMessageManager.clearAllVoiceFiles()
        container.localMediaManager.clearAll()
        db.messageDao().deleteAllMessages()
        db.peerDao().deleteAllPeers()
        db.relayQueueDao().clearAll()
        db.deduplicationDao().clearAll()
        db.fileTransferDao().clearAll()
        container.fileTransferEngine.clearTransferFiles()
        container.settingsRepository.resetAll()
        _mediaStorageBytes.value = 0L
        _uiNotices.emit("All local BlueMez conversations, peers, media, and relay data deleted")
    }

    override fun onCleared() {
        super.onCleared()
        container.voiceMessageManager.stopPlayback()
        container.voiceMessageManager.cancelRecording()
    }
}
