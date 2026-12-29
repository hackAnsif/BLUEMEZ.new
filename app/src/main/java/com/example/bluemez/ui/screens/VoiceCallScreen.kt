package com.example.bluemez.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.bluemez.call.CallPhase
import com.example.bluemez.call.VoiceCallUiState
import com.example.bluemez.ui.components.UserAvatar
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.VerifiedEmerald

private val CallRed = Color(0xFFFF3B5C)

/**
 * Full-screen encrypted Bluetooth Classic voice call overlay.
 * Appears automatically above any destination when an outgoing/incoming/active call is live.
 */
@Composable
fun VoiceCallScreenOverlay(
    callState: VoiceCallUiState,
    peerAvatarPath: String?,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onEndCall: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onDismissEnded: () -> Unit
) {
    if (callState.phase == CallPhase.IDLE) return

    val infiniteTransition = rememberInfiniteTransition(label = "call_pulse")
    val ringPulse by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "call_ring_expand"
    )

    val isLive = callState.phase == CallPhase.ACTIVE
    val isRinging = callState.phase == CallPhase.INCOMING_RINGING || callState.phase == CallPhase.OUTGOING_RINGING
    val accent = when (callState.phase) {
        CallPhase.ACTIVE -> VerifiedEmerald
        CallPhase.INCOMING_RINGING -> CyanAccent
        CallPhase.OUTGOING_RINGING -> ElectricBlue
        CallPhase.ENDED -> CallRed
        CallPhase.IDLE -> CyanAccent
    }
    val energyLevel = maxOf(callState.localAudioLevel, callState.remoteAudioLevel)

    val statusText = when (callState.phase) {
        CallPhase.OUTGOING_RINGING -> "Calling over Bluetooth..."
        CallPhase.INCOMING_RINGING -> "Incoming Bluetooth Call"
        CallPhase.ACTIVE -> formatCallDuration(callState.elapsedSeconds)
        CallPhase.ENDED -> callState.endReason ?: "Call ended"
        CallPhase.IDLE -> ""
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF040A14), Color(0xFF071326), Color(0xFF03070F))
                )
            )
            .clickable(enabled = callState.phase == CallPhase.ENDED, onClick = onDismissEnded)
            .windowInsetsPadding(
                WindowInsets.statusBars
                    .union(WindowInsets.navigationBars)
                    .union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Vertical + WindowInsetsSides.Horizontal)
            )
            .padding(horizontal = 24.dp, vertical = 28.dp)
            .testTag("voice_call_overlay")
    ) {
        // Top E2EE Badge
        Surface(
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.08f),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Direct Bluetooth • E2EE AES-256-GCM",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.88f)
                )
            }
        }

        // Center Caller Avatar with Live Audio-Reactive Concentric LED Rings
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(
                modifier = Modifier.size(220.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val baseR = size.minDimension * 0.31f
                    if (isRinging || isLive) {
                        val ripple1 = baseR + (size.minDimension * 0.17f * ringPulse)
                        val alpha1 = ((1f - ringPulse) * (if (isLive) 0.48f else 0.55f)).coerceIn(0f, 1f)
                        drawCircle(
                            color = accent.copy(alpha = alpha1),
                            radius = ripple1,
                            style = Stroke(width = 2.dp.toPx())
                        )

                        val delayed = (ringPulse + 0.5f) % 1f
                        val ripple2 = baseR + (size.minDimension * 0.17f * delayed)
                        val alpha2 = ((1f - delayed) * 0.35f).coerceIn(0f, 1f)
                        drawCircle(
                            color = accent.copy(alpha = alpha2),
                            radius = ripple2,
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                    }
                    if (isLive && energyLevel > 0.04f) {
                        drawCircle(
                            color = accent.copy(alpha = 0.16f + energyLevel * 0.25f),
                            radius = baseR + energyLevel * 32.dp.toPx()
                        )
                    }
                }

                UserAvatar(
                    avatarPath = peerAvatarPath,
                    fallbackText = callState.peerName.ifBlank { "BT" },
                    size = 128.dp,
                    ringWidth = 3.dp,
                    ringColor = accent,
                    secondaryAccent = if (isLive) CyanAccent else ElectricBlue,
                    isActive = isLive || isRinging
                )
            }

            Text(
                text = callState.peerName.ifBlank { "BlueMez Peer" },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )

            Text(
                text = statusText,
                style = MaterialTheme.typography.titleMedium,
                color = if (callState.phase == CallPhase.ENDED) CallRed else accent,
                textAlign = TextAlign.Center
            )

            if (isLive) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PhoneInTalk,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.65f),
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (callState.isMuted) "Microphone muted" else "G.711 Low-Latency Audio • 16 kHz",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                }
            }
        }

        // Bottom Controls
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (callState.phase) {
                CallPhase.INCOMING_RINGING -> {
                    CallActionCircle(
                        icon = Icons.Default.CallEnd,
                        label = "Decline",
                        background = CallRed,
                        iconTint = Color.White,
                        testTag = "call_reject_button",
                        onClick = onReject
                    )
                    CallActionCircle(
                        icon = Icons.Default.Call,
                        label = "Accept",
                        background = VerifiedEmerald,
                        iconTint = Color(0xFF04140B),
                        testTag = "call_accept_button",
                        onClick = onAccept
                    )
                }

                CallPhase.OUTGOING_RINGING, CallPhase.ACTIVE -> {
                    CallActionCircle(
                        icon = if (callState.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                        label = if (callState.isMuted) "Muted" else "Mute",
                        background = if (callState.isMuted) Color.White else Color.White.copy(alpha = 0.14f),
                        iconTint = if (callState.isMuted) Color(0xFF07101E) else Color.White,
                        testTag = "call_mute_button",
                        onClick = onToggleMute
                    )
                    CallActionCircle(
                        icon = Icons.Default.CallEnd,
                        label = "End",
                        background = CallRed,
                        iconTint = Color.White,
                        sizeDp = 68,
                        testTag = "call_end_button",
                        onClick = onEndCall
                    )
                    CallActionCircle(
                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                        label = "Speaker",
                        background = if (callState.isSpeakerOn) CyanAccent else Color.White.copy(alpha = 0.14f),
                        iconTint = if (callState.isSpeakerOn) Color(0xFF04131E) else Color.White,
                        testTag = "call_speaker_button",
                        onClick = onToggleSpeaker
                    )
                }

                CallPhase.ENDED -> {
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier
                            .height(48.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onDismissEnded)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 24.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Dismiss", color = Color.White, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                CallPhase.IDLE -> Unit
            }
        }
    }
}

@Composable
private fun CallActionCircle(
    icon: ImageVector,
    label: String,
    background: Color,
    iconTint: Color,
    sizeDp: Int = 60,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = background,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick)
                .testTag(testTag)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconTint,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.8f)
        )
    }
}

private fun formatCallDuration(seconds: Long): String {
    val mins = seconds / 60L
    val secs = seconds % 60L
    return "%02d:%02d".format(mins, secs)
}
