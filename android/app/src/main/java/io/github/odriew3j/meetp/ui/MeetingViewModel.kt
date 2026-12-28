package io.github.odriew3j.meetp.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.odriew3j.meetp.BuildConfig
import io.github.odriew3j.meetp.data.network.NetworkMonitor
import io.github.odriew3j.meetp.domain.model.ConnectionPhase
import io.github.odriew3j.meetp.domain.model.MediaKind
import io.github.odriew3j.meetp.domain.model.MeetingAction
import io.github.odriew3j.meetp.domain.model.MeetingEffect
import io.github.odriew3j.meetp.domain.model.MeetingError
import io.github.odriew3j.meetp.domain.model.MeetingReducer
import io.github.odriew3j.meetp.domain.model.MeetingState
import io.github.odriew3j.meetp.domain.model.Screen
import io.github.odriew3j.meetp.domain.repository.MeetingTransport
import io.github.odriew3j.meetp.domain.repository.PreferencesRepository
import io.github.odriew3j.meetp.domain.repository.TransportEvent
import io.github.odriew3j.meetp.domain.util.ReconnectBackoff
import io.github.odriew3j.meetp.domain.util.RoomCodeValidator
import io.github.odriew3j.meetp.domain.util.ServerUrlValidation
import io.github.odriew3j.meetp.media.audio.AudioCaptureEngine
import io.github.odriew3j.meetp.media.audio.AudioConstants
import io.github.odriew3j.meetp.media.audio.AudioPlaybackEngine
import io.github.odriew3j.meetp.media.audio.AudioRoutingController
import io.github.odriew3j.meetp.media.video.CallServiceController
import io.github.odriew3j.meetp.media.video.CameraVideoEngine
import io.github.odriew3j.meetp.media.video.ScreenShareEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.security.SecureRandom
import javax.inject.Inject

/**
 * Single-activity ViewModel coordinating the pure [MeetingReducer], the WebSocket
 * [MeetingTransport], exponential backoff reconnects, OS network changes, and
 * debounced `state` updates (to respect the server's 10 text msgs / 5 s limit).
 */
@HiltViewModel
class MeetingViewModel @Inject constructor(
    private val transport: MeetingTransport,
    private val preferences: PreferencesRepository,
    private val networkMonitor: NetworkMonitor,
    private val audioCapture: AudioCaptureEngine,
    private val audioPlayback: AudioPlaybackEngine,
    private val audioRouting: AudioRoutingController,
    private val camera: CameraVideoEngine,
    private val screenShare: ScreenShareEngine,
    private val callService: CallServiceController,
) : ViewModel() {

    /** Latest video frame per participant, including the local preview. */
    private val _videoFrames = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val videoFrames: StateFlow<Map<String, Bitmap>> = _videoFrames.asStateFlow()

    private val backoff = ReconnectBackoff(initialDelayMs = 1_000L, maxDelayMs = 15_000L)
    private val reducer = MeetingReducer(backoff)
    private val random = SecureRandom()

    private val _state = MutableStateFlow(
        MeetingState(serverUrl = BuildConfig.DEFAULT_SERVER_URL),
    )
    val state: StateFlow<MeetingState> = _state.asStateFlow()

    private var reconnectJob: Job? = null
    private var stateDebounceJob: Job? = null

    @Volatile
    private var hasAudioFocus: Boolean = true

    init {
        loadSavedPrefs()
        observeTransport()
        observeMedia()
        observeVideo()
        observeNetworkChanges()
        observeAudioRoute()
    }

    private fun observeAudioRoute() {
        viewModelScope.launch {
            audioRouting.currentRoute.collect { route ->
                _state.update { it.copy(audioRoute = route) }
            }
        }
    }

    private fun loadSavedPrefs() {
        viewModelScope.launch {
            val saved = preferences.savedPrefs.first()
            _state.update { current ->
                if (current.screen == Screen.JOIN && current.connectionPhase == ConnectionPhase.Disconnected) {
                    current.copy(
                        serverUrl = saved.serverUrl,
                        displayName = current.displayName.ifBlank { saved.displayName },
                    )
                } else {
                    current
                }
            }
        }
    }

    private fun observeTransport() {
        viewModelScope.launch {
            transport.events.collect { event ->
                when (event) {
                    is TransportEvent.Open -> {
                        val s = _state.value
                        if (!s.isQuitting && s.displayName.isNotBlank() && s.sessionToken.isNotBlank()) {
                            transport.sendJoin(
                                name = s.displayName,
                                room = s.activeRoomCode,
                                token = s.sessionToken,
                            )
                        }
                    }

                    is TransportEvent.Joined -> {
                        dispatch(
                            MeetingAction.SocketJoined(
                                room = event.room,
                                members = event.members,
                                states = event.states,
                                sharer = event.sharer,
                            ),
                        )
                        startAudioSession()
                    }

                    is TransportEvent.MemberJoined -> dispatch(MeetingAction.SocketMemberJoined(event.name))
                    is TransportEvent.MemberLeft -> {
                        audioPlayback.removeSender(event.name)
                        _videoFrames.update { it - event.name }
                        dispatch(MeetingAction.SocketMemberLeft(event.name))
                    }
                    is TransportEvent.Chat -> dispatch(
                        MeetingAction.SocketChatReceived(
                            sender = event.sender,
                            text = event.text,
                            timestampSeconds = event.timestampSeconds,
                        ),
                    )

                    is TransportEvent.StateChanged -> dispatch(
                        MeetingAction.SocketStateChanged(event.name, event.mic, event.cam),
                    )

                    is TransportEvent.ShareChanged -> dispatch(MeetingAction.SocketShareChanged(event.name))
                    is TransportEvent.Error -> dispatch(MeetingAction.SocketErrorReceived(event.code, event.detail))
                    is TransportEvent.Closed -> {
                        endScreenCapture()
                        dispatch(MeetingAction.SocketDisconnected(event.reason))
                    }
                    is TransportEvent.Failure -> {
                        endScreenCapture()
                        dispatch(MeetingAction.SocketDisconnected(event.reason))
                    }
                }
            }
        }
    }

    private fun observeMedia() {
        viewModelScope.launch {
            transport.media.collect { frame ->
                if (frame.kind == MediaKind.AUDIO_PCM) {
                    // Media is not ordered with control events: ignore senders not in the room,
                    // so a late frame cannot recreate the track of someone who already left.
                    val sender = _state.value.participants.firstOrNull { it.name == frame.sender }
                    if (sender != null && !sender.isLocallyMuted) {
                        audioPlayback.enqueue(frame.sender, frame.payload)
                    }
                }
            }
        }
    }

    /** Separate collector so JPEG decoding never delays audio. */
    private fun observeVideo() {
        viewModelScope.launch {
            transport.media.collect { frame ->
                if (frame.kind != MediaKind.VIDEO_JPEG) return@collect
                val bitmap = withContext(Dispatchers.Default) {
                    BitmapFactory.decodeByteArray(frame.payload, 0, frame.payload.size)
                } ?: return@collect
                val present = _state.value.participants.any { it.name == frame.sender && !it.isSelf }
                if (present) _videoFrames.update { it + (frame.sender to bitmap) }
            }
        }
    }

    /** Frames are sent only after the server confirms that we are the sharer. */
    fun onScreenShareConsent(resultCode: Int, data: Intent) {
        screenShare.prepare(
            resultCode = resultCode,
            data = data,
            onFrame = { jpeg ->
                val s = _state.value
                if (s.isLocalSharing && s.connectionPhase == ConnectionPhase.Connected &&
                    transport.queueSizeBytes() <= AudioConstants.MAX_WS_QUEUE_BYTES
                ) {
                    transport.sendMedia(MediaKind.VIDEO_JPEG, jpeg)
                }
            },
            onStarted = {
                if (_state.value.connectionPhase == ConnectionPhase.Connected) {
                    transport.sendShareStart()
                } else {
                    onStopShare()
                }
            },
            onStopped = { onStopShare() },
        )
        updateCallService()
    }

    fun onStopShare() {
        transport.sendShareStop()
        endScreenCapture()
    }

    private fun endScreenCapture() {
        if (!screenShare.isActive) return
        screenShare.stop()
        updateCallService()
    }

    private fun updateCallService() {
        val s = _state.value
        callService.update(s.localMicEnabled, s.localCamEnabled, screenShare.isActive)
    }

    fun onEnableCamera() {
        if (!_state.value.localCamEnabled) dispatch(MeetingAction.ToggleCam)
        updateCallService()
        startCamera()
    }

    fun onDisableCamera() {
        camera.stop()
        if (_state.value.localCamEnabled) dispatch(MeetingAction.ToggleCam)
        updateCallService()
    }

    private fun startCamera() {
        camera.start(
            front = _state.value.isFrontCamera,
            onFrame = { jpeg, preview ->
                val s = _state.value
                if (s.localCamEnabled) {
                    _videoFrames.update { it + (s.displayName to preview) }
                    // Skip rather than queue when TCP is slow, so audio and video stay live.
                    if (s.connectionPhase == ConnectionPhase.Connected && !s.isLocalSharing &&
                        transport.queueSizeBytes() <= AudioConstants.MAX_WS_QUEUE_BYTES
                    ) {
                        transport.sendMedia(MediaKind.VIDEO_JPEG, jpeg)
                    }
                }
            },
            onError = { onDisableCamera() },
        )
    }

    private fun observeNetworkChanges() {
        viewModelScope.launch {
            networkMonitor.isOnline.collect { online ->
                val current = _state.value
                // If connectivity returns while waiting on a backoff timer, retry right away.
                if (online &&
                    current.hasJoinedOnce &&
                    !current.isQuitting &&
                    current.connectionPhase is ConnectionPhase.Reconnecting
                ) {
                    reconnectJob?.cancel()
                    transport.connect(current.serverUrl)
                }
            }
        }
    }

    fun onServerUrlChanged(value: String) {
        _state.update { it.copy(serverUrl = value, error = null) }
    }

    fun onDisplayNameChanged(value: String) {
        _state.update { it.copy(displayName = value.take(RoomCodeValidator.MAX_NAME_LENGTH), error = null) }
    }

    fun onRoomCodeChanged(value: String) {
        _state.update { it.copy(roomCodeInput = value.take(RoomCodeValidator.MAX_ROOM_LENGTH), error = null) }
    }

    fun onJoinClicked() {
        val current = _state.value
        if (current.connectionPhase == ConnectionPhase.Connecting) return

        val urlCheck = RoomCodeValidator.validateServerUrl(
            raw = current.serverUrl,
            allowCleartext = BuildConfig.DEBUG,
        )
        val validUrl = when (urlCheck) {
            is ServerUrlValidation.Valid -> urlCheck.normalizedUrl
            ServerUrlValidation.CleartextBlocked -> {
                _state.update { it.copy(error = MeetingError.CleartextNotAllowed) }
                return
            }
            ServerUrlValidation.Invalid -> {
                _state.update { it.copy(error = MeetingError.InvalidServerUrl) }
                return
            }
        }

        val validName = RoomCodeValidator.normalizeNameOrNull(current.displayName)
        if (validName == null) {
            _state.update { it.copy(error = MeetingError.EmptyName) }
            return
        }

        val validRoom = RoomCodeValidator.normalizeOrNull(current.roomCodeInput)
        if (validRoom == null) {
            _state.update { it.copy(error = MeetingError.InvalidRoomCode) }
            return
        }

        val token = current.sessionToken.ifBlank { generateSessionToken() }
        backoff.reset()
        reconnectJob?.cancel()

        viewModelScope.launch {
            preferences.saveJoinPrefs(validUrl, validName)
        }

        dispatch(
            MeetingAction.ConnectRequested(
                serverUrl = validUrl,
                displayName = validName,
                roomCode = validRoom,
                sessionToken = token,
            ),
        )
        transport.connect(validUrl)
    }

    fun onToggleMicOff() {
        if (_state.value.localMicEnabled) {
            audioCapture.stop()
            dispatch(MeetingAction.ToggleMic)
            updateCallService()
        }
    }

    fun onEnableMicAfterPermission() {
        if (_state.value.localMicEnabled) return
        val started = audioCapture.start(viewModelScope) { pcmChunk ->
            if (!hasAudioFocus || !_state.value.localMicEnabled) return@start
            if (_state.value.connectionPhase != ConnectionPhase.Connected) return@start
            // Backpressure: skip audio frame rather than building unbounded TCP queue latency.
            if (transport.queueSizeBytes() > AudioConstants.MAX_WS_QUEUE_BYTES) return@start
            transport.sendMedia(MediaKind.AUDIO_PCM, pcmChunk)
        }
        if (started) {
            dispatch(MeetingAction.ToggleMic)
            updateCallService()
        } else {
            _state.update { it.copy(error = MeetingError.MicUnavailable) }
        }
    }

    fun onMicPermissionDenied() {
        _state.update { it.copy(error = MeetingError.MicPermissionDenied) }
    }

    fun onCycleAudioRoute() {
        audioRouting.cycleRoute()
    }

    fun onSwitchCamera() {
        dispatch(MeetingAction.SwitchCamera)
        if (_state.value.localCamEnabled) startCamera()
    }

    fun onToggleLocalMute(name: String) {
        dispatch(MeetingAction.ToggleLocalMute(name))
        val muted = _state.value.participants.firstOrNull { it.name == name }?.isLocallyMuted ?: false
        audioPlayback.setLocallyMuted(name, muted)
    }
    fun onToggleLocalHide(name: String) = dispatch(MeetingAction.ToggleLocalHide(name))
    fun onShowAllHidden() = dispatch(MeetingAction.ShowAllHidden)
    fun onSetChatOpen(open: Boolean) = dispatch(MeetingAction.SetChatOpen(open))
    fun onChatDraftChanged(text: String) = dispatch(MeetingAction.UpdateChatDraft(text))
    fun onClearError() = dispatch(MeetingAction.ClearError)

    fun onSendChat() {
        val text = _state.value.chatDraft.trim()
        if (text.isEmpty() || text.length > RoomCodeValidator.MAX_CHAT_LENGTH) return
        if (transport.sendChat(text)) {
            _state.update { it.copy(chatDraft = "") }
        }
    }

    fun onLeaveClicked() {
        reconnectJob?.cancel()
        stateDebounceJob?.cancel()
        if (_state.value.connectionPhase == ConnectionPhase.Connected) {
            transport.sendLeave()
        }
        dispatch(MeetingAction.LeaveRequested)
    }

    private fun dispatch(action: MeetingAction) {
        val result = reducer.reduce(_state.value, action)
        _state.value = result.state
        result.effects.forEach(::executeEffect)
    }

    private fun executeEffect(effect: MeetingEffect) {
        when (effect) {
            MeetingEffect.SendJoin -> {
                val s = _state.value
                transport.sendJoin(s.displayName, s.activeRoomCode, s.sessionToken)
            }

            is MeetingEffect.SendStateDebounced -> {
                stateDebounceJob?.cancel()
                stateDebounceJob = viewModelScope.launch {
                    delay(STATE_DEBOUNCE_MS)
                    if (_state.value.connectionPhase == ConnectionPhase.Connected) {
                        transport.sendState(effect.mic, effect.cam)
                    }
                }
            }

            MeetingEffect.StopLocalShare -> {
                endScreenCapture()
            }

            is MeetingEffect.ScheduleReconnect -> {
                reconnectJob?.cancel()
                reconnectJob = viewModelScope.launch {
                    var remaining = effect.delayMs
                    while (remaining > 0L) {
                        val secs = ((remaining + 999L) / 1000L).toInt()
                        _state.update { current ->
                            if (current.connectionPhase is ConnectionPhase.Reconnecting) {
                                current.copy(
                                    connectionPhase = ConnectionPhase.Reconnecting(
                                        attempt = effect.attempt,
                                        nextRetrySeconds = secs,
                                    ),
                                )
                            } else {
                                current
                            }
                        }
                        val step = minOf(1_000L, remaining)
                        delay(step)
                        remaining -= step
                    }
                    val current = _state.value
                    if (!current.isQuitting && current.hasJoinedOnce) {
                        transport.connect(current.serverUrl)
                    }
                }
            }

            MeetingEffect.ResetReconnectBackoff -> {
                reconnectJob?.cancel()
                backoff.reset()
            }

            MeetingEffect.DisconnectAndRelease -> {
                reconnectJob?.cancel()
                stateDebounceJob?.cancel()
                releaseAudioSession()
                transport.disconnect(graceful = true)
            }
        }
    }

    private fun startAudioSession() {
        audioPlayback.start(viewModelScope)
        audioRouting.activate { focused ->
            hasAudioFocus = focused
            audioPlayback.setPaused(!focused)
        }
    }

    private fun releaseAudioSession() {
        audioCapture.stop()
        audioPlayback.releaseAll()
        audioRouting.release()
        camera.stop()
        screenShare.stop()
        callService.update(mic = false, camera = false, projection = false)
        _videoFrames.value = emptyMap()
    }

    private fun generateSessionToken(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    override fun onCleared() {
        reconnectJob?.cancel()
        stateDebounceJob?.cancel()
        releaseAudioSession()
        transport.disconnect(graceful = false)
        super.onCleared()
    }

    private companion object {
        /** Prevents rapid mic/cam taps from tripping the server's 10 text messages / 5 s cap. */
        const val STATE_DEBOUNCE_MS = 180L
    }
}
