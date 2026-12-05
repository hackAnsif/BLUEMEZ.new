package com.example.bluemez.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.bluemez.data.ConversationSummaryRow
import com.example.bluemez.data.MessageEntity
import com.example.bluemez.data.MessageStatus
import com.example.bluemez.data.PeerConnectivityStatus
import com.example.bluemez.data.PeerEntity
import com.example.bluemez.data.TrustStatus
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.RelayAmber
import com.example.ui.theme.VerifiedEmerald
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatsScreen(
    peers: List<PeerEntity>,
    summaries: List<ConversationSummaryRow>,
    onOpenChat: (String) -> Unit,
    onOpenDiscovery: () -> Unit,
    onOpenPeerProfile: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val summaryByPeer = summaries.associateBy { it.conversationPeerId }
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
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text = "Encrypted Chats", style = MaterialTheme.typography.headlineMedium)

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search friends or peer IDs...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chats_search_input")
        )

        if (filteredPeers.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "No friends or mesh peers yet",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Scan nearby Bluetooth devices or connect through a relay friend to start chatting.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = onOpenDiscovery) {
                        Text("Open Nearby Discovery")
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(filteredPeers, key = { it.peerId }) { peer ->
                    val summary = summaryByPeer[peer.peerId]
                    PeerChatListItem(
                        peer = peer,
                        summary = summary,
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
    val routeDescription = when (peer.connectivityStatus) {
        PeerConnectivityStatus.DIRECTLY_CONNECTED -> "Directly connected • 1 hop"
        PeerConnectivityStatus.REACHABLE_ONE_RELAY -> "Reachable through 1 relay • 2 hops"
        PeerConnectivityStatus.REACHABLE_MULTI_RELAY -> "Reachable via mesh • ${peer.hopCount} hops"
        PeerConnectivityStatus.TEMPORARILY_UNREACHABLE -> "Temporarily unreachable"
        PeerConnectivityStatus.ROUTE_UNAVAILABLE -> "Route unavailable"
        PeerConnectivityStatus.OFFLINE -> "Offline"
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenChat)
            .testTag("chat_peer_card_${peer.peerId.take(6)}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(onClick = onOpenProfile),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = peer.displayTitle.take(2).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Column(modifier = Modifier.weight(1f)) {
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
                            modifier = Modifier.size(16.dp)
                        )
                    } else if (peer.trustStatus == TrustStatus.KEY_CHANGED) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = "Key changed",
                            tint = RelayAmber,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Text(
                    text = summary?.lastBody ?: routeDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = routeDescription,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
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
    onBack: () -> Unit,
    onOpenProfile: () -> Unit,
    onMarkRead: () -> Unit,
    onSendMessage: (String, String?, String?) -> Unit,
    onRetryMessage: (String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onDeleteConversation: () -> Unit,
    onReactMessage: (String, String) -> Unit,
    onSendMediaUri: (Uri) -> Unit
) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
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

    LaunchedEffect(peerId, messages.size) {
        onMarkRead()
        if (messages.isNotEmpty() && !showSearch) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val visibleMessages = remember(messages, searchQuery, showSearch) {
        if (!showSearch || searchQuery.isBlank()) messages
        else messages.filter { it.body.contains(searchQuery, ignoreCase = true) }
    }

    val routeText = when (peer?.connectivityStatus) {
        PeerConnectivityStatus.DIRECTLY_CONNECTED -> "Direct Bluetooth • 1 hop"
        PeerConnectivityStatus.REACHABLE_ONE_RELAY -> "Reachable through relay • 2 hops"
        PeerConnectivityStatus.REACHABLE_MULTI_RELAY -> "Mesh route • ${peer.hopCount} hops"
        PeerConnectivityStatus.TEMPORARILY_UNREACHABLE -> "Unreachable • messages queued"
        else -> "Offline • store-and-forward ready"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column(modifier = Modifier.clickable(onClick = onOpenProfile)) {
                        Text(
                            text = peer?.displayTitle ?: "Peer ${peerId.take(8)}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = routeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showSearch = !showSearch }) {
                        Icon(Icons.Default.Search, contentDescription = "Search messages")
                    }
                    IconButton(onClick = { showStatusLegend = true }) {
                        Icon(Icons.Default.Info, contentDescription = "Delivery status guide")
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Conversation options")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Peer Identity & Encryption") },
                                onClick = {
                                    showMenu = false
                                    onOpenProfile()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete Conversation") },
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            if (peer?.trustStatus == TrustStatus.UNVERIFIED || peer?.trustStatus == TrustStatus.KEY_CHANGED) {
                Surface(
                    color = RelayAmber.copy(alpha = 0.16f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenProfile)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = RelayAmber, modifier = Modifier.size(18.dp))
                        Text(
                            text = if (peer.trustStatus == TrustStatus.KEY_CHANGED)
                                "Identity key changed! Tap to verify before trusting."
                            else "Peer identity unverified. Tap to compare SAS code.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visibleMessages, key = { it.messageId }) { msg ->
                    ChatMessageBubble(
                        message = msg,
                        onLongClickOrTap = { selectedMessage = msg },
                        onRetry = { onRetryMessage(msg.messageId) },
                        onOpenAttachment = { path ->
                            openLocalAttachment(context, path)
                        }
                    )
                }
            }

            if (replyTarget != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = replyTarget!!.body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { replyTarget = null }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel reply", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            // Message Composer
            Surface(
                tonalElevation = 3.dp,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        modifier = Modifier.testTag("attach_media_button")
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = "Send Image or Video")
                    }
                    IconButton(
                        onClick = {
                            documentPicker.launch(arrayOf("application/pdf", "text/plain", "application/zip", "application/*"))
                        },
                        modifier = Modifier.testTag("attach_doc_button")
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = "Send Document")
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Encrypted message (EN / മലയാളം)...") },
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_message_input")
                    )
                    IconButton(
                        onClick = {
                            val r = replyTarget
                            onSendMessage(draft, r?.messageId, r?.body?.take(60))
                            draft = ""
                            replyTarget = null
                        },
                        enabled = draft.isNotBlank(),
                        modifier = Modifier.testTag("send_message_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send",
                            tint = if (draft.isNotBlank()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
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
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    Text("• Pending / Queued for relay: Saved encrypted on device until a mesh route opens.", style = MaterialTheme.typography.bodySmall)
                    Text("• Sending: Transmitting over RFCOMM socket.", style = MaterialTheme.typography.bodySmall)
                    Text("• Forwarded to next hop: A relay accepted the encrypted packet (not final delivery yet).", style = MaterialTheme.typography.bodySmall)
                    Text("• Delivered: Intended recipient verified and stored the message (E2E ACK received).", style = MaterialTheme.typography.bodySmall)
                    Text("• Read: Recipient opened the conversation.", style = MaterialTheme.typography.bodySmall)
                    Text("• Failed: Blocked or rejected; tap Retry to resend.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { showStatusLegend = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun ChatMessageBubble(
    message: MessageEntity,
    onLongClickOrTap: () -> Unit,
    onRetry: () -> Unit,
    onOpenAttachment: (String) -> Unit
) {
    val alignment = if (message.isOutgoing) Alignment.End else Alignment.Start
    val bubbleColor = if (message.isOutgoing) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val textColor = if (message.isOutgoing) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = alignment
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (message.isOutgoing) 18.dp else 4.dp,
                bottomEnd = if (message.isOutgoing) 4.dp else 18.dp
            ),
            color = bubbleColor,
            modifier = Modifier
                .widthIn(max = 310.dp)
                .clickable(onClick = onLongClickOrTap)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!message.replyToPreview.isNullOrBlank()) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp)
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

                if (!message.attachmentPath.isNullOrBlank()) {
                    val file = File(message.attachmentPath)
                    if (message.attachmentType == "IMAGE" && file.exists()) {
                        AsyncImage(
                            model = file,
                            contentDescription = message.attachmentName ?: "Received image",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpenAttachment(message.attachmentPath) }
                        )
                    } else if (file.exists()) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.clickable { onOpenAttachment(message.attachmentPath) }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Description, contentDescription = null)
                                Column {
                                    Text(
                                        text = message.attachmentName ?: "Attachment",
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${(message.attachmentSize / 1024).coerceAtLeast(1)} KB • Tap to open",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = message.body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = textColor
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Default.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = textColor.copy(alpha = 0.7f)
                    )
                    Text(
                        text = timeFormat.format(Date(message.createdAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = textColor.copy(alpha = 0.75f)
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
                    TextButton(onClick = onRetry, contentPadding = PaddingValues(0.dp)) {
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
    MessageStatus.QUEUED_FOR_RELAY -> "Queued for relay"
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
