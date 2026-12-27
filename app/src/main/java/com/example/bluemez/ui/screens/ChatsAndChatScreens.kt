package com.example.bluemez.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.bluemez.data.ConversationSummaryRow
import com.example.bluemez.data.FileTransferEntity
import com.example.bluemez.data.MessageEntity
import com.example.bluemez.data.MessageStatus
import com.example.bluemez.data.PeerConnectivityStatus
import com.example.bluemez.data.PeerEntity
import com.example.bluemez.data.TransferStatus
import com.example.bluemez.data.TrustStatus
import com.example.bluemez.ui.components.CircularLedRing
import com.example.bluemez.ui.components.MinimalScreenHeader
import com.example.bluemez.ui.components.topSafeAreaPadding
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.RelayAmber
import com.example.ui.theme.VerifiedEmerald
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ChatsScreen(
    peers: List<PeerEntity>,
    summaries: List<ConversationSummaryRow>,
    onOpenChat: (String) -> Unit,
    onOpenDiscovery: () -> Unit,
    onOpenPeerProfile: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val summaryByPeer = remember(summaries) { summaries.associateBy { it.conversationPeerId } }
    val filteredPeers = remember(peers, query) {
        if (query.isBlank()) peers
        else peers.filter {
            it.displayTitle.contains(query, ignoreCase = true) ||
                it.peerId.contains(query, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .topSafeAreaPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MinimalScreenHeader(
            title = "Chats",
            subtitle = if (peers.isEmpty()) "Offline encrypted mesh" else "${peers.size} peer${if (peers.size == 1) "" else "s"} • E2EE"
        )

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search peers...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotBlank()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedBorderColor = Color.Transparent,
                focusedBorderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chats_search_input")
        )

        if (filteredPeers.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    CircularLedRing(
                        size = 88.dp,
                        ringWidth = 2.5.dp,
                        accentColor = CyanAccent,
                        secondaryAccent = ElectricBlue,
                        isActive = true,
                        onClick = onOpenDiscovery
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Discover peers",
                            tint = CyanAccent,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Text(
                        text = if (query.isBlank()) "No peers connected yet" else "No matching peers",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Scan nearby Bluetooth devices to start an encrypted conversation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    TextButton(onClick = onOpenDiscovery) {
                        Text("Discover Nearby")
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                items(filteredPeers, key = { it.peerId }) { peer ->
                    PeerChatListItem(
                        peer = peer,
                        summary = summaryByPeer[peer.peerId],
                        onOpenChat = { onOpenChat(peer.peerId) },
                        onOpenProfile = { onOpenPeerProfile(peer.peerId) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PeerChatListItem(
    peer: PeerEntity,
    summary: ConversationSummaryRow?,
    onOpenChat: () -> Unit,
    onOpenProfile: () -> Unit
) {
    val (ringColor, isLive) = when (peer.connectivityStatus) {
        PeerConnectivityStatus.DIRECTLY_CONNECTED -> VerifiedEmerald to true
        PeerConnectivityStatus.REACHABLE_ONE_RELAY,
        PeerConnectivityStatus.REACHABLE_MULTI_RELAY -> CyanAccent to true
        PeerConnectivityStatus.TEMPORARILY_UNREACHABLE -> RelayAmber to false
        else -> MaterialTheme.colorScheme.outline to false
    }
    val routeBadge = when (peer.connectivityStatus) {
        PeerConnectivityStatus.DIRECTLY_CONNECTED -> "Direct • 1 hop"
        PeerConnectivityStatus.REACHABLE_ONE_RELAY -> "Relay • 2 hops"
        PeerConnectivityStatus.REACHABLE_MULTI_RELAY -> "Mesh • ${peer.hopCount} hops"
        PeerConnectivityStatus.TEMPORARILY_UNREACHABLE -> "Unreachable"
        PeerConnectivityStatus.ROUTE_UNAVAILABLE -> "No route"
        PeerConnectivityStatus.OFFLINE -> "Offline"
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenChat)
            .testTag("chat_peer_card_${peer.peerId.take(6)}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularLedRing(
                size = 52.dp,
                ringWidth = 1.8.dp,
                accentColor = ringColor,
                secondaryAccent = ElectricBlue,
                isActive = isLive,
                showSoftGlow = isLive,
                coreColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                onClick = onOpenProfile
            ) {
                Text(
                    text = peer.displayTitle.take(2).uppercase(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = peer.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (peer.trustStatus == TrustStatus.TRUSTED) {
                        Icon(
                            Icons.Default.VerifiedUser,
                            contentDescription = "Trusted",
                            tint = VerifiedEmerald,
                            modifier = Modifier.size(15.dp)
                        )
                    } else if (peer.trustStatus == TrustStatus.KEY_CHANGED) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = "Key changed",
                            tint = RelayAmber,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Text(
                    text = summary?.lastBody ?: routeBadge,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (summary != null) {
                    Text(
                        text = routeBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = ringColor
                    )
                }
            }

            if ((summary?.unreadCount ?: 0) > 0) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                    Text(
                        text = summary!!.unreadCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    peer: PeerEntity?,
    peerId: String,
    messages: List<MessageEntity>,
    transfersById: Map<String, FileTransferEntity>,
    thumbnailFor: (String) -> File,
    onBack: () -> Unit,
    onOpenProfile: () -> Unit,
    onMarkRead: () -> Unit,
    onSendMessage: (String, String?, String?) -> Unit,
    onRetryMessage: (String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onDeleteConversation: () -> Unit,
    onReactMessage: (String, String) -> Unit,
    onSendMediaUri: (Uri) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onRetryTransfer: (String) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var draft by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showStatusLegend by remember { mutableStateOf(false) }
    var replyTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var selectedMessage by remember { mutableStateOf<MessageEntity?>(null) }

    val listState = rememberLazyListState()

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onSendMediaUri(uri)
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onSendMediaUri(uri)
    }

    val visibleMessages = remember(messages, searchQuery, showSearch) {
        val ordered = if (messages.size > 1 && messages.zipWithNext().any { (a, b) -> a.createdAt > b.createdAt }) {
            messages.sortedBy { it.createdAt }
        } else {
            messages
        }
        if (!showSearch || searchQuery.isBlank()) ordered
        else ordered.filter { it.body.contains(searchQuery, ignoreCase = true) }
    }

    // Single shared LED animation driver & date formatter for the entire chat list (60fps, low CPU/battery)
    val bubbleLedTransition = rememberInfiniteTransition(label = "bubble_led_shared")
    val ledRotation by bubbleLedTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bubble_led_rot"
    )
    val ledPulse by bubbleLedTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bubble_led_pulse"
    )
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    // Track keyboard visibility cleanly without jarring recompositions
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val isKeyboardOpen by remember(imeBottomPx) { derivedStateOf { imeBottomPx > 0 } }
    val isNearBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            if (total == 0) true
            else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= total - 3
            }
        }
    }

    // Always scroll cleanly to the newest message at the bottom when opening chat or sending/receiving
    LaunchedEffect(peerId, visibleMessages.size, visibleMessages.lastOrNull()?.messageId) {
        onMarkRead()
        if (visibleMessages.isNotEmpty() && !showSearch && (isNearBottom || visibleMessages.lastOrNull()?.isOutgoing == true)) {
            listState.animateScrollToItem(visibleMessages.lastIndex)
        }
    }

    // Keep latest message visible directly above the keyboard when the keyboard opens
    LaunchedEffect(isKeyboardOpen) {
        if (isKeyboardOpen && visibleMessages.isNotEmpty() && !showSearch && isNearBottom) {
            listState.animateScrollToItem(visibleMessages.lastIndex)
        }
    }

    val (ringColor, isLive) = when (peer?.connectivityStatus) {
        PeerConnectivityStatus.DIRECTLY_CONNECTED -> VerifiedEmerald to true
        PeerConnectivityStatus.REACHABLE_ONE_RELAY,
        PeerConnectivityStatus.REACHABLE_MULTI_RELAY -> CyanAccent to true
        else -> RelayAmber to false
    }

    val routeText = when (peer?.connectivityStatus) {
        PeerConnectivityStatus.DIRECTLY_CONNECTED -> "Direct Bluetooth • E2EE"
        PeerConnectivityStatus.REACHABLE_ONE_RELAY -> "1 Relay • 2 hops"
        PeerConnectivityStatus.REACHABLE_MULTI_RELAY -> "Mesh • ${peer.hopCount} hops"
        PeerConnectivityStatus.TEMPORARILY_UNREACHABLE -> "Unreachable • queued"
        else -> "Offline • store & forward"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                windowInsets = TopAppBarDefaults.windowInsets,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                title = {
                    Row(
                        modifier = Modifier.clickable(onClick = onOpenProfile),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularLedRing(
                            size = 40.dp,
                            ringWidth = 1.6.dp,
                            accentColor = ringColor,
                            secondaryAccent = ElectricBlue,
                            isActive = isLive,
                            showSoftGlow = isLive,
                            coreColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = (peer?.displayTitle ?: peerId).take(2).uppercase(),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text(
                                text = peer?.displayTitle ?: "Peer ${peerId.take(8)}",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = routeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = ringColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Conversation options")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (showSearch) "Hide Search" else "Search Messages") },
                                onClick = {
                                    showMenu = false
                                    showSearch = !showSearch
                                    if (!showSearch) searchQuery = ""
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delivery Status Guide") },
                                onClick = {
                                    showMenu = false
                                    showStatusLegend = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Peer Identity & Trust") },
                                onClick = {
                                    showMenu = false
                                    onOpenProfile()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete Conversation", color = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    showMenu = false
                                    onDeleteConversation()
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .windowInsetsPadding(
                    WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                )
                .windowInsetsPadding(
                    WindowInsets.navigationBars
                        .union(WindowInsets.ime)
                        .only(WindowInsetsSides.Bottom)
                )
        ) {
            if (showSearch) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search in conversation...") },
                    trailingIcon = {
                        IconButton(onClick = {
                            searchQuery = ""
                            showSearch = false
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Close search")
                        }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            if (peer?.trustStatus == TrustStatus.UNVERIFIED || peer?.trustStatus == TrustStatus.KEY_CHANGED) {
                Surface(
                    color = RelayAmber.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .clickable(onClick = onOpenProfile)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = RelayAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (peer.trustStatus == TrustStatus.KEY_CHANGED)
                                "Key changed — tap to verify identity"
                            else "Unverified peer — tap to compare SAS code",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Messages area or sleek Circular LED empty hub
            if (visibleMessages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        CircularLedRing(
                            size = 112.dp,
                            ringWidth = 2.5.dp,
                            accentColor = ringColor,
                            secondaryAccent = ElectricBlue,
                            isActive = true,
                            coreColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "End-to-end encrypted link",
                                tint = ringColor,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Text(
                            text = if (showSearch && searchQuery.isNotBlank()) "No matching messages"
                            else "Encrypted Offline Channel",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (isLive) "Connected and ready. Messages stay on-device and end-to-end encrypted."
                            else "Messages will encrypt and queue until a mesh route becomes available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(
                        items = visibleMessages,
                        key = { it.messageId },
                        contentType = { it.attachmentType ?: "TEXT" }
                    ) { msg ->
                        val transfer = msg.attachmentTransferId?.let { transfersById[it] }
                        val thumbFile = msg.attachmentTransferId?.let { thumbnailFor(it) }
                        ChatMessageBubble(
                            message = msg,
                            transfer = transfer,
                            thumbnailFile = thumbFile,
                            ledRotation = ledRotation,
                            ledPulse = ledPulse,
                            timeFormat = timeFormat,
                            onLongClickOrTap = { selectedMessage = msg },
                            onRetry = { onRetryMessage(msg.messageId) },
                            onCancelTransfer = { tid -> onCancelTransfer(tid) },
                            onRetryTransfer = { tid -> onRetryTransfer(tid) },
                            onOpenAttachment = { path -> openLocalAttachment(context, path) }
                        )
                    }
                }
            }

            if (replyTarget != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Reply,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = replyTarget!!.body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        // Full 48.dp touch target preserved
                        IconButton(onClick = { replyTarget = null }) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Cancel reply",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Sleek Rounded Message Composer with single Attach button & Circular LED Send Ring
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box {
                        IconButton(
                            onClick = { showAttachMenu = true },
                            modifier = Modifier.testTag("attach_media_button")
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = "Attach media or file",
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        DropdownMenu(
                            expanded = showAttachMenu,
                            onDismissRequest = { showAttachMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Photo or Video") },
                                leadingIcon = { Icon(Icons.Default.PhotoLibrary, contentDescription = null) },
                                onClick = {
                                    showAttachMenu = false
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Document / File") },
                                leadingIcon = { Icon(Icons.Default.AttachFile, contentDescription = null) },
                                onClick = {
                                    showAttachMenu = false
                                    documentPicker.launch(
                                        arrayOf("application/pdf", "text/plain", "application/zip", "application/*")
                                    )
                                }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Message (EN / മലയാളം)...") },
                        maxLines = 4,
                        shape = RoundedCornerShape(26.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedBorderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_message_input")
                    )

                    val canSend = draft.isNotBlank()
                    CircularLedRing(
                        size = 48.dp,
                        ringWidth = 1.6.dp,
                        accentColor = if (canSend) CyanAccent else MaterialTheme.colorScheme.outline,
                        secondaryAccent = ElectricBlue,
                        isActive = canSend,
                        showSoftGlow = canSend,
                        coreColor = if (canSend) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.testTag("send_message_button"),
                        onClick = if (canSend) {
                            {
                                val r = replyTarget
                                onSendMessage(draft, r?.messageId, r?.body?.take(60))
                                draft = ""
                                replyTarget = null
                            }
                        } else null
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send",
                            tint = if (canSend) CyanAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }

    if (selectedMessage != null) {
        val msg = selectedMessage!!
        AlertDialog(
            onDismissRequest = { selectedMessage = null },
            title = { Text("Message Options") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("👍", "❤️", "🔥", "✅").forEach { emoji ->
                            TextButton(onClick = {
                                onReactMessage(msg.messageId, emoji)
                                selectedMessage = null
                            }) {
                                Text(emoji, style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }
                    if (msg.routeSummary.isNotBlank()) {
                        Text(
                            text = "Route: ${msg.routeSummary}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("BlueMez Message", msg.body))
                    selectedMessage = null
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        replyTarget = msg
                        selectedMessage = null
                    }) {
                        Text("Reply")
                    }
                    TextButton(onClick = {
                        onDeleteMessage(msg.messageId)
                        selectedMessage = null
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("Delete")
                    }
                }
            }
        )
    }

    if (showStatusLegend) {
        AlertDialog(
            onDismissRequest = { showStatusLegend = false },
            title = { Text("Delivery Status Guide") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("• Queued: Saved encrypted on device until a route opens.", style = MaterialTheme.typography.bodySmall)
                    Text("• Sending: Transmitting over Bluetooth RFCOMM.", style = MaterialTheme.typography.bodySmall)
                    Text("• Forwarded: Accepted by a relay node (not final delivery yet).", style = MaterialTheme.typography.bodySmall)
                    Text("• Delivered: Verified by recipient (SHA-256 / E2E ACK).", style = MaterialTheme.typography.bodySmall)
                    Text("• Read: Recipient opened the chat.", style = MaterialTheme.typography.bodySmall)
                    Text("• Failed: Blocked or interrupted; tap Retry.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { showStatusLegend = false }) { Text("Close") }
            }
        )
    }
}

private val LedRingRed = Color(0xFFFF3358)
private val LedRingGreen = Color(0xFF00E676)
private val OutgoingBubbleDarkStart = Color(0xFF0D2844)
private val OutgoingBubbleDarkEnd = Color(0xFF091B30)
private val IncomingBubbleDarkStart = Color(0xFF101C30)
private val IncomingBubbleDarkEnd = Color(0xFF0B1424)

@Composable
private fun ChatMessageBubble(
    message: MessageEntity,
    transfer: FileTransferEntity?,
    thumbnailFile: File?,
    ledRotation: Float,
    ledPulse: Float,
    timeFormat: SimpleDateFormat,
    onLongClickOrTap: () -> Unit,
    onRetry: () -> Unit,
    onCancelTransfer: (String) -> Unit,
    onRetryTransfer: (String) -> Unit,
    onOpenAttachment: (String) -> Unit
) {
    // Strict WhatsApp-style alignment: my outgoing messages right, incoming messages left
    val alignment = if (message.isOutgoing) Alignment.End else Alignment.Start
    val bubbleBrush = if (message.isOutgoing) {
        Brush.linearGradient(listOf(OutgoingBubbleDarkStart, OutgoingBubbleDarkEnd))
    } else {
        Brush.linearGradient(listOf(IncomingBubbleDarkStart, IncomingBubbleDarkEnd))
    }
    val textColor = Color(0xFFF3F7FF)
    val bubbleShape = RoundedCornerShape(
        topStart = 26.dp,
        topEnd = 26.dp,
        bottomStart = if (message.isOutgoing) 26.dp else 10.dp,
        bottomEnd = if (message.isOutgoing) 10.dp else 26.dp
    )
    // Opposite phase offsets keep both sides lively while staying visually harmonious
    val phaseOffset = if (message.isOutgoing) 0f else 180f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(if (message.isOutgoing) "bubble_outgoing" else "bubble_incoming"),
        horizontalAlignment = alignment
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = 96.dp, max = 310.dp)
                .padding(horizontal = 2.dp, vertical = 2.dp)
                .drawBehind {
                    val strokePx = 2.dp.toPx()
                    val glowPx = 5.5.dp.toPx()
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val angleRad = Math.toRadians(((ledRotation + phaseOffset) % 360f).toDouble())
                    val cosA = cos(angleRad).toFloat()
                    val sinA = sin(angleRad).toFloat()
                    val span = maxOf(size.width, size.height) * 0.62f
                    val start = Offset(center.x - cosA * span, center.y - sinA * span)
                    val end = Offset(center.x + cosA * span, center.y + sinA * span)

                    val outline = bubbleShape.createOutline(size, layoutDirection, this)

                    // Outer soft blinking red & green LED ambient glow hugging the exact pill outline
                    val ledGlowBrush = Brush.linearGradient(
                        colors = listOf(
                            LedRingGreen.copy(alpha = 0.28f * ledPulse),
                            Color.Transparent,
                            Color.Transparent,
                            LedRingRed.copy(alpha = 0.28f * ledPulse)
                        ),
                        start = start,
                        end = end
                    )
                    drawOutline(
                        outline = outline,
                        brush = ledGlowBrush,
                        style = Stroke(width = glowPx)
                    )

                    // Crisp animated red & green LED border ring traveling smoothly around the bubble
                    val ledRingBrush = Brush.linearGradient(
                        colors = listOf(
                            LedRingGreen.copy(alpha = 0.96f * ledPulse),
                            LedRingGreen.copy(alpha = 0.34f),
                            LedRingRed.copy(alpha = 0.34f),
                            LedRingRed.copy(alpha = 0.96f * ledPulse)
                        ),
                        start = start,
                        end = end
                    )
                    drawOutline(
                        outline = outline,
                        brush = ledRingBrush,
                        style = Stroke(width = strokePx)
                    )
                }
                .padding(2.dp)
                .clip(bubbleShape)
                .background(bubbleBrush)
                .clickable(onClick = onLongClickOrTap)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!message.replyToPreview.isNullOrBlank()) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = message.replyToPreview,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (!message.attachmentPath.isNullOrBlank() || thumbnailFile?.exists() == true) {
                    val fullFile = message.attachmentPath?.let { File(it) }
                    val isTransferring = transfer != null && transfer.status == TransferStatus.TRANSFERRING
                    val isFailed = transfer != null && (transfer.status == TransferStatus.FAILED || transfer.status == TransferStatus.CANCELLED)

                    // Show lightweight preview thumbnail immediately during transfer, full image when ready
                    val previewModel: File? = when {
                        isTransferring && thumbnailFile?.exists() == true -> thumbnailFile
                        fullFile?.exists() == true -> fullFile
                        thumbnailFile?.exists() == true -> thumbnailFile
                        else -> null
                    }

                    if (message.attachmentType == "IMAGE" && previewModel != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable {
                                    if (!isTransferring && fullFile?.exists() == true) {
                                        onOpenAttachment(fullFile.absolutePath)
                                    }
                                }
                        ) {
                            AsyncImage(
                                model = previewModel,
                                contentDescription = message.attachmentName ?: "Image attachment",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (isTransferring && transfer != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.48f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            progress = { (transfer.progressPercent / 100f).coerceIn(0f, 1f) },
                                            color = CyanAccent,
                                            trackColor = Color.White.copy(alpha = 0.25f),
                                            strokeWidth = 3.dp,
                                            modifier = Modifier.size(44.dp)
                                        )
                                        Text(
                                            text = "${transfer.progressPercent}% • ${transfer.speedBytesPerSec / 1024L} KB/s",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White
                                        )
                                        TextButton(
                                            onClick = { onCancelTransfer(transfer.transferId) }
                                        ) {
                                            Text("Cancel", color = CyanAccent)
                                        }
                                    }
                                }
                            } else if (isFailed && transfer != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.52f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    TextButton(onClick = { onRetryTransfer(transfer.transferId) }) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Retry Transfer", color = Color.White)
                                    }
                                }
                            }
                        }
                    } else if (fullFile?.exists() == true) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.clickable { onOpenAttachment(fullFile.absolutePath) }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Description, contentDescription = null)
                                Column(modifier = Modifier.weight(1f, fill = false)) {
                                    Text(
                                        text = message.attachmentName ?: "Attachment",
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val statusHint = if (isTransferring && transfer != null) {
                                        "${transfer.progressPercent}% sending..."
                                    } else {
                                        "${(message.attachmentSize / 1024).coerceAtLeast(1)} KB • Tap to open"
                                    }
                                    Text(
                                        text = statusHint,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }

                if (message.attachmentType != "IMAGE" || message.body.isNotBlank()) {
                    Text(
                        text = message.body,
                        style = if (message.attachmentType == "IMAGE") MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
                        color = if (message.attachmentType == "IMAGE") textColor.copy(alpha = 0.85f) else textColor
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Default.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(10.dp),
                        tint = textColor.copy(alpha = 0.65f)
                    )
                    Text(
                        text = timeFormat.format(Date(message.createdAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = textColor.copy(alpha = 0.72f)
                    )
                    if (!message.reaction.isNullOrBlank()) {
                        Text(text = message.reaction, style = MaterialTheme.typography.bodySmall)
                    }
                    if (message.isOutgoing) {
                        Text(
                            text = statusLabel(message.status),
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor(message.status)
                        )
                    }
                }

                if (message.status == MessageStatus.FAILED && message.isOutgoing) {
                    TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Retry")
                    }
                }
            }
        }
    }
}

private fun statusLabel(status: MessageStatus): String = when (status) {
    MessageStatus.PENDING -> "Pending"
    MessageStatus.QUEUED_FOR_RELAY -> "Queued"
    MessageStatus.SENDING -> "Sending"
    MessageStatus.FORWARDED_TO_NEXT_HOP -> "Forwarded"
    MessageStatus.DELIVERED -> "Delivered"
    MessageStatus.READ -> "Read"
    MessageStatus.FAILED -> "Failed"
}

@Composable
private fun statusColor(status: MessageStatus): Color = when (status) {
    MessageStatus.DELIVERED -> VerifiedEmerald
    MessageStatus.READ -> CyanAccent
    MessageStatus.FORWARDED_TO_NEXT_HOP, MessageStatus.QUEUED_FOR_RELAY -> RelayAmber
    MessageStatus.FAILED -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun openLocalAttachment(context: Context, path: String) {
    val file = File(path)
    if (!file.exists()) return
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = context.contentResolver.getType(uri) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
}
