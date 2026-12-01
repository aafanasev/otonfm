package net.afanasev.otonfm.player.fsm

import net.afanasev.otonfm.player.data.StreamRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class ListenSessionTrackerTest {

    private var clock = 0L
    private val sessions = mutableListOf<ListenSession>()
    private val tracker = ListenSessionTracker(now = { clock }, report = { sessions += it })

    @Test
    fun `reports a session from the first audio to the stop`() {
        tracker.onCommand(ControlSource.IN_APP)
        clock = 2_000
        tracker.onStarted(StreamRoute.DIRECT)
        clock = 600_000
        tracker.onCommand(ControlSource.IN_APP)
        tracker.onEnded(ListenEnd.Stopped)

        assertEquals(
            listOf(ListenSession(598_000, ControlSource.IN_APP, ListenEnd.Stopped, ControlSource.IN_APP, StreamRoute.DIRECT)),
            sessions,
        )
    }

    @Test
    fun `buffering and reconnects stay in one session`() {
        tracker.onStarted(StreamRoute.DIRECT)
        clock = 10_000
        tracker.onStarted(StreamRoute.DIRECT) // back from buffering
        clock = 20_000
        tracker.onEnded(ListenEnd.Failed(ErrorReason.NETWORK))

        assertEquals(listOf(ListenSession(20_000, null, ListenEnd.Failed(ErrorReason.NETWORK), null, StreamRoute.DIRECT)), sessions)
    }

    @Test
    fun `a session reports the last route that played`() {
        tracker.onStarted(StreamRoute.DIRECT)
        tracker.onStarted(StreamRoute.RELAY)
        tracker.onEnded(ListenEnd.Stopped)

        assertEquals("relay", sessions.single().routeValue)
    }

    @Test
    fun `an end without audio reports nothing`() {
        tracker.onCommand(ControlSource.IN_APP)
        tracker.onEnded(ListenEnd.Stopped) // cancelled while connecting

        assertEquals(emptyList<ListenSession>(), sessions)
    }

    @Test
    fun `a start and a stop are credited to Android Auto`() {
        tracker.onCommand(ControlSource.ANDROID_AUTO)
        clock = 1_000
        tracker.onStarted(StreamRoute.DIRECT)
        clock = 60_000
        tracker.onCommand(ControlSource.ANDROID_AUTO)
        tracker.onEnded(ListenEnd.Stopped)

        val session = sessions.single()
        assertEquals("android_auto", session.startSourceValue)
        assertEquals("stop", session.endReasonValue)
        assertEquals("android_auto", session.endSourceValue)
    }

    @Test
    fun `a stop long after the last command is put down to the system`() {
        tracker.onCommand(ControlSource.MEDIA_CONTROLS)
        tracker.onStarted(StreamRoute.DIRECT)
        clock = 3_000
        tracker.onCommand(ControlSource.MEDIA_CONTROLS) // e.g. a play while already playing
        clock = 120_000
        tracker.onEnded(ListenEnd.Stopped) // e.g. headphones unplugged

        assertEquals("media_controls", sessions.single().startSourceValue)
        assertEquals("system", sessions.single().endSourceValue)
    }

    @Test
    fun `the command that started a session isn't reused for its stop`() {
        tracker.onCommand(ControlSource.ANDROID_AUTO)
        tracker.onStarted(StreamRoute.DIRECT)
        clock = 1_000
        tracker.onEnded(ListenEnd.Stopped)

        assertEquals("system", sessions.single().endSourceValue)
    }

    @Test
    fun `a start with no recent command is unknown`() {
        tracker.onCommand(ControlSource.IN_APP)
        clock = 61_000
        tracker.onStarted(StreamRoute.DIRECT)
        tracker.onEnded(ListenEnd.ServiceDestroyed)

        val session = sessions.single()
        assertEquals("unknown", session.startSourceValue)
        assertEquals("service_destroyed", session.endReasonValue)
        assertEquals(null, session.endSourceValue)
    }
}
