package io.github.odriew3j.meetp.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.odriew3j.meetp.R
import io.github.odriew3j.meetp.domain.model.ConnectionPhase
import io.github.odriew3j.meetp.domain.model.MeetingError
import io.github.odriew3j.meetp.domain.model.ProtocolErrorCode
import io.github.odriew3j.meetp.ui.theme.AvatarColors
import io.github.odriew3j.meetp.ui.theme.StatusWarningContainerDark
import io.github.odriew3j.meetp.ui.theme.StatusWarningContainerLight
import io.github.odriew3j.meetp.ui.theme.StatusWarningTextDark
import io.github.odriew3j.meetp.ui.theme.StatusWarningTextLight
import kotlin.math.abs

@Composable
fun meetingErrorText(error: MeetingError): String = when (error) {
    MeetingError.EmptyName -> stringResource(R.string.error_empty_name)
    MeetingError.InvalidServerUrl -> stringResource(R.string.error_invalid_server_url)
    MeetingError.CleartextNotAllowed -> stringResource(R.string.error_cleartext_not_allowed)
    MeetingError.InvalidRoomCode -> stringResource(R.string.error_invalid_room_code)
    MeetingError.MicPermissionDenied -> stringResource(R.string.error_mic_permission_denied)
    MeetingError.MicUnavailable -> stringResource(R.string.error_mic_unavailable)
    is MeetingError.ConnectionFailed -> stringResource(R.string.error_connection_failed)
    is MeetingError.ServerError -> when (error.code) {
        ProtocolErrorCode.NAME_TAKEN -> stringResource(R.string.error_name_taken)
        ProtocolErrorCode.ROOM_FULL -> stringResource(R.string.error_room_full)
        ProtocolErrorCode.RATE_LIMITED -> stringResource(R.string.error_rate_limited)
        ProtocolErrorCode.SHARE_BUSY -> error.detail.ifBlank { stringResource(R.string.error_share_busy, "") }
        else -> error.detail.ifBlank { stringResource(R.string.error_connection_failed) }
    }
}

@Composable
fun ErrorBanner(
    error: MeetingError?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = error != null,
        enter = expandVertically(),
        exit = shrinkVertically(),
        modifier = modifier,
    ) {
        if (error != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("error_banner"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = meetingErrorText(error),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.error_dismiss),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ReconnectingBanner(
    phase: ConnectionPhase,
    modifier: Modifier = Modifier,
) {
    val reconnecting = phase as? ConnectionPhase.Reconnecting
    AnimatedVisibility(
        visible = reconnecting != null,
        enter = expandVertically(),
        exit = shrinkVertically(),
        modifier = modifier,
    ) {
        if (reconnecting != null) {
            val isDark = isSystemInDarkTheme()
            val containerColor = if (isDark) StatusWarningContainerDark else StatusWarningContainerLight
            val contentColor = if (isDark) StatusWarningTextDark else StatusWarningTextLight
            Surface(
                color = containerColor,
                contentColor = contentColor,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reconnecting_banner"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Sync,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (reconnecting.nextRetrySeconds > 0) {
                            stringResource(
                                R.string.meeting_reconnecting,
                                reconnecting.attempt,
                                reconnecting.nextRetrySeconds,
                            )
                        } else {
                            stringResource(R.string.meeting_reconnecting_now)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun InitialAvatar(
    name: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val bgColor = AvatarColors[abs(name.hashCode()) % AvatarColors.size]
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor.copy(alpha = 0.22f)),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size * 0.84f)
                .clip(CircleShape)
                .background(bgColor),
        ) {
            Text(
                text = initial,
                color = Color.White,
                style = if (size >= 64.dp) {
                    MaterialTheme.typography.headlineMedium
                } else {
                    MaterialTheme.typography.titleMedium
                },
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
