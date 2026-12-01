package net.afanasev.otonfm.player.fsm

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import net.afanasev.otonfm.player.data.StreamRoute
import net.afanasev.otonfm.player.data.StreamRoute.DIRECT
import net.afanasev.otonfm.player.data.StreamRoute.RELAY
import net.afanasev.otonfm.player.fsm.PlayerEffect.CancelConnectTimeout
import net.afanasev.otonfm.player.fsm.PlayerEffect.CancelRetry
import net.afanasev.otonfm.player.fsm.PlayerEffect.FetchArtwork
import net.afanasev.otonfm.player.fsm.PlayerEffect.FetchNextTrack
import net.afanasev.otonfm.player.fsm.PlayerEffect.RememberRoute
import net.afanasev.otonfm.player.fsm.PlayerEffect.ScheduleRetry
import net.afanasev.otonfm.player.fsm.PlayerEffect.StartConnectTimeout
import net.afanasev.otonfm.player.fsm.PlayerEffect.StartPlayback
import net.afanasev.otonfm.player.fsm.PlayerEffect.StopForRetry
import net.afanasev.otonfm.player.fsm.PlayerEffect.TrackAnalytics
import net.afanasev.otonfm.player.fsm.PlayerEvent.ConnectTimedOut
import net.afanasev.otonfm.player.fsm.PlayerEvent.NetworkChanged
import net.afanasev.otonfm.player.fsm.PlayerEvent.PlayPauseClicked
import net.afanasev.otonfm.player.fsm.PlayerEvent.PlayerChanged
import net.afanasev.otonfm.player.fsm.PlayerEvent.RetryDue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val DIRECT_URL = "https://radio.example.com/listen"
private const val RELAY_URL = "https://relay.example.com/listen"

/** Switching between radio.co and the relay, with the default timings. */
class RelayFallbackTest {

    private val policy = PlayerPolicy(streamUrl = DIRECT_URL, relayStreamUrl = RELAY_URL)
    private val remembered = policy.copy(rememberedRoute = RELAY)
    private val off = policy.copy(relayStreamUrl = null)

    private val playing = PlayerSnapshot(playWhenReady = true, playbackState = Player.STATE_READY, isPlaying = true)
    private val stalled = playing.copy(playbackState = Player.STATE_BUFFERING, isPlaying = false)
    private val ended = stalled.copy(playbackState = Player.STATE_ENDED)

    private fun failed(code: Int) =
        PlayerChanged(stalled.copy(playbackState = Player.STATE_IDLE, error = PlaybackException("boom", null, code)))

    private val networkError = failed(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)

    private fun on(playback: Playback, route: StreamRoute) =
        PlayerState(playback, NowPlaying(title = "Song A"), route)

    private val startDirect = listOf(StartPlayback(DIRECT_URL), StartConnectTimeout(10_000))
    private val startRelay = listOf(StartPlayback(RELAY_URL), StartConnectTimeout(15_000))

    // --- Starting ---------------------------------------------------------------------------

    @Test
    fun `play starts on radio_co, or on the remembered relay`() {
        val direct = reduce(on(Playback.Idle, RELAY), PlayPauseClicked, policy)
        assertEquals(on(Playback.Connecting, DIRECT), direct.state)
        assertTrue(direct.effects.containsAll(startDirect))

        val relay = reduce(on(Playback.Idle, DIRECT), PlayPauseClicked, remembered)
        assertEquals(on(Playback.Connecting, RELAY), relay.state)
        assertTrue(relay.effects.containsAll(startRelay))
    }

    @Test
    fun `a remembered relay that was turned off isn't used`() {
        val next = reduce(on(Playback.Idle, RELAY), PlayPauseClicked, remembered.copy(relayStreamUrl = null))
        assertEquals(DIRECT, next.state.route)
        assertEquals(StartPlayback(DIRECT_URL), next.effects.first())
    }

    // --- Switching --------------------------------------------------------------------------

    @Test
    fun `no audio on radio_co moves to the relay at once`() {
        for (event in listOf(ConnectTimedOut, networkError)) {
            assertEquals(
                Next(on(Playback.Reconnecting(1), RELAY), startRelay),
                reduce(on(Playback.Connecting, DIRECT), event, policy),
            )
        }
    }

    @Test
    fun `no audio on the relay goes back to radio_co after a pause`() {
        val next = reduce(on(Playback.Reconnecting(1), RELAY), ConnectTimedOut, policy)
        assertEquals(
            Next(on(Playback.Reconnecting(2), DIRECT), listOf(StopForRetry, CancelConnectTimeout, ScheduleRetry(2, 2_000))),
            next,
        )
        assertEquals(startDirect, reduce(next.state, RetryDue(2), policy).effects)
    }

    @Test
    fun `an answer that isn't the stream moves to the other route`() {
        for (code in listOf(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        )) {
            assertEquals(RELAY, reduce(on(Playback.Connecting, DIRECT), failed(code), policy).state.route)
        }
        // A device problem is the same on both.
        val decoder = reduce(on(Playback.Connecting, DIRECT), failed(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED), policy)
        assertEquals(Playback.Error(ErrorReason.SOURCE), decoder.state.playback)
    }

    @Test
    fun `audio lost mid-stream moves to the other route`() {
        val buffering = reduce(on(Playback.Playing, DIRECT), PlayerChanged(stalled), policy)
        assertEquals(Next(on(Playback.Buffering, DIRECT), listOf(StartConnectTimeout(10_000))), buffering)
        assertEquals(on(Playback.Reconnecting(1), RELAY), reduce(buffering.state, ConnectTimedOut, policy).state)

        assertEquals(on(Playback.Reconnecting(1), RELAY), reduce(on(Playback.Playing, DIRECT), PlayerChanged(ended), policy).state)
    }

    @Test
    fun `audio that comes back, or is stopped, ends the stall timeout`() {
        val stall = on(Playback.Buffering, RELAY)
        for (snapshot in listOf(
            playing,
            playing.copy(playWhenReady = false, isPlaying = false),
            playing.copy(isPlaying = false), // held back by a call
        )) {
            assertTrue(CancelConnectTimeout in reduce(stall, PlayerChanged(snapshot), policy).effects)
        }
    }

    /** Fails every attempt; returns the route and the pause before each, and how it ended. */
    private fun failEverything(policy: PlayerPolicy): Triple<List<Pair<Any, Long>>, Long, Playback> {
        var state = reduce(on(Playback.Idle, DIRECT), PlayPauseClicked, policy).state
        val tried = mutableListOf<Pair<Any, Long>>(state.route to 0L)
        var total = policy.timeoutMs(state.route)
        while (state.playback.isActive) {
            val next = reduce(state, ConnectTimedOut, policy)
            state = next.state
            if (!state.playback.isActive) break
            val pause = next.effects.filterIsInstance<ScheduleRetry>().singleOrNull()?.delayMs ?: 0L
            tried += state.route to pause
            total += pause + policy.timeoutMs(state.route)
        }
        return Triple(tried, total, state.playback)
    }

    @Test
    fun `five rounds without audio end in an error after about two and a half minutes`() {
        val (tried, total, playback) = failEverything(policy)
        assertEquals(
            listOf(0L, 2_000L, 4_000L, 8_000L, 16_000L).flatMap { listOf<Pair<Any, Long>>(DIRECT to it, RELAY to 0L) },
            tried,
        )
        assertEquals(155_000L, total)
        assertEquals(Playback.Error(ErrorReason.NETWORK), playback)
    }

    @Test
    fun `starting from the remembered relay tries as many times, with the same pauses`() {
        val (tried, _, playback) = failEverything(remembered)
        assertEquals(10, tried.size)
        assertEquals(RELAY, tried.first().first)
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 16_000L), tried.filter { it.first == DIRECT }.map { it.second })
        assertEquals(Playback.Error(ErrorReason.NETWORK), playback)
    }

    @Test
    fun `a relay turned off while in use goes back to radio_co`() {
        val next = reduce(on(Playback.Playing, RELAY), networkError, off)
        assertEquals(on(Playback.Reconnecting(1), DIRECT), next.state)
    }

    @Test
    fun `without a relay, a stall isn't timed and other errors aren't retried`() {
        assertEquals(Next(on(Playback.Buffering, DIRECT)), reduce(on(Playback.Playing, DIRECT), PlayerChanged(stalled), off))
        val next = reduce(on(Playback.Connecting, DIRECT), failed(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED), off)
        assertEquals(Playback.Error(ErrorReason.SOURCE), next.state.playback)
        assertEquals(15_000L, off.timeoutMs(DIRECT))
    }

    // --- Remembering ------------------------------------------------------------------------

    @Test
    fun `the relay is remembered once it plays after radio_co failed, and track data is fetched through it`() {
        val effects = reduce(on(Playback.Reconnecting(1), RELAY), PlayerChanged(playing), policy).effects
        assertEquals(
            listOf(
                CancelConnectTimeout,
                CancelRetry,
                TrackAnalytics(AnalyticsEvent.ListenStarted(RELAY)),
                RememberRoute(RELAY),
                FetchArtwork("Song A", RELAY),
                FetchNextTrack("Song A", RELAY),
            ),
            effects,
        )
    }

    @Test
    fun `starting from the remembered relay doesn't extend the memory`() {
        for (from in listOf(Playback.Connecting, Playback.Buffering)) {
            val effects = reduce(on(from, RELAY), PlayerChanged(playing), remembered).effects
            assertFalse(effects.any { it is RememberRoute })
        }
    }

    @Test
    fun `radio_co playing forgets the relay`() {
        val effects = reduce(on(Playback.Connecting, DIRECT), PlayerChanged(playing), policy).effects
        assertTrue(RememberRoute(DIRECT) in effects)
    }

    @Test
    fun `new titles are fetched through the route in use`() {
        val next = reduce(on(Playback.Playing, RELAY), PlayerEvent.MetadataChanged(TrackMetadata("Song B")), policy)
        assertEquals(listOf(FetchArtwork("Song B", RELAY), FetchNextTrack("Song B", RELAY)), next.effects)
    }

    // --- Network changes --------------------------------------------------------------------

    @Test
    fun `a network change starts a pending connection over`() {
        val expected = mapOf(
            Playback.Connecting to Playback.Connecting,
            Playback.Buffering to Playback.Reconnecting(0),
            Playback.Reconnecting(4) to Playback.Reconnecting(0),
        )
        for ((from, to) in expected) {
            val next = reduce(on(from, RELAY), NetworkChanged, policy)
            assertEquals(Next(on(to, DIRECT), listOf(CancelRetry) + startDirect), next)
        }
        // Still falls back if radio.co doesn't play on the new network either.
        val restarted = on(Playback.Reconnecting(0), DIRECT)
        assertEquals(on(Playback.Reconnecting(1), RELAY), reduce(restarted, ConnectTimedOut, policy).state)
    }

    @Test
    fun `a network change leaves everything else alone`() {
        for (from in listOf(Playback.Idle, Playback.Playing, Playback.Error(ErrorReason.NETWORK))) {
            assertEquals(Next(on(from, RELAY)), reduce(on(from, RELAY), NetworkChanged, policy))
        }
        assertEquals(Next(on(Playback.Buffering, DIRECT)), reduce(on(Playback.Buffering, DIRECT), NetworkChanged, off))
    }

    // --- Started from outside ---------------------------------------------------------------

    @Test
    fun `a start from outside uses the route of the item being played`() {
        val relayItem = PlayerChanged(stalled.copy(streamUrl = RELAY_URL))
        assertEquals(
            Next(on(Playback.Buffering, RELAY), listOf(StartConnectTimeout(15_000))),
            reduce(on(Playback.Idle, DIRECT), relayItem, policy),
        )
        val directItem = PlayerChanged(playing.copy(streamUrl = DIRECT_URL))
        assertEquals(on(Playback.Playing, DIRECT), reduce(on(Playback.Idle, RELAY), directItem, policy).state)
    }
}
