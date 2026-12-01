package net.afanasev.otonfm.player.fsm

import net.afanasev.otonfm.player.data.StreamRoute

/** How long after a play command the start of audio is still credited to it: covers reconnects. */
private const val START_WINDOW_MS = 60_000L

/** A stop follows its command at once; anything later was the system, e.g. audio focus loss. */
private const val STOP_WINDOW_MS = 5_000L

/**
 * A finished listening session: from the first audio until playback was no longer wanted.
 * Buffering and reconnects in between count as part of it.
 *
 * @param startSource null when no command preceded the start
 * @param endSource null when no command preceded a [ListenEnd.Stopped] end (the system stopped
 * it), and always null for other ends
 * @param route the last one that played audio
 */
internal data class ListenSession(
    val durationMs: Long,
    val startSource: ControlSource?,
    val end: ListenEnd,
    val endSource: ControlSource?,
    val route: StreamRoute,
) {
    // The reported values are spelled out, so renaming a constant doesn't change them.

    /** in_app, android_auto, media_controls, other, or unknown with no command. */
    val startSourceValue: String
        get() = sourceValue(startSource) ?: "unknown"

    val endReasonValue: String
        get() = when (end) {
            ListenEnd.Stopped -> "stop"
            ListenEnd.ServiceDestroyed -> "service_destroyed"
            is ListenEnd.Failed -> when (end.reason) {
                ErrorReason.NETWORK -> "error_network"
                ErrorReason.SOURCE -> "error_source"
                ErrorReason.CONTROLLER -> "error_controller"
                ErrorReason.UNKNOWN -> "error_unknown"
            }
        }

    /** Who stopped it, for a stop: a command source, or system with no command. Else null. */
    val endSourceValue: String?
        get() = if (end == ListenEnd.Stopped) sourceValue(endSource) ?: "system" else null

    val routeValue: String
        get() = when (route) {
            StreamRoute.DIRECT -> "direct"
            StreamRoute.RELAY -> "relay"
        }

    private fun sourceValue(source: ControlSource?): String? = when (source) {
        ControlSource.IN_APP -> "in_app"
        ControlSource.ANDROID_AUTO -> "android_auto"
        ControlSource.MEDIA_CONTROLS -> "media_controls"
        ControlSource.OTHER -> "other"
        null -> null
    }
}

/**
 * Turns the reducer's [AnalyticsEvent.ListenStarted] and [AnalyticsEvent.ListenEnded] into
 * timed [ListenSession]s, crediting each start and stop to the most recent recent-enough
 * command. Lives outside the reducer because it reads a clock.
 *
 * Process death mid-session loses that session: nothing runs to report it.
 */
internal class ListenSessionTracker(
    private val now: () -> Long,
    private val report: (ListenSession) -> Unit,
) {
    private var startedAt: Long? = null
    private var startSource: ControlSource? = null
    private var route = StreamRoute.DIRECT
    private var lastCommand: ControlSource? = null
    private var lastCommandAt = 0L

    fun onCommand(source: ControlSource) {
        lastCommand = source
        lastCommandAt = now()
    }

    fun onStarted(route: StreamRoute) {
        this.route = route
        if (startedAt != null) return // back from buffering or a reconnect
        startedAt = now()
        startSource = takeCommand(START_WINDOW_MS)
    }

    fun onEnded(end: ListenEnd) {
        val start = startedAt ?: return // cancelled or failed before any audio
        startedAt = null
        val endSource = if (end == ListenEnd.Stopped) takeCommand(STOP_WINDOW_MS) else null
        report(ListenSession(now() - start, startSource, end, endSource, route))
    }

    /** Each command is credited once, so a later stop by the system isn't put down to it. */
    private fun takeCommand(windowMs: Long): ControlSource? {
        val command = lastCommand?.takeIf { now() - lastCommandAt <= windowMs }
        lastCommand = null
        return command
    }
}
