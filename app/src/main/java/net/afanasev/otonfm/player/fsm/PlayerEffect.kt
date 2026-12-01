package net.afanasev.otonfm.player.fsm

import net.afanasev.otonfm.player.data.StreamRoute

/**
 * Player commands ([StartPlayback], [StopPlayback], [StopForRetry]) run on the service's
 * ExoPlayer; the rest run in the process-wide [RadioPlayer].
 */
internal sealed interface PlayerEffect {
    /**
     * stop, setMediaItem, play, prepare, in that order: playWhenReady may be false only while
     * the player is idle, which lets the reducer tell an outside pause from our own start.
     */
    data class StartPlayback(val streamUrl: String) : PlayerEffect

    /**
     * pause() + stop(): stop because a paused live stream goes stale, pause so playWhenReady is
     * false and the service can shut down.
     */
    data object StopPlayback : PlayerEffect

    /** stop() only: keeps playWhenReady true while reconnecting, see the reducer. */
    data object StopForRetry : PlayerEffect

    /** Cancels the previous fetch. */
    data class FetchNextTrack(val forTitle: String, val route: StreamRoute) : PlayerEffect

    /** Cancels the previous fetch. */
    data class FetchArtwork(val forTitle: String, val route: StreamRoute) : PlayerEffect

    /** Remembers the relay that played after radio.co failed, or forgets it once radio.co plays. */
    data class RememberRoute(val route: StreamRoute) : PlayerEffect

    /** Times the wait for audio: while connecting, and while buffering if there's a relay. */
    data class StartConnectTimeout(val millis: Long) : PlayerEffect
    data object CancelConnectTimeout : PlayerEffect
    data class ScheduleRetry(val attempt: Int, val delayMs: Long) : PlayerEffect
    data object CancelRetry : PlayerEffect
    data class TrackAnalytics(val event: AnalyticsEvent) : PlayerEffect
}

internal sealed interface AnalyticsEvent {
    data class PlayButtonClick(val playback: Playback) : AnalyticsEvent {
        /**
         * The reported `state`. Spelled out rather than taken from toString(), so renaming a field
         * doesn't change it. Values match the old toString() ones, except that the reconnect
         * attempt is left out to keep one value per state.
         */
        val state: String
            get() = when (playback) {
                Playback.Idle -> "Idle"
                Playback.Connecting -> "Connecting"
                Playback.Playing -> "Playing"
                Playback.Buffering -> "Buffering"
                is Playback.Reconnecting -> "Reconnecting"
                is Playback.Error -> "Error(reason=${playback.reason.name})"
            }
    }
    data class PlaybackError(val reason: ErrorReason, val cause: Throwable?) : AnalyticsEvent

    /** A controller asked to play or stop; attributes the next session start or end. */
    data class Command(val source: ControlSource) : AnalyticsEvent

    /**
     * Audio started. Emitted on every entry into Playing, including after buffering or a
     * reconnect; [ListenSessionTracker] starts a session only on the first.
     */
    data class ListenStarted(val route: StreamRoute) : AnalyticsEvent

    /** Playback is no longer wanted. Ends the session, if audio played since it was wanted. */
    data class ListenEnded(val end: ListenEnd) : AnalyticsEvent
}

internal sealed interface ListenEnd {
    /** Stopped by a command or by the system, e.g. audio focus taken or headphones unplugged. */
    data object Stopped : ListenEnd
    data class Failed(val reason: ErrorReason) : ListenEnd
    data object ServiceDestroyed : ListenEnd
}
