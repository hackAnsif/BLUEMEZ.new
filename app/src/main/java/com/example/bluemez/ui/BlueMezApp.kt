package com.example.bluemez.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalView
import com.example.bluemez.call.CallPhase
import com.example.bluemez.data.ChatWallpaperConfig
import com.example.bluemez.data.TrustStatus
import com.example.bluemez.ui.screens.ChatScreen
import com.example.bluemez.ui.screens.ChatsScreen
import com.example.bluemez.ui.screens.DiscoveryScreen
import com.example.bluemez.ui.screens.FingerprintQrMatrix
import com.example.bluemez.ui.screens.HomeScreen
import com.example.bluemez.ui.screens.MediaViewerOverlay
import com.example.bluemez.ui.screens.MediaViewerTarget
import com.example.bluemez.ui.screens.MeshScreen
import com.example.bluemez.ui.screens.PeerProfileScreen
import com.example.bluemez.ui.screens.SettingsScreen
import com.example.bluemez.ui.screens.TransfersScreen
import com.example.bluemez.ui.screens.VoiceCallScreenOverlay
import com.example.ui.theme.BlueMezTheme
import com.example.ui.theme.ThemePreference

object BlueMezRoutes {
    const val HOME = "home"
    const val CHATS = "chats"
    const val MESH = "mesh"
    const val TRANSFERS = "transfers"
    const val SETTINGS = "settings"
    const val DISCOVERY = "discovery"
    const val CHAT = "chat/{peerId}"
    const val PEER_PROFILE = "peer/{peerId}"

    fun chatRoute(peerId: String) = "chat/$peerId"
    fun peerProfileRoute(peerId: String) = "peer/$peerId"
}

private data class TopTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val testTag: String
)

private val topTabs = listOf(
    TopTab(BlueMezRoutes.HOME, "Home", Icons.Default.Home, "nav_home"),
    TopTab(BlueMezRoutes.CHATS, "Chats", Icons.AutoMirrored.Filled.Chat, "nav_chats"),
    TopTab(BlueMezRoutes.MESH, "Mesh", Icons.Default.Hub, "nav_mesh"),
    TopTab(BlueMezRoutes.TRANSFERS, "Transfers", Icons.Default.SwapVert, "nav_transfers"),
    TopTab(BlueMezRoutes.SETTINGS, "Settings", Icons.Default.Settings, "nav_settings")
)

@Composable
fun BlueMezApp(viewModel: BlueMezViewModel = viewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val bluetoothState by viewModel.bluetoothState.collectAsStateWithLifecycle()
    val discoveredDevices by viewModel.discoveredDevices.collectAsStateWithLifecycle()
    val bondedDevices by viewModel.bondedDevices.collectAsStateWithLifecycle()
    val isMeshRunning by viewModel.isMeshServiceRunning.collectAsStateWithLifecycle()
    val activeSessions by viewModel.activeSessions.collectAsStateWithLifecycle()
    val activeRoutes by viewModel.activeRoutes.collectAsStateWithLifecycle()
    val pendingApprovals by viewModel.pendingApprovals.collectAsStateWithLifecycle()
    val peers by viewModel.allPeers.collectAsStateWithLifecycle()
    val summaries by viewModel.conversationSummaries.collectAsStateWithLifecycle()
    val relayQueue by viewModel.relayQueue.collectAsStateWithLifecycle()
    val relayStorageUsed by viewModel.relayStorageUsedBytes.collectAsStateWithLifecycle()
    val mediaStorageUsed by viewModel.mediaStorageBytes.collectAsStateWithLifecycle()
    val transfers by viewModel.transfers.collectAsStateWithLifecycle()
    val connectingAddress by viewModel.connectingAddress.collectAsStateWithLifecycle()
    val voiceRecordingState by viewModel.voiceRecordingState.collectAsStateWithLifecycle()
    val voicePlaybackState by viewModel.voicePlaybackState.collectAsStateWithLifecycle()
    val voiceCallState by viewModel.voiceCallState.collectAsStateWithLifecycle()

    var activeMediaViewer by remember { mutableStateOf<MediaViewerTarget?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onPermissionsUpdated()
    }

    val btActionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK || result.resultCode > 0) {
            viewModel.refreshBluetoothAndStorage()
        } else {
            viewModel.refreshBluetoothAndStorage()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshBluetoothAndStorage()
        viewModel.uiNotices.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val useDarkIcons = when (settings.themePreference) {
        ThemePreference.LIGHT -> true
        ThemePreference.DARK -> false
        ThemePreference.SYSTEM -> !isSystemInDarkTheme()
    }
    val view = LocalView.current
    LaunchedEffect(useDarkIcons) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = useDarkIcons
        controller.isAppearanceLightNavigationBars = useDarkIcons
    }

    BlueMezTheme(themePreference = settings.themePreference) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route
        val showPrimaryNav = currentRoute in topTabs.map { it.route }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .imePadding()
                            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                    )
                },
                bottomBar = {
                    if (showPrimaryNav && !useNavRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            tonalElevation = 0.dp
                        ) {
                            topTabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = currentRoute == tab.route,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label, maxLines = 1) },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                ) {
                    if (showPrimaryNav && useNavRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.windowInsetsPadding(
                                WindowInsets.statusBars
                                    .union(WindowInsets.navigationBars)
                                    .union(WindowInsets.displayCutout)
                                    .only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
                            )
                        ) {
                            topTabs.forEach { tab ->
                                NavigationRailItem(
                                    selected = currentRoute == tab.route,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = BlueMezRoutes.HOME
                        ) {
                            composable(BlueMezRoutes.HOME) {
                                HomeScreen(
                                    localPeerId = viewModel.localIdentity.peerId,
                                    settings = settings,
                                    bluetoothState = bluetoothState,
                                    isMeshRunning = isMeshRunning,
                                    activeSessions = activeSessions,
                                    activeRoutes = activeRoutes,
                                    relayQueueCount = relayQueue.size,
                                    peers = peers,
                                    summaries = summaries,
                                    onStartMesh = { viewModel.startMeshNode() },
                                    onStopMesh = { viewModel.stopMeshNode() },
                                    onOpenDiscovery = { navController.navigate(BlueMezRoutes.DISCOVERY) },
                                    onMakeDiscoverable = { btActionLauncher.launch(viewModel.buildDiscoverableIntent()) },
                                    onEnableBluetooth = { btActionLauncher.launch(viewModel.buildEnableBluetoothIntent()) },
                                    onRequestPermissions = { permissionLauncher.launch(viewModel.requiredPermissions()) },
                                    onOpenMesh = { navController.navigate(BlueMezRoutes.MESH) },
                                    onOpenChat = { peerId -> navController.navigate(BlueMezRoutes.chatRoute(peerId)) }
                                )
                            }

                            composable(BlueMezRoutes.CHATS) {
                                ChatsScreen(
                                    peers = peers,
                                    summaries = summaries,
                                    peerAvatarPaths = settings.peerAvatarPaths,
                                    onOpenChat = { peerId -> navController.navigate(BlueMezRoutes.chatRoute(peerId)) },
                                    onOpenDiscovery = { navController.navigate(BlueMezRoutes.DISCOVERY) },
                                    onOpenPeerProfile = { peerId -> navController.navigate(BlueMezRoutes.peerProfileRoute(peerId)) }
                                )
                            }

                            composable(BlueMezRoutes.MESH) {
                                MeshScreen(
                                    localPeerId = viewModel.localIdentity.peerId,
                                    settings = settings,
                                    isMeshRunning = isMeshRunning,
                                    activeSessions = activeSessions,
                                    activeRoutes = activeRoutes,
                                    peers = peers,
                                    relayQueue = relayQueue,
                                    relayStorageUsedBytes = relayStorageUsed,
                                    onStartMesh = { viewModel.startMeshNode() },
                                    onStopMesh = { viewModel.stopMeshNode() },
                                    onToggleRelay = { viewModel.updateRelayEnabled(it) },
                                    onRefreshTopology = { viewModel.refreshMeshTopology() },
                                    onOpenDiscovery = { navController.navigate(BlueMezRoutes.DISCOVERY) },
                                    onOpenChat = { peerId -> navController.navigate(BlueMezRoutes.chatRoute(peerId)) },
                                    onOpenPeerProfile = { peerId -> navController.navigate(BlueMezRoutes.peerProfileRoute(peerId)) },
                                    onDisconnectPeer = { peerId -> viewModel.disconnectPeer(peerId) }
                                )
                            }

                            composable(BlueMezRoutes.TRANSFERS) {
                                TransfersScreen(
                                    transfers = transfers,
                                    peers = peers,
                                    onCancelTransfer = { viewModel.cancelTransfer(it) },
                                    onRetryTransfer = { viewModel.retryTransfer(it) },
                                    onOpenMediaViewer = { target -> activeMediaViewer = target },
                                    onOpenFailed = { msg -> viewModel.emitNotice(msg) }
                                )
                            }

                            composable(BlueMezRoutes.SETTINGS) {
                                SettingsScreen(
                                    localPeerId = viewModel.localIdentity.peerId,
                                    localFingerprint = viewModel.localIdentity.fingerprint,
                                    settings = settings,
                                    bluetoothState = bluetoothState,
                                    relayStorageUsedBytes = relayStorageUsed,
                                    mediaStorageUsedBytes = mediaStorageUsed,
                                    trustedPeerCount = peers.count { it.trustStatus == TrustStatus.TRUSTED },
                                    onUpdateDisplayName = { viewModel.updateDisplayName(it) },
                                    onUpdateTheme = { viewModel.updateTheme(it) },
                                    onUpdateLanguage = { viewModel.updateLanguage(it) },
                                    onRequestPermissions = { permissionLauncher.launch(viewModel.requiredPermissions()) },
                                    onUpdateRelayEnabled = { viewModel.updateRelayEnabled(it) },
                                    onUpdateMaxHops = { viewModel.updateMaxHopCount(it) },
                                    onUpdateMaxConnections = { viewModel.updateMaxConnections(it) },
                                    onUpdateRelayStorageLimitMb = { viewModel.updateRelayStorageLimitMb(it) },
                                    onUpdateFileLimits = { i, v, d -> viewModel.updateFileLimits(i, v, d) },
                                    onUpdateAutoReconnect = { viewModel.updateAutoReconnect(it) },
                                    onUpdateReadReceipts = { viewModel.updateReadReceipts(it) },
                                    onUpdateNotifications = { viewModel.updateNotifications(it) },
                                    onUpdateRequireApproval = { viewModel.updateRequireApproval(it) },
                                    onClearRelayQueue = { viewModel.clearRelayQueue() },
                                    onDeleteAllData = { viewModel.deleteAllData() },
                                    onSetSelfAvatar = { uri -> viewModel.setSelfAvatar(uri) },
                                    onRemoveSelfAvatar = { viewModel.removeSelfAvatar() },
                                    onViewAvatar = { target -> activeMediaViewer = target }
                                )
                            }

                            composable(BlueMezRoutes.DISCOVERY) {
                                DiscoveryScreen(
                                    bluetoothState = bluetoothState,
                                    discoveredDevices = discoveredDevices,
                                    bondedDevices = bondedDevices,
                                    connectingAddress = connectingAddress,
                                    onBack = { navController.popBackStack() },
                                    onStartScan = { viewModel.startScan() },
                                    onStopScan = { viewModel.stopScan() },
                                    onConnect = { viewModel.connectToBluetoothDevice(it) },
                                    onPair = { viewModel.pairBluetoothDevice(it) },
                                    onMakeDiscoverable = { btActionLauncher.launch(viewModel.buildDiscoverableIntent()) },
                                    onEnableBluetooth = { btActionLauncher.launch(viewModel.buildEnableBluetoothIntent()) },
                                    onRequestPermissions = { permissionLauncher.launch(viewModel.requiredPermissions()) }
                                )
                            }

                            composable(
                                route = BlueMezRoutes.CHAT,
                                arguments = listOf(navArgument("peerId") { type = NavType.StringType })
                            ) { entry ->
                                val peerId = entry.arguments?.getString("peerId").orEmpty()
                                val peer by viewModel.observePeer(peerId).collectAsStateWithLifecycle(initialValue = null)
                                val messages by viewModel.observeMessages(peerId).collectAsStateWithLifecycle(initialValue = emptyList())
                                val transfersById = remember(transfers) { transfers.associateBy { it.transferId } }
                                ChatScreen(
                                    peer = peer,
                                    peerId = peerId,
                                    messages = messages,
                                    transfersById = transfersById,
                                    thumbnailFor = { transferId -> viewModel.thumbnailFileFor(transferId) },
                                    onBack = { navController.popBackStack() },
                                    onOpenProfile = { navController.navigate(BlueMezRoutes.peerProfileRoute(peerId)) },
                                    onMarkRead = { viewModel.markConversationRead(peerId) },
                                    onSendMessage = { body, replyId, replyPreview ->
                                        viewModel.sendMessage(peerId, body, replyId, replyPreview)
                                    },
                                    onRetryMessage = { viewModel.retryMessage(it) },
                                    onDeleteMessage = { viewModel.deleteMessage(it) },
                                    onDeleteConversation = { viewModel.deleteConversation(peerId) },
                                    onReactMessage = { msgId, emoji -> viewModel.reactToMessage(peerId, msgId, emoji) },
                                    onSendMediaUri = { uri -> viewModel.sendFileUri(peerId, uri) },
                                    onCancelTransfer = { viewModel.cancelTransfer(it) },
                                    onRetryTransfer = { viewModel.retryTransfer(it) },
                                    peerAvatarPath = settings.peerAvatarPaths[peerId],
                                    wallpaperConfig = settings.chatWallpapers[peerId] ?: ChatWallpaperConfig(),
                                    voiceRecordingState = voiceRecordingState,
                                    voicePlaybackState = voicePlaybackState,
                                    onStartVoiceCall = { viewModel.startVoiceCall(peerId) },
                                    onStartVoiceRecording = { viewModel.startVoiceRecording() },
                                    onStopAndSendVoiceRecording = { viewModel.stopAndSendVoiceRecording(peerId) },
                                    onCancelVoiceRecording = { viewModel.cancelVoiceRecording() },
                                    onToggleVoicePlayback = { msgId, path -> viewModel.toggleVoicePlayback(msgId, path) },
                                    onSeekVoicePlayback = { msgId, frac -> viewModel.seekVoicePlayback(msgId, frac) },
                                    formatVoiceDuration = { ms -> viewModel.formatVoiceDuration(ms) },
                                    onOpenMediaViewer = { target -> activeMediaViewer = target },
                                    onSelectWallpaperPreset = { preset -> viewModel.setChatWallpaperPreset(peerId, preset) },
                                    onSetWallpaperPhoto = { uri -> viewModel.setChatWallpaperPhoto(peerId, uri) },
                                    onUpdateWallpaperDim = { dim -> viewModel.updateChatWallpaperDim(peerId, dim) },
                                    onResetWallpaper = { viewModel.resetChatWallpaper(peerId) },
                                    onUiNotice = { msg -> viewModel.emitNotice(msg) }
                                )
                            }

                            composable(
                                route = BlueMezRoutes.PEER_PROFILE,
                                arguments = listOf(navArgument("peerId") { type = NavType.StringType })
                            ) { entry ->
                                val peerId = entry.arguments?.getString("peerId").orEmpty()
                                val peer by viewModel.observePeer(peerId).collectAsStateWithLifecycle(initialValue = null)
                                val sas = peer?.let { viewModel.computeSasForPeer(it) } ?: "------"
                                PeerProfileScreen(
                                    peer = peer,
                                    sasCode = sas,
                                    onBack = { navController.popBackStack() },
                                    onRename = { viewModel.renameFriend(peerId, it) },
                                    onApproveTrust = { viewModel.approvePeer(peerId) },
                                    onRevokeTrust = { viewModel.revokePeerTrust(peerId) },
                                    onToggleFriend = { viewModel.setFriendStatus(peerId, it) },
                                    onReconnect = { addr -> viewModel.connectToBluetoothDevice(addr) },
                                    onRemoveFriend = {
                                        viewModel.removeFriend(peerId)
                                        navController.popBackStack()
                                    },
                                    peerAvatarPath = settings.peerAvatarPaths[peerId],
                                    wallpaperConfig = settings.chatWallpapers[peerId] ?: ChatWallpaperConfig(),
                                    onSetPeerAvatar = { uri -> viewModel.setPeerAvatar(peerId, uri) },
                                    onRemovePeerAvatar = { viewModel.removePeerAvatar(peerId) },
                                    onViewAvatar = { target -> activeMediaViewer = target },
                                    onStartVoiceCall = { viewModel.startVoiceCall(peerId) },
                                    onSelectWallpaperPreset = { preset -> viewModel.setChatWallpaperPreset(peerId, preset) },
                                    onSetWallpaperPhoto = { uri -> viewModel.setChatWallpaperPhoto(peerId, uri) },
                                    onUpdateWallpaperDim = { dim -> viewModel.updateChatWallpaperDim(peerId, dim) },
                                    onResetWallpaper = { viewModel.resetChatWallpaper(peerId) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // First-time / key-change peer approval dialog
        val approval = pendingApprovals.firstOrNull()
        if (approval != null) {
            AlertDialog(
                onDismissRequest = {},
                title = {
                    Text(
                        if (approval.keyChangedWarning) "Warning: Peer Key Changed"
                        else "Verify BlueMez Peer"
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${approval.deviceName} wants to exchange encrypted messages.")
                        Text(
                            text = "SAS Verification Code: ${approval.sasCode}",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        FingerprintQrMatrix(
                            seed = approval.fingerprint,
                            modifier = Modifier.size(110.dp)
                        )
                        Text(
                            text = approval.fingerprint,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = { viewModel.approvePeer(approval.peerId) }) {
                        Text("Approve & Trust")
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { viewModel.revokePeerTrust(approval.peerId) }) {
                        Text("Reject")
                    }
                }
            )
        }

        // Full-screen in-app Image Viewer & Video Player overlay
        val mediaTarget = activeMediaViewer
        if (mediaTarget != null) {
            MediaViewerOverlay(
                target = mediaTarget,
                onDismiss = { activeMediaViewer = null },
                onOpenExternalFailed = { err -> viewModel.emitNotice(err) }
            )
        }

        // Full-screen Encrypted Bluetooth Voice Call overlay (always reachable over any tab)
        if (voiceCallState.phase != CallPhase.IDLE) {
            VoiceCallScreenOverlay(
                callState = voiceCallState,
                peerAvatarPath = voiceCallState.peerId?.let { settings.peerAvatarPaths[it] },
                onAccept = { viewModel.acceptVoiceCall() },
                onReject = { viewModel.rejectVoiceCall() },
                onEndCall = { viewModel.endVoiceCall() },
                onToggleMute = { viewModel.toggleCallMute() },
                onToggleSpeaker = { viewModel.toggleCallSpeaker() },
                onDismissEnded = { viewModel.dismissEndedCall() }
            )
        }
    }
}
