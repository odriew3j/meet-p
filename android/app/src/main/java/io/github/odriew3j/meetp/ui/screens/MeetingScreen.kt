package io.github.odriew3j.meetp.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.ScreenShare
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.outlined.BluetoothAudio
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Headset
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.odriew3j.meetp.R
import io.github.odriew3j.meetp.domain.model.AudioOutputRoute
import io.github.odriew3j.meetp.domain.model.ConnectionPhase
import io.github.odriew3j.meetp.domain.model.MeetingState
import io.github.odriew3j.meetp.domain.model.Participant
import io.github.odriew3j.meetp.ui.components.ErrorBanner
import io.github.odriew3j.meetp.ui.components.InitialAvatar
import io.github.odriew3j.meetp.ui.components.ReconnectingBanner
import io.github.odriew3j.meetp.ui.theme.JetBrainsMonoFamily
import io.github.odriew3j.meetp.ui.theme.StatusLive
import io.github.odriew3j.meetp.ui.theme.StatusWarning
import kotlinx.coroutines.launch

@Composable
fun MeetingScreen(
    state: MeetingState,
    onToggleMic: () -> Unit,
    onCycleAudioRoute: () -> Unit,
    onToggleCam: () -> Unit,
    onSwitchCamera: () -> Unit,
    onToggleShare: () -> Unit,
    onOpenChat: () -> Unit,
    onCloseChat: () -> Unit,
    onChatDraftChanged: (String) -> Unit,
    onSendChat: () -> Unit,
    onCopyRoomCode: (String) -> Unit,
    onShareRoomInvite: (String) -> Unit,
    onToggleLocalMute: (String) -> Unit,
    onToggleLocalHide: (String) -> Unit,
    onShowAllHidden: () -> Unit,
    onReportParticipant: (String) -> Unit,
    onDismissError: () -> Unit,
    onConfirmLeave: () -> Unit,
    modifier: Modifier = Modifier,
    videoFrames: Map<String, Bitmap> = emptyMap(),
) {
    var showLeaveDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copiedTemplate = stringResource(R.string.toast_room_copied, state.activeRoomCode)
    val phasePendingMsg = stringResource(R.string.toast_phase_media_pending)

    BackHandler(enabled = !state.isChatOpen) {
        showLeaveDialog = true
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MeetingTopBar(
                roomCode = state.activeRoomCode,
                participantCount = state.participants.size,
                capacity = state.roomCapacity,
                phase = state.connectionPhase,
                audioRoute = state.audioRoute,
                onCycleAudioRoute = onCycleAudioRoute,
                onCopy = {
                    onCopyRoomCode(state.activeRoomCode)
                    scope.launch { snackbarHostState.showSnackbar(copiedTemplate) }
                },
                onShare = { onShareRoomInvite(state.activeRoomCode) },
            )
        },
        bottomBar = {
            MeetingControlBar(
                micEnabled = state.localMicEnabled,
                camEnabled = state.localCamEnabled,
                isSharing = state.isLocalSharing,
                unreadCount = state.unreadChatCount,
                onToggleMic = onToggleMic,
                onToggleCam = onToggleCam,
                onSwitchCamera = onSwitchCamera,
                onToggleShare = {
                    onToggleShare()
                    scope.launch { snackbarHostState.showSnackbar(phasePendingMsg) }
                },
                onOpenChat = onOpenChat,
                onLeaveClicked = { showLeaveDialog = true },
            )
        },
        modifier = modifier,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp),
        ) {
            ReconnectingBanner(
                phase = state.connectionPhase,
                modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
            )

            ErrorBanner(
                error = state.error,
                onDismiss = onDismissError,
                modifier = Modifier.padding(bottom = 6.dp),
            )

            if (state.hiddenParticipants.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VisibilityOff,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.dialog_hidden_section, state.hiddenParticipants.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onShowAllHidden) {
                            Text(stringResource(R.string.action_show_all_hidden))
                        }
                    }
                }
            }

            if (state.sharerName != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .testTag("share_stage_card"),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .padding(if (videoFrames[state.sharerName] == null) 20.dp else 0.dp),
                    ) {
                        val shared = videoFrames[state.sharerName]
                        if (shared != null && state.sharerName != state.displayName) {
                            Image(
                                bitmap = shared.asImageBitmap(),
                                contentDescription = stringResource(R.string.meeting_share_stage_title, state.sharerName),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ScreenShare,
                            contentDescription = null,
                            modifier = Modifier.size(36.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.meeting_share_stage_title, state.sharerName),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.meeting_share_stage_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        }
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                val visible = state.visibleParticipants
                val columns = when {
                    maxWidth >= 840.dp -> if (visible.size <= 2) 2 else 4
                    maxWidth >= 600.dp -> if (visible.size <= 1) 1 else 3
                    visible.size <= 1 -> 1
                    else -> 2
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("participants_grid"),
                ) {
                    items(items = visible, key = { it.name }) { participant ->
                        ParticipantTile(
                            participant = participant,
                            frame = videoFrames[participant.name],
                            onToggleLocalMute = { onToggleLocalMute(participant.name) },
                            onToggleLocalHide = { onToggleLocalHide(participant.name) },
                            onReport = { onReportParticipant(participant.name) },
                        )
                    }
                }
            }
        }
    }

    if (state.isChatOpen) {
        ChatBottomSheet(
            messages = state.chatMessages,
            draft = state.chatDraft,
            onDraftChanged = onChatDraftChanged,
            onSend = onSendChat,
            onDismiss = onCloseChat,
        )
    }

    if (showLeaveDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveDialog = false },
            title = { Text(stringResource(R.string.dialog_leave_title)) },
            text = { Text(stringResource(R.string.dialog_leave_body, state.activeRoomCode)) },
            dismissButton = {
                TextButton(onClick = { showLeaveDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLeaveDialog = false
                        onConfirmLeave()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.testTag("confirm_leave_button"),
                ) {
                    Text(stringResource(R.string.action_confirm_leave))
                }
            },
        )
    }
}

@Composable
private fun MeetingTopBar(
    roomCode: String,
    participantCount: Int,
    capacity: Int,
    phase: ConnectionPhase,
    audioRoute: AudioOutputRoute,
    onCycleAudioRoute: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        when (phase) {
                            ConnectionPhase.Connected -> StatusLive
                            is ConnectionPhase.Reconnecting -> StatusWarning
                            else -> MaterialTheme.colorScheme.outline
                        },
                    ),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.meeting_room_label, roomCode),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Group,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.meeting_participants_count, participantCount, capacity),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            IconButton(
                onClick = onCycleAudioRoute,
                modifier = Modifier.testTag("audio_route_button"),
            ) {
                Icon(
                    imageVector = when (audioRoute) {
                        AudioOutputRoute.BLUETOOTH -> Icons.Outlined.BluetoothAudio
                        AudioOutputRoute.HEADSET -> Icons.Outlined.Headset
                        AudioOutputRoute.EARPIECE -> Icons.Outlined.Hearing
                        AudioOutputRoute.SPEAKER -> Icons.AutoMirrored.Outlined.VolumeUp
                    },
                    contentDescription = stringResource(R.string.cd_audio_route),
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = onCopy,
                modifier = Modifier.testTag("copy_room_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = stringResource(R.string.cd_copy_room),
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = onShare,
                modifier = Modifier.testTag("share_room_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = stringResource(R.string.cd_share_room),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ParticipantTile(
    participant: Participant,
    frame: Bitmap?,
    onToggleLocalMute: () -> Unit,
    onToggleLocalHide: () -> Unit,
    onReport: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        border = if (participant.isSharing) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.secondary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        },
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 3f)
            .testTag("participant_tile_${participant.name}"),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (frame != null && participant.camEnabled) {
                Image(
                    bitmap = frame.asImageBitmap(),
                    contentDescription = participant.name,
                    contentScale = if (participant.isSharing) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                InitialAvatar(
                    name = participant.name,
                    size = 68.dp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(bottom = 16.dp),
                )
            }

            // Remote participant moderation menu (client-side safety controls)
            if (!participant.isSelf) {
                Box(modifier = Modifier.align(Alignment.TopEnd)) {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("participant_menu_${participant.name}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MoreVert,
                            contentDescription = stringResource(R.string.cd_participant_options),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (participant.isLocallyMuted) R.string.action_unmute_local
                                        else R.string.action_mute_local,
                                    ),
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (participant.isLocallyMuted) Icons.AutoMirrored.Outlined.VolumeUp
                                    else Icons.AutoMirrored.Outlined.VolumeOff,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleLocalMute()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_hide_participant)) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Visibility, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleLocalHide()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_report_participant)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.Flag,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onReport()
                            },
                        )
                    }
                }
            }

            // Status pills (top start)
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            ) {
                if (participant.isSelf) {
                    StatusPill(text = stringResource(R.string.meeting_badge_you))
                }
                if (participant.isSharing) {
                    StatusPill(
                        text = stringResource(R.string.meeting_badge_sharing),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }

            // Bottom name & mic chip
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        val effectiveMuted = !participant.micEnabled || participant.isLocallyMuted
                        Icon(
                            imageVector = if (effectiveMuted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                            contentDescription = null,
                            tint = if (effectiveMuted) MaterialTheme.colorScheme.error else StatusLive,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = participant.name,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (participant.isLocallyMuted) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "· " + stringResource(R.string.meeting_badge_local_muted),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = CircleShape,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun MeetingControlBar(
    micEnabled: Boolean,
    camEnabled: Boolean,
    isSharing: Boolean,
    unreadCount: Int,
    onToggleMic: () -> Unit,
    onToggleCam: () -> Unit,
    onSwitchCamera: () -> Unit,
    onToggleShare: () -> Unit,
    onOpenChat: () -> Unit,
    onLeaveClicked: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
        ) {
            ControlIcon(
                icon = if (micEnabled) Icons.Outlined.Mic else Icons.Outlined.MicOff,
                label = stringResource(R.string.action_mic),
                contentDescription = stringResource(R.string.cd_toggle_mic),
                active = micEnabled,
                onClick = onToggleMic,
                testTag = "mic_button",
            )
            ControlIcon(
                icon = if (camEnabled) Icons.Outlined.Videocam else Icons.Outlined.VideocamOff,
                label = stringResource(R.string.action_camera),
                contentDescription = stringResource(R.string.cd_toggle_cam),
                active = camEnabled,
                onClick = onToggleCam,
                testTag = "cam_button",
            )
            ControlIcon(
                icon = Icons.Outlined.Cameraswitch,
                label = stringResource(R.string.action_flip),
                contentDescription = stringResource(R.string.cd_switch_camera),
                active = false,
                onClick = onSwitchCamera,
                testTag = "flip_cam_button",
            )
            ControlIcon(
                icon = Icons.AutoMirrored.Outlined.ScreenShare,
                label = stringResource(R.string.action_share),
                contentDescription = stringResource(R.string.cd_toggle_share),
                active = isSharing,
                onClick = onToggleShare,
                testTag = "share_screen_button",
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = CircleShape,
                    onClick = onOpenChat,
                    modifier = Modifier.testTag("chat_button"),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(48.dp),
                    ) {
                        BadgedBox(
                            badge = {
                                if (unreadCount > 0) {
                                    Badge {
                                        Text(
                                            text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Chat,
                                contentDescription = stringResource(R.string.cd_open_chat),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.action_chat),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    color = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                    shape = CircleShape,
                    onClick = onLeaveClicked,
                    modifier = Modifier.testTag("leave_button"),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CallEnd,
                            contentDescription = stringResource(R.string.cd_leave_meeting),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.action_leave),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun ControlIcon(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            shape = CircleShape,
            onClick = onClick,
            modifier = Modifier.testTag(testTag),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
