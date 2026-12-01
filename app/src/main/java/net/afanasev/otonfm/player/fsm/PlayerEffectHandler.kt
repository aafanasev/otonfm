package net.afanasev.otonfm.player.fsm

import android.os.SystemClock
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.afanasev.otonfm.common.log.Logger
import net.afanasev.otonfm.player.data.MetadataRepository
import net.afanasev.otonfm.player.data.StreamRoute

/** Runs [PlayerEffect]s. Split out from [RadioPlayer] so tests can fake it. */
internal interface PlayerEffects {
    fun handle(effect: PlayerEffect)

    /** The service's player, which runs the player commands; null while there is no service. */
    fun setPlayer(player: Player?)
}

internal class PlayerEffectHandler(
    private val metadata: MetadataRepository,
    private val rememberRoute: (StreamRoute) -> Unit,
    private val scope: CoroutineScope,
    private val send: (PlayerEvent) -> Unit,
) : PlayerEffects {

    private var player: Player? = null

    /** The last player command sent before the service was up. A newer one replaces it. */
    private var pendingCommand: ((Player) -> Unit)? = null

    private val listenSessions = ListenSessionTracker(
        now = SystemClock::elapsedRealtime,
        report = { session ->
            Logger.onListenSession(
                durationSec = session.durationMs / 1000,
                startSource = session.startSourceValue,
                endReason = session.endReasonValue,
                endSource = session.endSourceValue,
                route = session.routeValue,
            )
        },
    )

    private var nextTrackJob: Job? = null
    private var artworkJob: Job? = null
    private var timeoutJob: Job? = null
    private var retryJob: Job? = null

    override fun handle(effect: PlayerEffect) {
        when (effect) {
            // Order matters, see PlayerEffect.StartPlayback.
            is PlayerEffect.StartPlayback -> command {
                it.stop()
                it.setMediaItem(stationMediaItem(effect.streamUrl, metadata.stationName))
                it.play()
                it.prepare()
            }

            PlayerEffect.StopPlayback -> command {
                it.pause()
                it.stop()
            }

            PlayerEffect.StopForRetry -> command { it.stop() }

            is PlayerEffect.FetchNextTrack -> {
                nextTrackJob?.cancel()
                nextTrackJob = scope.launch {
                    val nextTitle = metadata.fetchNextTrack(effect.route)
                    send(PlayerEvent.NextTrackLoaded(effect.forTitle, nextTitle))
                }
            }

            is PlayerEffect.FetchArtwork -> {
                artworkJob?.cancel()
                artworkJob = scope.launch {
                    val artworkUri = metadata.fetchArtworkUri(effect.forTitle, effect.route)
                    send(PlayerEvent.ArtworkLoaded(effect.forTitle, artworkUri))
                }
            }

            is PlayerEffect.RememberRoute -> rememberRoute(effect.route)

            is PlayerEffect.StartConnectTimeout -> {
                timeoutJob?.cancel()
                timeoutJob = scope.launch {
                    delay(effect.millis)
                    send(PlayerEvent.ConnectTimedOut)
                }
            }

            PlayerEffect.CancelConnectTimeout -> {
                timeoutJob?.cancel()
                timeoutJob = null
            }

            is PlayerEffect.ScheduleRetry -> {
                retryJob?.cancel()
                retryJob = scope.launch {
                    delay(effect.delayMs)
                    send(PlayerEvent.RetryDue(effect.attempt))
                }
            }

            PlayerEffect.CancelRetry -> {
                retryJob?.cancel()
                retryJob = null
            }

            is PlayerEffect.TrackAnalytics -> when (val event = effect.event) {
                is AnalyticsEvent.PlayButtonClick -> {
                    Logger.onPlayButtonClick(event.state)
                    listenSessions.onCommand(ControlSource.IN_APP)
                }
                is AnalyticsEvent.PlaybackError -> Logger.onPlaybackError(event.reason.name, event.cause)
                is AnalyticsEvent.Command -> listenSessions.onCommand(event.source)
                is AnalyticsEvent.ListenStarted -> listenSessions.onStarted(event.route)
                is AnalyticsEvent.ListenEnded -> listenSessions.onEnded(event.end)
            }
        }
    }

    override fun setPlayer(player: Player?) {
        this.player = player
        val pending = pendingCommand ?: return
        pendingCommand = null
        if (player != null) pending(player)
    }

    /**
     * Runs [block] on the service's player. Before the service is up (the first play starts it,
     * see PlayerViewModel) it waits for [setPlayer], so a quick play-then-stop doesn't play.
     */
    private fun command(block: (Player) -> Unit) {
        val player = player
        if (player != null) block(player) else pendingCommand = block
    }
}
