package net.afanasev.otonfm.player.fsm

import net.afanasev.otonfm.player.data.StreamRoute

/**
 * Everything the UI needs to render the player. Playback status and now-playing info are
 * independent, so the track info survives pauses and errors.
 */
data class PlayerState(
    val playback: Playback = Playback.Idle,
    val nowPlaying: NowPlaying = NowPlaying(),
    /** The route in use while active; otherwise the last one used. */
    val route: StreamRoute = StreamRoute.DIRECT,
)

sealed interface Playback {
    /**
     * Not playing, including before the service exists. For live radio, pause and stop mean the
     * same thing.
     */
    data object Idle : Playback

    /** The user asked to play; waiting for the first audio. */
    data object Connecting : Playback

    data object Playing : Playback

    /** Was playing, but the stream stalled. */
    data object Buffering : Playback

    /**
     * The stream failed; waiting to retry, or retry [attempt] is in progress. Attempt 0 is a fresh
     * start after a network change.
     */
    data class Reconnecting(val attempt: Int) : Playback

    data class Error(val reason: ErrorReason) : Playback
}

enum class ErrorReason { NETWORK, SOURCE, CONTROLLER, UNKNOWN }

/** True while playback is wanted, i.e. the player is playing or trying to. */
val Playback.isActive: Boolean
    get() = this == Playback.Connecting ||
        this == Playback.Playing ||
        this == Playback.Buffering ||
        this is Playback.Reconnecting

data class NowPlaying(
    val title: String = "",
    /** Null means "use the default artwork". */
    val artworkUri: String? = null,
    val nextTrackTitle: String = "",
)
