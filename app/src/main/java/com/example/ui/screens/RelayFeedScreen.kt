package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DevicePairing
import com.example.data.DeviceRole
import com.example.data.MessageCategory
import com.example.data.PairingStatus
import com.example.data.SharedMessage
import com.example.data.UiState
import com.example.util.DeviceIntents
import com.google.firebase.Timestamp

@Composable
fun RelayFeedScreen(
    currentUserId: String,
    activePairing: DevicePairing?,
    messagesState: UiState<List<SharedMessage>>,
    selectedCategory: MessageCategory?,
    deviceRole: DeviceRole,
    autoForwardNotifsActive: Boolean,
    autoForwardSmsActive: Boolean,
    onSelectCategory: (MessageCategory?) -> Unit,
    onGoToLink: () -> Unit,
    onGoToSettings: () -> Unit,
    onOpenCompose: () -> Unit,
    onToggleAck: (SharedMessage) -> Unit,
    onDeleteMessage: (SharedMessage) -> Unit,
) {
    val context = LocalContext.current
    val isActiveLink = activePairing?.parsedStatus == PairingStatus.ACTIVE

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "status_banner") {
                LiveConnectionBanner(
                    currentUserId = currentUserId,
                    activePairing = activePairing,
                    onGoToLink = onGoToLink,
                )
            }

            if (isActiveLink && deviceRole != DeviceRole.VIEWER) {
                item(key = "forwarding_strip") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ForwardingPill(
                            label = if (autoForwardNotifsActive) "Notifs: Auto On" else "Notifs: Setup",
                            active = autoForwardNotifsActive,
                            onClick = onGoToSettings,
                            modifier = Modifier.weight(1f).testTag("feed_notif_status_pill"),
                        )
                        ForwardingPill(
                            label = if (autoForwardSmsActive) "SMS: Auto On" else "SMS: Setup",
                            active = autoForwardSmsActive,
                            onClick = onGoToSettings,
                            modifier = Modifier.weight(1f).testTag("feed_sms_status_pill"),
                        )
                    }
                }
            }

            if (isActiveLink && deviceRole == DeviceRole.VIEWER) {
                item(key = "viewer_only_strip") {
                    ForwardingPill(
                        label = "View Only · This phone doesn't send alerts",
                        active = true,
                        onClick = onGoToSettings,
                        modifier = Modifier.fillMaxWidth().testTag("feed_viewer_only_pill"),
                    )
                }
            }

            if (isActiveLink && deviceRole != DeviceRole.SENDER) {
                item(key = "filter_chips") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { onSelectCategory(null) },
                            label = { Text("All") },
                            modifier = Modifier.testTag("filter_all"),
                        )
                        MessageCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = {
                                    onSelectCategory(if (selectedCategory == cat) null else cat)
                                },
                                label = { Text(cat.label) },
                                modifier = Modifier.testTag("filter_${cat.name.lowercase()}"),
                            )
                        }
                    }
                }
            }

            when {
                !isActiveLink -> {
                    item(key = "not_linked_empty") {
                        EmptyRelayCard(
                            title = if (activePairing?.parsedStatus == PairingStatus.OPEN) {
                                "Waiting for second phone"
                            } else {
                                "Link two phones to start"
                            },
                            subtitle = if (activePairing?.parsedStatus == PairingStatus.OPEN) {
                                "Open NotiSms Bridge on your other phone and enter code ${activePairing.id} to start real-time sharing."
                            } else {
                                "Create a 6-character code or enter one from your other phone to relay notifications, texts, and links live."
                            },
                            ctaLabel = if (activePairing?.parsedStatus == PairingStatus.OPEN) {
                                "View Pairing Code"
                            } else {
                                "Link a Phone"
                            },
                            onCtaClick = onGoToLink,
                        )
                    }
                }

                deviceRole == DeviceRole.SENDER -> {
                    item(key = "sender_only_state") {
                        EmptyRelayCard(
                            title = "Sending alerts to linked phone",
                            subtitle = "This device is set to Send Only. Incoming alerts from the other phone are hidden and silenced here.",
                            ctaLabel = "Change Role in Settings",
                            onCtaClick = onGoToSettings,
                        )
                    }
                }

                messagesState is UiState.Loading -> {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }

                messagesState is UiState.Error -> {
                    item(key = "error") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = messagesState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }

                messagesState is UiState.Success -> {
                    val filtered = if (selectedCategory == null) {
                        messagesState.data
                    } else {
                        messagesState.data.filter { it.parsedCategory == selectedCategory }
                    }

                    if (filtered.isEmpty()) {
                        item(key = "empty_feed") {
                            EmptyRelayCard(
                                title = if (selectedCategory == null) {
                                    "Your relay feed is quiet"
                                } else {
                                    "No ${selectedCategory.label.lowercase()} alerts yet"
                                },
                                subtitle = "Tap Send Alert below, or share text from any app via Android's Share Sheet to beam it instantly.",
                                ctaLabel = "Send First Alert",
                                onCtaClick = onOpenCompose,
                            )
                        }
                    } else {
                        items(filtered, key = { it.id }) { message ->
                            RelayedMessageCard(
                                message = message,
                                isFromMe = message.senderUid == currentUserId,
                                onToggleAck = { onToggleAck(message) },
                                onReplySms = {
                                    DeviceIntents.openSmsComposer(context, message.body)
                                },
                                onCopy = {
                                    DeviceIntents.copyToClipboard(context, "Message", message.body)
                                },
                                onShare = {
                                    DeviceIntents.shareText(
                                        context,
                                        "Share alert",
                                        "${message.title}\n${message.body}",
                                    )
                                },
                                onDelete = { onDeleteMessage(message) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveConnectionBanner(
    currentUserId: String,
    activePairing: DevicePairing?,
    onGoToLink: () -> Unit,
) {
    val isActive = activePairing?.parsedStatus == PairingStatus.ACTIVE
    val isOpen = activePairing?.parsedStatus == PairingStatus.OPEN

    val pulseTransition = rememberInfiniteTransition(label = "live_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_scale",
    )

    val dotColor = when {
        isActive -> MaterialTheme.colorScheme.primary
        isOpen -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.outline
    }

    val containerColor = when {
        isActive -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        isOpen -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.surfaceContainer
    }

    Surface(
        onClick = onGoToLink,
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = dotColor.copy(alpha = 0.35f),
                shape = RoundedCornerShape(18.dp),
            )
            .testTag("live_connection_banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isActive || isOpen) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(dotColor.copy(alpha = 0.28f)),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        isActive -> "Linked · ${activePairing.partnerLabelFor(currentUserId)}"
                        isOpen -> "Pending code · ${activePairing.id}"
                        else -> "No phone linked yet"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        isActive -> "Real-time channel active (${activePairing.id})"
                        isOpen -> "Tap to view or share your invite code"
                        else -> "Tap to pair a second Android device"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.Rounded.PhonelinkSetup,
                contentDescription = null,
                tint = dotColor,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun ForwardingPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = if (active) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (active) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        modifier = modifier
            .border(
                width = 1.dp,
                color = if (active) accent.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(12.dp),
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RelayedMessageCard(
    message: SharedMessage,
    isFromMe: Boolean,
    onToggleAck: () -> Unit,
    onReplySms: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val category = message.parsedCategory
    val accentColor = when (category) {
        MessageCategory.NOTIFICATION -> MaterialTheme.colorScheme.primary
        MessageCategory.TEXT -> MaterialTheme.colorScheme.secondary
        MessageCategory.URGENT -> MaterialTheme.colorScheme.tertiary
        MessageCategory.LINK -> MaterialTheme.colorScheme.primary
    }
    val categoryIcon = when (category) {
        MessageCategory.NOTIFICATION -> Icons.Outlined.NotificationsActive
        MessageCategory.TEXT -> Icons.Outlined.ChatBubbleOutline
        MessageCategory.URGENT -> Icons.Outlined.PriorityHigh
        MessageCategory.LINK -> Icons.Outlined.Link
    }
    val cardColor by animateColorAsState(
        targetValue = if (isFromMe) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "card_color",
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cardColor,
        tonalElevation = if (isFromMe) 1.dp else 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (category == MessageCategory.URGENT) {
                    accentColor.copy(alpha = 0.5f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                },
                shape = RoundedCornerShape(18.dp),
            )
            .testTag("message_card_${message.id}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(44.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(accentColor),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = categoryIcon,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = buildString {
                                    append(category.label.uppercase())
                                    if (!message.sourceApp.isNullOrBlank()) {
                                        append(" · ")
                                        append(message.sourceApp.uppercase())
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = accentColor,
                            )
                        }
                        Text(
                            text = formatRelativeTime(message.createdAt),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = message.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = message.body,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = if (isFromMe) {
                            "Sent from this phone (${message.senderDeviceName})"
                        } else {
                            "From ${message.senderDeviceName}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = onToggleAck,
                    modifier = Modifier.testTag("ack_button_${message.id}"),
                ) {
                    Icon(
                        imageVector = if (message.acknowledged) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.Outlined.CheckCircle
                        },
                        contentDescription = stringResource(R.string.cd_ack_message),
                        tint = if (message.acknowledged) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (message.acknowledged) "Got it" else "Acknowledge",
                        color = if (message.acknowledged) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onReplySms,
                        modifier = Modifier.testTag("sms_reply_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Sms,
                            contentDescription = stringResource(R.string.cd_reply_sms),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onCopy,
                        modifier = Modifier.testTag("copy_msg_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.cd_copy_message),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onShare,
                        modifier = Modifier.testTag("share_msg_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = stringResource(R.string.cd_share_message),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_msg_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete_message),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyRelayCard(
    title: String,
    subtitle: String,
    ctaLabel: String,
    onCtaClick: () -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "empty_sonar")
    val ringProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sonar_ring",
    )
    val crimson = MaterialTheme.colorScheme.primary
    val gold = MaterialTheme.colorScheme.secondary

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f),
                shape = RoundedCornerShape(24.dp),
            )
            .padding(top = 8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxRadius = (minOf(size.width, size.height) * 0.48f)
                    repeat(3) { i ->
                        val phase = (ringProgress + i / 3f) % 1f
                        val radius = maxRadius * (0.28f + 0.72f * phase)
                        val alpha = (1f - phase) * 0.55f
                        drawCircle(
                            color = if (i % 2 == 0) crimson.copy(alpha = alpha) else gold.copy(alpha = alpha),
                            radius = radius,
                            center = center,
                            style = Stroke(width = 3f),
                        )
                    }
                    drawCircle(
                        color = crimson.copy(alpha = 0.18f),
                        radius = 44f,
                        center = center,
                    )
                    drawCircle(
                        color = gold.copy(alpha = 0.65f),
                        radius = 44f,
                        center = center,
                        style = Stroke(width = 2.5f),
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.NotificationsActive,
                    contentDescription = stringResource(R.string.cd_empty_relay),
                    tint = gold,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onCtaClick,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("empty_state_cta_button"),
            ) {
                Text(ctaLabel)
            }
        }
    }
}

private fun formatRelativeTime(timestamp: Timestamp?): String {
    if (timestamp == null) return "Syncing…"
    val diffSec = ((System.currentTimeMillis() - timestamp.toDate().time) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 45 -> "Just now"
        diffSec < 3600 -> "${diffSec / 60}m ago"
        diffSec < 86_400 -> "${diffSec / 3600}h ago"
        else -> "${diffSec / 86_400}d ago"
    }
}
