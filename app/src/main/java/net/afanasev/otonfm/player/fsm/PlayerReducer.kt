package net.afanasev.otonfm.player.fsm

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import net.afanasev.otonfm.player.data.StreamRoute
import net.afanasev.otonfm.player.fsm.AnalyticsEvent.PlayButtonClick
import net.afanasev.otonfm.player.fsm.AnalyticsEvent.PlaybackError
import net.afanasev.otonfm.player.fsm.PlayerEffect.CancelConnectTimeout
import net.afanasev.otonfm.player.fsm.PlayerEffect.CancelRetry
import net.afanasev.otonfm.player.fsm.PlayerEffect.FetchArtwork
import net.afanasev.otonfm.player.fsm.PlayerEffect.FetchNextTrack
import net.afanasev.otonfm.player.fsm.PlayerEffect.RememberRoute
import net.afanasev.otonfm.player.fsm.PlayerEffect.ScheduleRetry
import net.afanasev.otonfm.player.fsm.PlayerEffect.StartConnectTimeout
import net.afanasev.otonfm.player.fsm.PlayerEffect.StartPlayback
import net.afanasev.otonfm.player.fsm.PlayerEffect.StopForRetry
import net.afanasev.otonfm.player.fsm.PlayerEffect.StopPlayback
import net.afanasev.otonfm.player.fsm.PlayerEffect.TrackAnalytics

/** Tuning for [reduce]. Internal on purpose: no host app has needed to change these yet. */
internal data class PlayerPolicy(
    val streamUrl: String,
    /** Null while the relay is turned off: only radio.co is tried then. */
    val relayStreamUrl: String? = null,
    val rememberedRoute: StreamRoute = StreamRoute.DIRECT,
    /** Long enough for the relay, which connects to radio.co only once someone listens. */
    val connectTimeoutMs: Long = 15_000,
    /** Shorter, as the relay is waiting. */
    val directTimeoutMs: Long = 10_000,
    val maxReconnectAttempts: Int = 5,
    val retryBaseDelayMs: Long = 2_000,
    val retryMaxDelayMs: Long = 30_000,
    /** With a relay: how many times both routes are tried before giving up. */
    val maxRelayRounds: Int = 5,
) {
    val hasRelay: Boolean get() = relayStreamUrl != null
    val startRoute: StreamRoute get() = if (hasRelay) rememberedRoute else StreamRoute.DIRECT
    val startUrl: String get() = url(startRoute)

    /** The attempts after the first one. */
    val maxAttempts: Int get() = if (hasRelay) maxRelayRounds * 2 - 1 else maxReconnectAttempts

    fun url(route: StreamRoute): String = when (route) {
        StreamRoute.DIRECT -> streamUrl
        StreamRoute.RELAY -> relayStreamUrl ?: streamUrl
    }

    fun routeOf(url: String): StreamRoute =
        if (url == relayStreamUrl) StreamRoute.RELAY else StreamRoute.DIRECT

    fun timeoutMs(route: StreamRoute): Long =
        if (hasRelay && route == StreamRoute.DIRECT) directTimeoutMs else connectTimeoutMs

    /** The routes alternate, so a failure always leads to the other one. */
    fun routeAfter(failed: StreamRoute): StreamRoute =
        if (hasRelay && failed == StreamRoute.DIRECT) StreamRoute.RELAY else StreamRoute.DIRECT

    /** The relay is tried at once; going back to radio.co waits longer with each round. */
    fun delayAfterMs(failed: StreamRoute, attempt: Int): Long = when {
        !hasRelay -> retryDelayMs(attempt)
        failed == StreamRoute.DIRECT -> 0
        else -> retryDelayMs(((attempt + 1) / 2).coerceAtMost(maxRelayRounds - 1))
    }

    /** Exponential backoff: base, 2×base, 4×base, … capped at [retryMaxDelayMs]. */
    fun retryDelayMs(attempt: Int): Long =
        (retryBaseDelayMs shl (attempt - 1).coerceIn(0, 20)).coerceAtMost(retryMaxDelayMs)
}

internal data class Next(
    val state: PlayerState,
    val effects: List<PlayerEffect> = emptyList(),
)

/** Pure transition function: no I/O, no clocks, no Android calls. */
internal fun reduce(state: PlayerState, event: PlayerEvent, policy: PlayerPolicy): Next =
    withPlayingEffects(state.playback, withListenAnalytics(state.playback, event, transition(state, event, policy)), policy)

/**
 * Adds the listening-session effects: [AnalyticsEvent.ListenStarted] on entering Playing, and
 * [AnalyticsEvent.ListenEnded] on leaving the active states. They follow from the change of
 * state alone, so every transition gets them without each one having to remember.
 */
private fun withListenAnalytics(before: Playback, event: PlayerEvent, next: Next): Next {
    val after = next.state.playback
    val listen = when {
        after == Playback.Playing && before != Playback.Playing -> AnalyticsEvent.ListenStarted(next.state.route)
        before.isActive && !after.isActive -> AnalyticsEvent.ListenEnded(
            when {
                event == PlayerEvent.ServiceDestroyed -> ListenEnd.ServiceDestroyed
                after is Playback.Error -> ListenEnd.Failed(after.reason)
                else -> ListenEnd.Stopped
            }
        )
        else -> return next
    }
    return next.copy(effects = next.effects + TrackAnalytics(listen))
}

/**
 * Adds what entering Playing means for the relay. It's remembered only after radio.co failed
 * (Reconnecting), so starting from the remembered relay doesn't extend the memory forever and
 * radio.co is tried again once it expires. The track data that failed along with radio.co is
 * fetched again through the relay.
 */
private fun withPlayingEffects(before: Playback, next: Next, policy: PlayerPolicy): Next {
    if (!policy.hasRelay || before == Playback.Playing || next.state.playback != Playback.Playing) return next
    val effects = when (next.state.route) {
        StreamRoute.DIRECT -> listOf(RememberRoute(StreamRoute.DIRECT))
        StreamRoute.RELAY -> {
            if (before !is Playback.Reconnecting) return next
            val title = next.state.nowPlaying.title
            val fetches = if (title.isEmpty()) emptyList() else fetchTrack(title, StreamRoute.RELAY)
            listOf(RememberRoute(StreamRoute.RELAY)) + fetches
        }
    }
    return next.copy(effects = next.effects + effects)
}

private fun fetchTrack(title: String, route: StreamRoute): List<PlayerEffect> =
    listOf(FetchArtwork(title, route), FetchNextTrack(title, route))

private fun start(route: StreamRoute, policy: PlayerPolicy): List<PlayerEffect> =
    listOf(StartPlayback(policy.url(route)), StartConnectTimeout(policy.timeoutMs(route)))

private fun transition(state: PlayerState, event: PlayerEvent, policy: PlayerPolicy): Next =
    when (event) {
        PlayerEvent.PlayPauseClicked -> onPlayPause(state, policy)

        // Credited to OTHER: the request comes from an assistant, not the play button.
        PlayerEvent.PlayRequested -> when (state.playback) {
            Playback.Idle, is Playback.Error -> Next(
                state.copy(playback = Playback.Connecting, route = policy.startRoute),
                start(policy.startRoute, policy) + TrackAnalytics(AnalyticsEvent.Command(ControlSource.OTHER)),
            )

            else -> Next(state)
        }

        is PlayerEvent.ControllerCommand -> Next(state, listOf(TrackAnalytics(AnalyticsEvent.Command(event.source))))

        is PlayerEvent.ControllerFailed -> {
            val analytics = TrackAnalytics(PlaybackError(ErrorReason.CONTROLLER, event.cause))
            when (state.playback) {
                // The service can't start, so the queued StartPlayback would never run: replace
                // it with a stop, so a service started later (e.g. by Android Auto) doesn't play.
                Playback.Connecting, is Playback.Reconnecting -> Next(
                    state.copy(playback = Playback.Error(ErrorReason.CONTROLLER)),
                    listOf(StopPlayback, CancelConnectTimeout, CancelRetry, analytics),
                )

                else -> Next(state, listOf(analytics))
            }
        }

        // The player went with the service; the next play starts a new one.
        PlayerEvent.ServiceDestroyed -> Next(
            state.copy(playback = Playback.Idle),
            listOf(CancelConnectTimeout, CancelRetry),
        )

        is PlayerEvent.PlayerChanged -> onPlayerChanged(state, event.snapshot, policy)

        is PlayerEvent.MetadataChanged -> {
            val (nowPlaying, effects) = applyMetadata(state, event.metadata)
            Next(state.copy(nowPlaying = nowPlaying), effects)
        }

        PlayerEvent.NetworkChanged -> onNetworkChanged(state, policy)

        is PlayerEvent.NextTrackLoaded ->
            if (event.forTitle == state.nowPlaying.title) {
                Next(state.copy(nowPlaying = state.nowPlaying.copy(nextTrackTitle = event.nextTitle.orEmpty())))
            } else {
                Next(state) // stale: the track changed while fetching
            }

        is PlayerEvent.ArtworkLoaded ->
            if (event.forTitle == state.nowPlaying.title) {
                Next(state.copy(nowPlaying = state.nowPlaying.copy(artworkUri = event.artworkUri)))
            } else {
                Next(state) // stale: the track changed while fetching
            }

        PlayerEvent.ConnectTimedOut -> when (val p = state.playback) {
            Playback.Connecting -> reconnectOrFail(state, 0, cause = null, stop = true, policy)
            // Started only with a relay, which may have been turned off since.
            Playback.Buffering ->
                if (policy.hasRelay) reconnectOrFail(state, 0, cause = null, stop = true, policy) else Next(state)
            is Playback.Reconnecting -> reconnectOrFail(state, p.attempt, cause = null, stop = true, policy)
            else -> Next(state)
        }

        is PlayerEvent.RetryDue -> {
            val p = state.playback
            if (p is Playback.Reconnecting && p.attempt == event.attempt) {
                Next(state, start(state.route, policy))
            } else {
                Next(state) // stale: cancelled or superseded
            }
        }
    }

private fun onPlayPause(state: PlayerState, policy: PlayerPolicy): Next {
    val click = TrackAnalytics(PlayButtonClick(state.playback))
    return when (state.playback) {
        // Starts from Error too (that's the retry).
        Playback.Idle, is Playback.Error -> Next(
            state.copy(playback = Playback.Connecting, route = policy.startRoute),
            start(policy.startRoute, policy) + click,
        )

        Playback.Connecting, Playback.Buffering, is Playback.Reconnecting -> Next(
            state.copy(playback = Playback.Idle),
            listOf(StopPlayback, CancelConnectTimeout, CancelRetry, click),
        )

        Playback.Playing -> Next(state.copy(playback = Playback.Idle), listOf(StopPlayback, click))
    }
}

/**
 * A relay remembered on the previous network no longer counts, and a connection still being made
 * was made on that network, so it starts over. Otherwise a listener switching from Wi-Fi to mobile
 * would end up on the relay. Audio that still plays is left alone.
 */
private fun onNetworkChanged(state: PlayerState, policy: PlayerPolicy): Next {
    if (!policy.hasRelay) return Next(state)
    val playback = when (state.playback) {
        Playback.Connecting -> Playback.Connecting
        Playback.Buffering, is Playback.Reconnecting -> Playback.Reconnecting(0)
        Playback.Idle, Playback.Playing, is Playback.Error -> return Next(state)
    }
    return Next(
        state.copy(playback = playback, route = policy.startRoute),
        listOf(CancelRetry) + start(policy.startRoute, policy),
    )
}

private fun onPlayerChanged(state: PlayerState, s: PlayerSnapshot, policy: PlayerPolicy): Next {
    val p = state.playback
    if (s.error != null) {
        return if (p.isActive) onError(state, s.error, policy) else Next(state)
    }

    fun to(playback: Playback, vararg effects: PlayerEffect) =
        Next(state.copy(playback = playback), effects.toList())

    // A stall is timed only when there's another route to try; otherwise the player keeps trying.
    fun buffering(route: StreamRoute): Next = Next(
        state.copy(playback = Playback.Buffering, route = route),
        if (policy.hasRelay) listOf(StartConnectTimeout(policy.timeoutMs(route))) else emptyList(),
    )
    val stallEnded = if (policy.hasRelay) arrayOf<PlayerEffect>(CancelConnectTimeout) else emptyArray()

    val stoppedFromOutside = !s.playWhenReady || s.playbackState == Player.STATE_IDLE
    val pausedFromOutside = { to(Playback.Idle, CancelConnectTimeout, CancelRetry) }
    return when (p) {
        // Started from outside: notification, Bluetooth, Android Auto, possibly with no UI alive.
        // The player may have resumed an item from either route.
        Playback.Idle, is Playback.Error -> {
            val route = s.streamUrl?.let(policy::routeOf) ?: state.route
            when {
                s.isPlaying -> Next(state.copy(playback = Playback.Playing, route = route))
                s.playWhenReady && s.playbackState == Player.STATE_BUFFERING -> buffering(route)
                else -> Next(state)
            }
        }

        // Our own start runs stop, setMediaItem, play, prepare (see StartPlayback), so
        // playWhenReady is false only while the player is still idle. Anything else with
        // playWhenReady false is a pause from outside.
        Playback.Connecting -> when {
            s.isPlaying -> to(Playback.Playing, CancelConnectTimeout, CancelRetry)
            !s.playWhenReady && s.playbackState != Player.STATE_IDLE -> pausedFromOutside()
            else -> Next(state)
        }

        // playWhenReady stays true while reconnecting (StopForRetry keeps it), so false means
        // a pause from outside, which must also cancel the pending retry.
        is Playback.Reconnecting -> when {
            s.isPlaying -> to(Playback.Playing, CancelConnectTimeout, CancelRetry)
            !s.playWhenReady -> pausedFromOutside()
            else -> Next(state)
        }

        Playback.Playing -> when {
            s.isPlaying -> Next(state)
            stoppedFromOutside -> to(Playback.Idle)
            // A live stream "ends" when the server drops the connection.
            s.playbackState == Player.STATE_ENDED -> reconnectOrFail(state, 0, null, stop = false, policy)
            s.playbackState == Player.STATE_BUFFERING -> buffering(state.route)
            else -> Next(state) // e.g. suppressed by a transient audio-focus loss
        }

        Playback.Buffering -> when {
            s.isPlaying -> to(Playback.Playing, *stallEnded)
            stoppedFromOutside -> to(Playback.Idle, *stallEnded)
            s.playbackState == Player.STATE_ENDED -> reconnectOrFail(state, 0, null, stop = false, policy)
            // Loaded but held back, e.g. by a call: not a stall, so no reason to change route.
            s.playbackState == Player.STATE_READY -> Next(state, stallEnded.toList())
            else -> Next(state)
        }
    }
}

private fun onError(state: PlayerState, error: PlaybackException, policy: PlayerPolicy): Next {
    val reason = error.toErrorReason()
    // With a relay, the other route may also help when a network answers with something else than
    // the stream, such as a block page.
    val unreadableStream = policy.hasRelay && error.errorCode in 2000..3999
    if (reason == ErrorReason.NETWORK || unreadableStream) {
        val attempt = (state.playback as? Playback.Reconnecting)?.attempt ?: 0
        return reconnectOrFail(state, attempt, error, stop = false, policy)
    }
    return Next(
        state.copy(playback = Playback.Error(reason)),
        listOf(CancelConnectTimeout, CancelRetry, TrackAnalytics(PlaybackError(reason, error))),
    )
}

/**
 * Moves to the other route, if there is one, or retries the same one.
 *
 * [attempt] is the number of reconnects already made; 0 when the failure hit a healthy stream.
 */
private fun reconnectOrFail(
    state: PlayerState,
    attempt: Int,
    cause: Throwable?,
    stop: Boolean,
    policy: PlayerPolicy,
): Next {
    if (attempt >= policy.maxAttempts) {
        val reason = (cause as? PlaybackException)?.toErrorReason() ?: ErrorReason.NETWORK
        return Next(
            state.copy(playback = Playback.Error(reason)),
            (if (stop) listOf(StopPlayback) else emptyList()) + listOf(
                CancelConnectTimeout,
                CancelRetry,
                TrackAnalytics(PlaybackError(reason, cause)),
            ),
        )
    }
    val next = attempt + 1
    val route = policy.routeAfter(failed = state.route)
    val delayMs = policy.delayAfterMs(failed = state.route, attempt = next)
    val reconnecting = state.copy(playback = Playback.Reconnecting(next), route = route)
    // StartPlayback stops the player itself, and the new timeout replaces the old one.
    if (delayMs == 0L) return Next(reconnecting, start(route, policy))
    return Next(
        reconnecting,
        (if (stop) listOf(StopForRetry) else emptyList()) + listOf(
            CancelConnectTimeout,
            ScheduleRetry(next, delayMs),
        ),
    )
}

/**
 * A missing title keeps the current now-playing info: the player clears its metadata on
 * stop/re-prepare, and the screen shouldn't go blank in between. A new title resets the
 * next-track line and fetches both it and the artwork; the previous artwork stays until the new
 * one arrives, so the screen doesn't flash the default in between.
 */
private fun applyMetadata(state: PlayerState, metadata: TrackMetadata): Pair<NowPlaying, List<PlayerEffect>> {
    val current = state.nowPlaying
    val title = metadata.title?.takeIf { it.isNotBlank() } ?: return current to emptyList()
    if (title == current.title) return current to emptyList()
    return NowPlaying(title = title, artworkUri = current.artworkUri) to
        fetchTrack(title, state.route)
}

internal fun PlaybackException.toErrorReason(): ErrorReason = when (errorCode) {
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
    PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
    PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE -> ErrorReason.SOURCE

    in 2000..2999, // ERROR_CODE_IO_*: network failures, bad HTTP status, ...
    PlaybackException.ERROR_CODE_TIMEOUT,
    PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> ErrorReason.NETWORK

    PlaybackException.ERROR_CODE_UNSPECIFIED -> ErrorReason.UNKNOWN
    else -> ErrorReason.SOURCE
}
