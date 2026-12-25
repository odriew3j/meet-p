package io.github.odriew3j.meetp.domain.model

import io.github.odriew3j.meetp.domain.util.ReconnectBackoff

/**
 * Inputs fed into [MeetingReducer] from either the user or the WebSocket transport.
 */
sealed interface MeetingAction {
    data class SocketJoined(
        val room: String,
        val members: List<String>,
        val states: Map<String, Pair<Boolean, Boolean>>,
        val sharer: String?,
    ) : MeetingAction

    data class SocketMemberJoined(val name: String) : MeetingAction
    data class SocketMemberLeft(val name: String) : MeetingAction
    data class SocketChatReceived(
        val sender: String,
        val text: String,
        val timestampSeconds: Double,
    ) : MeetingAction

    data class SocketStateChanged(val name: String, val mic: Boolean, val cam: Boolean) : MeetingAction
    data class SocketShareChanged(val name: String?) : MeetingAction
    data class SocketErrorReceived(val code: ProtocolErrorCode, val detail: String) : MeetingAction
    data class SocketDisconnected(val reason: String?) : MeetingAction

    data class ReconnectScheduled(val attempt: Int, val delayMs: Long) : MeetingAction
    data class ConnectRequested(
        val serverUrl: String,
        val displayName: String,
        val roomCode: String,
        val sessionToken: String,
    ) : MeetingAction

    data object ToggleMic : MeetingAction
    data object ToggleCam : MeetingAction
    data object SwitchCamera : MeetingAction
    data class ToggleLocalMute(val participantName: String) : MeetingAction
    data class ToggleLocalHide(val participantName: String) : MeetingAction
    data object ShowAllHidden : MeetingAction
    data class SetChatOpen(val open: Boolean) : MeetingAction
    data class UpdateChatDraft(val text: String) : MeetingAction
    data object LeaveRequested : MeetingAction
    data object ClearError : MeetingAction
}

/**
 * Side effects emitted by [MeetingReducer] for the ViewModel/transport shell to execute.
 */
sealed interface MeetingEffect {
    data object SendJoin : MeetingEffect
    data class SendStateDebounced(val mic: Boolean, val cam: Boolean) : MeetingEffect
    data object StopLocalShare : MeetingEffect
    data class ScheduleReconnect(val attempt: Int, val delayMs: Long) : MeetingEffect
    data object ResetReconnectBackoff : MeetingEffect
    data object DisconnectAndRelease : MeetingEffect
}

data class ReduceResult(
    val state: MeetingState,
    val effects: List<MeetingEffect> = emptyList(),
)

/**
 * Pure, deterministic state reducer for Meet-P rooms.
 * Designed so every protocol rule and reconnect decision can be tested on the JVM without mocks.
 */
class MeetingReducer(
    private val backoff: ReconnectBackoff = ReconnectBackoff(),
) {
    fun reduce(state: MeetingState, action: MeetingAction): ReduceResult = when (action) {
        is MeetingAction.ConnectRequested -> ReduceResult(
            state = state.copy(
                serverUrl = action.serverUrl,
                displayName = action.displayName,
                roomCodeInput = action.roomCode,
                activeRoomCode = action.roomCode,
                sessionToken = action.sessionToken,
                connectionPhase = ConnectionPhase.Connecting,
                isQuitting = false,
                error = null,
            ),
        )

        is MeetingAction.SocketJoined -> {
            backoff.reset()
            val selfName = state.displayName
            val existingLocalPrefs = state.participants.associateBy { it.name }
            val members = action.members.map { name ->
                val (mic, cam) = action.states[name] ?: (true to true)
                val prev = existingLocalPrefs[name]
                val isSelf = name == selfName
                Participant(
                    name = name,
                    micEnabled = if (isSelf) state.localMicEnabled else mic,
                    camEnabled = if (isSelf) state.localCamEnabled else cam,
                    isSharing = name == action.sharer,
                    isSelf = isSelf,
                    isLocallyMuted = prev?.isLocallyMuted ?: false,
                    isLocallyHidden = prev?.isLocallyHidden ?: false,
                )
            }
            ReduceResult(
                state = state.copy(
                    screen = Screen.MEETING,
                    activeRoomCode = action.room,
                    roomCodeInput = action.room,
                    connectionPhase = ConnectionPhase.Connected,
                    hasJoinedOnce = true,
                    participants = members,
                    sharerName = action.sharer,
                    isLocalSharing = action.sharer != null && action.sharer == selfName,
                    error = null,
                ),
                effects = listOf(
                    MeetingEffect.ResetReconnectBackoff,
                    // Announce our actual mic/cam state right after joining (matches web/index.html).
                    MeetingEffect.SendStateDebounced(state.localMicEnabled, state.localCamEnabled),
                ),
            )
        }

        is MeetingAction.SocketMemberJoined -> {
            val isSelf = action.name == state.displayName
            val updated = if (state.participants.any { it.name == action.name }) {
                state.participants
            } else {
                state.participants + Participant(
                    name = action.name,
                    micEnabled = if (isSelf) state.localMicEnabled else true,
                    camEnabled = if (isSelf) state.localCamEnabled else true,
                    isSharing = action.name == state.sharerName,
                    isSelf = isSelf,
                )
            }
            // The server echoes `member_joined` for ourselves too; only re-send state for peers.
            val effects = if (!isSelf && state.connectionPhase == ConnectionPhase.Connected) {
                listOf(MeetingEffect.SendStateDebounced(state.localMicEnabled, state.localCamEnabled))
            } else {
                emptyList()
            }
            ReduceResult(state = state.copy(participants = updated), effects = effects)
        }

        is MeetingAction.SocketMemberLeft -> {
            val updated = state.participants.filterNot { it.name == action.name }
            val clearedShare = if (state.sharerName == action.name) null else state.sharerName
            ReduceResult(
                state = state.copy(
                    participants = updated,
                    sharerName = clearedShare,
                    isLocalSharing = if (clearedShare == null) false else state.isLocalSharing,
                ),
            )
        }

        is MeetingAction.SocketChatReceived -> {
            val msg = ChatMessage(
                id = state.nextMessageId,
                sender = action.sender,
                text = action.text,
                timestampSeconds = action.timestampSeconds,
                isSelf = action.sender == state.displayName,
            )
            val incrementUnread = !state.isChatOpen && !msg.isSelf
            ReduceResult(
                state = state.copy(
                    chatMessages = state.chatMessages + msg,
                    unreadChatCount = if (incrementUnread) state.unreadChatCount + 1 else state.unreadChatCount,
                    nextMessageId = state.nextMessageId + 1L,
                ),
            )
        }

        is MeetingAction.SocketStateChanged -> {
            val updated = state.participants.map { p ->
                if (p.name == action.name) p.copy(micEnabled = action.mic, camEnabled = action.cam) else p
            }
            val selfUpdate = action.name == state.displayName
            ReduceResult(
                state = state.copy(
                    participants = updated,
                    localMicEnabled = if (selfUpdate) action.mic else state.localMicEnabled,
                    localCamEnabled = if (selfUpdate) action.cam else state.localCamEnabled,
                ),
            )
        }

        is MeetingAction.SocketShareChanged -> {
            val updated = state.participants.map { p -> p.copy(isSharing = p.name == action.name) }
            val lostShare = state.isLocalSharing && action.name != state.displayName
            ReduceResult(
                state = state.copy(
                    participants = updated,
                    sharerName = action.name,
                    isLocalSharing = action.name != null && action.name == state.displayName,
                ),
                effects = if (lostShare) listOf(MeetingEffect.StopLocalShare) else emptyList(),
            )
        }

        is MeetingAction.SocketErrorReceived -> {
            val err = MeetingError.ServerError(action.code, action.detail)
            val effects = mutableListOf<MeetingEffect>()
            if (action.code == ProtocolErrorCode.SHARE_BUSY) {
                effects += MeetingEffect.StopLocalShare
            }
            if (!state.hasJoinedOnce) {
                // First join rejected: return to Disconnected and NEVER auto-retry.
                effects += MeetingEffect.DisconnectAndRelease
                ReduceResult(
                    state = state.copy(
                        screen = Screen.JOIN,
                        connectionPhase = ConnectionPhase.Disconnected,
                        error = err,
                    ),
                    effects = effects,
                )
            } else {
                ReduceResult(
                    state = state.copy(
                        isLocalSharing = if (action.code == ProtocolErrorCode.SHARE_BUSY) false else state.isLocalSharing,
                        error = err,
                    ),
                    effects = effects,
                )
            }
        }

        is MeetingAction.SocketDisconnected -> {
            if (state.isQuitting) {
                ReduceResult(
                    state = state.copy(
                        screen = Screen.JOIN,
                        connectionPhase = ConnectionPhase.Disconnected,
                        hasJoinedOnce = false,
                        participants = emptyList(),
                        chatMessages = emptyList(),
                        unreadChatCount = 0,
                        sharerName = null,
                        isLocalSharing = false,
                        isChatOpen = false,
                    ),
                )
            } else if (!state.hasJoinedOnce) {
                // Connection failed before the first `joined` completed — do not auto-retry.
                ReduceResult(
                    state = state.copy(
                        screen = Screen.JOIN,
                        connectionPhase = ConnectionPhase.Disconnected,
                        error = state.error ?: MeetingError.ConnectionFailed(action.reason),
                    ),
                )
            } else {
                // Unexpected drop after joining: schedule exponential backoff reconnect.
                val delayMs = backoff.nextDelayMs()
                val attempt = backoff.currentAttempt
                ReduceResult(
                    state = state.copy(
                        connectionPhase = ConnectionPhase.Reconnecting(
                            attempt = attempt,
                            nextRetrySeconds = ((delayMs + 999) / 1000).toInt(),
                        ),
                    ),
                    effects = listOf(MeetingEffect.ScheduleReconnect(attempt = attempt, delayMs = delayMs)),
                )
            }
        }

        is MeetingAction.ReconnectScheduled -> ReduceResult(
            state = state.copy(
                connectionPhase = ConnectionPhase.Reconnecting(
                    attempt = action.attempt,
                    nextRetrySeconds = ((action.delayMs + 999) / 1000).toInt(),
                ),
            ),
        )

        is MeetingAction.ToggleMic -> {
            val next = !state.localMicEnabled
            val updated = state.participants.map { p ->
                if (p.isSelf) p.copy(micEnabled = next) else p
            }
            ReduceResult(
                state = state.copy(localMicEnabled = next, participants = updated),
                effects = listOf(MeetingEffect.SendStateDebounced(next, state.localCamEnabled)),
            )
        }

        is MeetingAction.ToggleCam -> {
            val next = !state.localCamEnabled
            val updated = state.participants.map { p ->
                if (p.isSelf) p.copy(camEnabled = next) else p
            }
            ReduceResult(
                state = state.copy(localCamEnabled = next, participants = updated),
                effects = listOf(MeetingEffect.SendStateDebounced(state.localMicEnabled, next)),
            )
        }

        is MeetingAction.SwitchCamera -> ReduceResult(
            state = state.copy(isFrontCamera = !state.isFrontCamera),
        )

        is MeetingAction.ToggleLocalMute -> ReduceResult(
            state = state.copy(
                participants = state.participants.map { p ->
                    if (p.name == action.participantName && !p.isSelf) {
                        p.copy(isLocallyMuted = !p.isLocallyMuted)
                    } else {
                        p
                    }
                },
            ),
        )

        is MeetingAction.ToggleLocalHide -> ReduceResult(
            state = state.copy(
                participants = state.participants.map { p ->
                    if (p.name == action.participantName && !p.isSelf) {
                        p.copy(isLocallyHidden = !p.isLocallyHidden)
                    } else {
                        p
                    }
                },
            ),
        )

        is MeetingAction.ShowAllHidden -> ReduceResult(
            state = state.copy(
                participants = state.participants.map { p -> p.copy(isLocallyHidden = false) },
            ),
        )

        is MeetingAction.SetChatOpen -> ReduceResult(
            state = state.copy(
                isChatOpen = action.open,
                unreadChatCount = if (action.open) 0 else state.unreadChatCount,
            ),
        )

        is MeetingAction.UpdateChatDraft -> ReduceResult(
            state = state.copy(chatDraft = action.text.take(2000)),
        )

        is MeetingAction.LeaveRequested -> {
            backoff.reset()
            ReduceResult(
                state = state.copy(
                    isQuitting = true,
                    screen = Screen.JOIN,
                    connectionPhase = ConnectionPhase.Disconnected,
                    hasJoinedOnce = false,
                    participants = emptyList(),
                    chatMessages = emptyList(),
                    unreadChatCount = 0,
                    sharerName = null,
                    isLocalSharing = false,
                    isChatOpen = false,
                    chatDraft = "",
                    localMicEnabled = false,
                    localCamEnabled = false,
                    error = null,
                ),
                effects = listOf(MeetingEffect.DisconnectAndRelease),
            )
        }

        is MeetingAction.ClearError -> ReduceResult(state = state.copy(error = null))
    }
}
