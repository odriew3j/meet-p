package io.github.odriew3j.meetp

import io.github.odriew3j.meetp.domain.model.ConnectionPhase
import io.github.odriew3j.meetp.domain.model.MeetingAction
import io.github.odriew3j.meetp.domain.model.MeetingEffect
import io.github.odriew3j.meetp.domain.model.MeetingError
import io.github.odriew3j.meetp.domain.model.MeetingReducer
import io.github.odriew3j.meetp.domain.model.MeetingState
import io.github.odriew3j.meetp.domain.model.ProtocolErrorCode
import io.github.odriew3j.meetp.domain.model.Screen
import io.github.odriew3j.meetp.domain.util.ReconnectBackoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeetingReducerTest {

    private fun newReducer() = MeetingReducer(ReconnectBackoff(1_000L, 15_000L))

    @Test
    fun joinSuccessMovesToMeetingAndSendsInitialState() {
        val reducer = newReducer()
        val initial = MeetingState(
            serverUrl = "wss://meet.odview.ir",
            displayName = "ali",
            sessionToken = "tok123",
        )
        val joined = reducer.reduce(
            initial,
            MeetingAction.SocketJoined(
                room = "ABC123",
                members = listOf("ali", "sara"),
                states = mapOf("ali" to (true to true), "sara" to (false to true)),
                sharer = "sara",
            ),
        )

        assertEquals(Screen.MEETING, joined.state.screen)
        assertEquals("ABC123", joined.state.activeRoomCode)
        assertEquals(ConnectionPhase.Connected, joined.state.connectionPhase)
        assertEquals(2, joined.state.participants.size)
        assertEquals("sara", joined.state.sharerName)
        assertTrue(joined.effects.contains(MeetingEffect.ResetReconnectBackoff))
        assertTrue(joined.effects.any { it is MeetingEffect.SendStateDebounced })
    }

    @Test
    fun memberJoinedEchoForSelfDoesNotReSendStateButPeerDoes() {
        val reducer = newReducer()
        val base = reducer.reduce(
            MeetingState(displayName = "ali"),
            MeetingAction.SocketJoined("R1", listOf("ali"), emptyMap(), null),
        ).state

        val selfEcho = reducer.reduce(base, MeetingAction.SocketMemberJoined("ali"))
        assertTrue(selfEcho.effects.isEmpty())

        val peerJoined = reducer.reduce(base, MeetingAction.SocketMemberJoined("bob"))
        assertEquals(2, peerJoined.state.participants.size)
        assertTrue(peerJoined.effects.any { it is MeetingEffect.SendStateDebounced })
    }

    @Test
    fun rejectedFirstJoinDoesNotReconnect() {
        val reducer = newReducer()
        val connecting = reducer.reduce(
            MeetingState(),
            MeetingAction.ConnectRequested("wss://meet.odview.ir", "ali", "R1", "tok"),
        ).state

        val rejected = reducer.reduce(
            connecting,
            MeetingAction.SocketErrorReceived(ProtocolErrorCode.NAME_TAKEN, "Name taken"),
        )
        assertEquals(Screen.JOIN, rejected.state.screen)
        assertEquals(ConnectionPhase.Disconnected, rejected.state.connectionPhase)
        assertEquals(
            MeetingError.ServerError(ProtocolErrorCode.NAME_TAKEN, "Name taken"),
            rejected.state.error,
        )
        assertTrue(rejected.effects.contains(MeetingEffect.DisconnectAndRelease))

        val afterClose = reducer.reduce(rejected.state, MeetingAction.SocketDisconnected("closed"))
        assertFalse(afterClose.effects.any { it is MeetingEffect.ScheduleReconnect })
    }

    @Test
    fun disconnectAfterJoinSchedulesExponentialReconnect() {
        val reducer = newReducer()
        val joined = reducer.reduce(
            MeetingState(displayName = "ali"),
            MeetingAction.SocketJoined("R1", listOf("ali"), emptyMap(), null),
        ).state

        val firstDrop = reducer.reduce(joined, MeetingAction.SocketDisconnected("lost"))
        assertEquals(ConnectionPhase.Reconnecting(1, 1), firstDrop.state.connectionPhase)
        assertEquals(listOf(MeetingEffect.ScheduleReconnect(1, 1_000L)), firstDrop.effects)

        val secondDrop = reducer.reduce(firstDrop.state, MeetingAction.SocketDisconnected("lost"))
        assertEquals(ConnectionPhase.Reconnecting(2, 2), secondDrop.state.connectionPhase)
        assertEquals(listOf(MeetingEffect.ScheduleReconnect(2, 2_000L)), secondDrop.effects)
    }

    @Test
    fun shareBusyAndSharerLeftUpdateLock() {
        val reducer = newReducer()
        val joined = reducer.reduce(
            MeetingState(displayName = "ali"),
            MeetingAction.SocketJoined("R1", listOf("ali", "bob"), emptyMap(), "bob"),
        ).state

        val busy = reducer.reduce(
            joined,
            MeetingAction.SocketErrorReceived(ProtocolErrorCode.SHARE_BUSY, "bob is sharing"),
        )
        assertTrue(busy.effects.contains(MeetingEffect.StopLocalShare))

        val left = reducer.reduce(joined, MeetingAction.SocketMemberLeft("bob"))
        assertNull(left.state.sharerName)
        assertEquals(1, left.state.participants.size)
    }

    @Test
    fun chatTracksUnreadAndLocalModerationWorks() {
        val reducer = newReducer()
        val joined = reducer.reduce(
            MeetingState(displayName = "ali"),
            MeetingAction.SocketJoined("R1", listOf("ali", "bob"), emptyMap(), null),
        ).state

        val peerMsg = reducer.reduce(
            joined,
            MeetingAction.SocketChatReceived("bob", "hello", 1700000000.0),
        ).state
        assertEquals(1, peerMsg.unreadChatCount)

        val opened = reducer.reduce(peerMsg, MeetingAction.SetChatOpen(true)).state
        assertEquals(0, opened.unreadChatCount)

        val muted = reducer.reduce(opened, MeetingAction.ToggleLocalMute("bob")).state
        assertTrue(muted.participants.first { it.name == "bob" }.isLocallyMuted)

        val hidden = reducer.reduce(muted, MeetingAction.ToggleLocalHide("bob")).state
        assertEquals(1, hidden.hiddenParticipants.size)
        assertEquals(1, hidden.visibleParticipants.size)

        val restored = reducer.reduce(hidden, MeetingAction.ShowAllHidden).state
        assertEquals(0, restored.hiddenParticipants.size)
    }

    @Test
    fun leaveClearsRoomAndDisconnects() {
        val reducer = newReducer()
        val joined = reducer.reduce(
            MeetingState(displayName = "ali"),
            MeetingAction.SocketJoined("R1", listOf("ali", "bob"), emptyMap(), "bob"),
        ).state

        val left = reducer.reduce(joined, MeetingAction.LeaveRequested)
        assertEquals(Screen.JOIN, left.state.screen)
        assertTrue(left.state.participants.isEmpty())
        assertTrue(left.state.chatMessages.isEmpty())
        assertFalse(left.state.hasJoinedOnce)
        assertEquals(listOf(MeetingEffect.DisconnectAndRelease), left.effects)
    }
}
