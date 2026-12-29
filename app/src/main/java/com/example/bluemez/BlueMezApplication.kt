package com.example.bluemez

import android.app.Application
import android.content.Context
import com.example.bluemez.bluetooth.BluetoothTransportManager
import com.example.bluemez.bluetooth.TransportEvent
import com.example.bluemez.crypto.IdentityKeyPairBundle
import com.example.bluemez.crypto.IdentityStore
import com.example.bluemez.data.BlueMezDatabase
import com.example.bluemez.data.SettingsRepository
import com.example.bluemez.mesh.MeshConfigSnapshot
import com.example.bluemez.mesh.MeshEvent
import com.example.bluemez.mesh.MeshRouter
import com.example.bluemez.notifications.BlueMezNotifier
import com.example.bluemez.transfer.FileTransferEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class BlueMezContainer(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: BlueMezDatabase = BlueMezDatabase.getInstance(appContext)
    val settingsRepository = SettingsRepository(appContext)
    val identityStore = IdentityStore(appContext)
    val localIdentity: IdentityKeyPairBundle = identityStore.getOrCreateIdentity()
    val notifier = BlueMezNotifier(appContext)

    val localMediaManager = com.example.bluemez.media.LocalMediaManager(appContext)
    val voiceMessageManager = com.example.bluemez.audio.VoiceMessageManager(appContext)

    val bluetoothTransport = BluetoothTransportManager(appContext)
    val meshRouter = MeshRouter(
        localIdentity = localIdentity,
        peerDao = database.peerDao(),
        messageDao = database.messageDao(),
        relayQueueDao = database.relayQueueDao(),
        deduplicationDao = database.deduplicationDao(),
        scope = appScope
    )

    val voiceCallManager = com.example.bluemez.call.BluetoothVoiceCallManager(
        context = appContext,
        localIdentity = localIdentity,
        peerDao = database.peerDao(),
        meshRouter = meshRouter,
        scope = appScope
    )

    val fileTransferEngine = FileTransferEngine(
        context = appContext,
        localIdentity = localIdentity,
        peerDao = database.peerDao(),
        messageDao = database.messageDao(),
        fileTransferDao = database.fileTransferDao(),
        meshRouter = meshRouter,
        settingsProvider = { settingsRepository.getCurrent() },
        scope = appScope
    )

    init {
        notifier.ensureChannels()
        bluetoothTransport.registerReceivers()

        settingsRepository.settingsFlow
            .onEach { settings ->
                meshRouter.updateConfig(
                    MeshConfigSnapshot(
                        displayName = settings.displayName,
                        relayEnabled = settings.relayEnabled,
                        maxHopCount = settings.maxHopCount,
                        maxConnections = settings.maxConnections,
                        relayStorageLimitBytes = settings.relayStorageLimitMb.toLong() * 1024L * 1024L,
                        readReceiptsEnabled = settings.readReceiptsEnabled,
                        requirePeerApproval = settings.requirePeerApproval
                    )
                )
                bluetoothTransport.setConnectionCapacityPolicy(settings.maxConnections) {
                    meshRouter.activeConnectionCount()
                }
            }
            .launchIn(appScope)

        bluetoothTransport.events
            .onEach { event ->
                when (event) {
                    is TransportEvent.LinkEstablished -> meshRouter.attachLink(event.link)
                    is TransportEvent.Error -> Unit
                }
            }
            .launchIn(appScope)

        meshRouter.events
            .onEach { event ->
                when (event) {
                    is MeshEvent.MessageReceived -> {
                        val settings = settingsRepository.getCurrent()
                        notifier.notifyIncomingMessage(
                            senderName = event.senderName,
                            preview = event.message.body,
                            notificationsEnabled = settings.notificationsEnabled
                        )
                    }
                    is MeshEvent.AvatarUpdateArrived -> {
                        val saved = localMediaManager.savePeerAvatarBytes(event.peerId, event.avatarBytes)
                        if (saved != null) {
                            settingsRepository.updatePeerAvatar(event.peerId, "${saved.absolutePath}?v=${event.updatedAt}")
                        }
                    }
                    else -> Unit
                }
            }
            .launchIn(appScope)
    }
}

class BlueMezApplication : Application() {
    lateinit var container: BlueMezContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = BlueMezContainer(this)
    }
}
