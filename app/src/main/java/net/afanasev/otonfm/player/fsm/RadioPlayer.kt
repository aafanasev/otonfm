package net.afanasev.otonfm.player.fsm

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.afanasev.otonfm.BuildConfig
import net.afanasev.otonfm.R
import net.afanasev.otonfm.common.log.Logger
import net.afanasev.otonfm.player.data.MetadataRepository
import net.afanasev.otonfm.player.data.RelayConfig
import net.afanasev.otonfm.player.data.RelayMemory

private const val RELAY_PREFERENCES = "stream_relay"
private const val RADIO_CO_STATION_ID = "s696f24a77"

/**
 * App-scoped player state machine. It outlives any screen, so playback changes made from the
 * notification, Bluetooth or Android Auto are tracked even with no UI alive.
 *
 * Observe [state] and call [send]; get the instance with [RadioPlayer.get]. Events are
 * reduced one at a time on the main thread (Media3 requires it), which also serialises them.
 *
 * It doesn't start the service: [net.afanasev.otonfm.player.ui.PlayerViewModel] does on
 * the first play, and the service then [attach]es its player.
 *
 * [policy] is read for every event, as the relay's address and the route to start from change.
 */
class RadioPlayer internal constructor(
    private val policy: () -> PlayerPolicy,
    scope: CoroutineScope,
    effectsFactory: (send: (PlayerEvent) -> Unit) -> PlayerEffects,
) {

    private val _state = MutableStateFlow(PlayerState())

    val state: StateFlow<PlayerState> = _state.asStateFlow()

    /** The address a new start should use, for starts by a controller such as Android Auto. */
    val startUrl: String
        get() = policy().startUrl

    private val events = Channel<PlayerEvent>(Channel.UNLIMITED)
    private val effects = effectsFactory(::send)

    private val playerListener: Player.Listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYER_ERROR,
                )
            ) {
                // Report an error only in the batch that raised it, see PlayerSnapshot.error.
                val newError = player.playerError.takeIf { events.contains(Player.EVENT_PLAYER_ERROR) }
                send(PlayerEvent.PlayerChanged(player.toSnapshot(error = newError)))
            }
            if (events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) {
                send(PlayerEvent.MetadataChanged(player.mediaMetadata.toTrackMetadata()))
            }
        }
    }

    init {
        scope.launch {
            for (event in events) {
                val before = _state.value
                val next = reduce(before, event, policy())
                log(event, before, next)
                _state.value = next.state
                next.effects.forEach(effects::handle)
            }
        }
    }

    fun send(event: PlayerEvent) {
        events.trySend(event)
    }

    /**
     * Called by [net.afanasev.otonfm.player.service.PlaybackService] once its player is built:
     * player commands run on it from now on, and its changes feed the state machine.
     */
    internal fun attach(player: Player) {
        player.addListener(playerListener)
        effects.setPlayer(player)
    }

    /** Called by the service before it releases [player]. */
    internal fun detach(player: Player) {
        player.removeListener(playerListener)
        effects.setPlayer(null)
        send(PlayerEvent.ServiceDestroyed)
    }

    /**
     * Logs each event that changes the state or produces effects, e.g.
     * `PlayPauseClicked: Idle -> Connecting [StartPlayback(...), ...]`. Off by default; enable with
     * `adb shell setprop log.tag.RadioPlayer DEBUG`.
     */
    private fun log(event: PlayerEvent, before: PlayerState, next: Next) {
        if (!Log.isLoggable(TAG, Log.DEBUG)) return
        if (next.state == before && next.effects.isEmpty()) return

        val playback = if (next.state.playback == before.playback) {
            "${before.playback}"
        } else {
            "${before.playback} -> ${next.state.playback}"
        }
        val nowPlaying = if (next.state.nowPlaying != before.nowPlaying) " ${next.state.nowPlaying}" else ""
        val effects = if (next.effects.isEmpty()) "" else " ${next.effects}"
        Log.d(TAG, "$event: $playback$nowPlaying$effects")
    }

    companion object {
        private const val TAG = "RadioPlayer"

        @Volatile
        private var instance: RadioPlayer? = null

        /** Returns the app-wide instance. */
        fun get(context: Context): RadioPlayer =
            instance ?: synchronized(this) {
                instance ?: create(context.applicationContext).also { instance = it }
            }

        private fun create(context: Context): RadioPlayer {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val streamUrl = BuildConfig.DEBUG_STREAM_URL.ifEmpty { context.getString(R.string.stream_url) }
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            val relayConfig = RelayConfig().apply { load() }
            val relayMemory = RelayMemory(
                preferences = context.getSharedPreferences(RELAY_PREFERENCES, Context.MODE_PRIVATE),
                now = System::currentTimeMillis,
                networkId = { connectivity.activeNetwork?.networkHandle },
            )
            val player = RadioPlayer(
                policy = {
                    PlayerPolicy(
                        streamUrl = streamUrl,
                        relayStreamUrl = relayConfig.baseUrl?.let { "$it/listen" },
                        rememberedRoute = relayMemory.startRoute,
                    )
                },
                scope = scope,
            ) { send ->
                PlayerEffectHandler(
                    metadata = MetadataRepository(
                        stationId = RADIO_CO_STATION_ID,
                        stationName = context.getString(R.string.app_name),
                        onFetchError = Logger::onMetadataFetchError,
                        onArtworkMismatch = Logger::onArtworkMismatch,
                        relayBaseUrl = relayConfig::baseUrl,
                    ),
                    rememberRoute = relayMemory::remember,
                    scope = scope,
                    send = send,
                )
            }
            player.watchNetwork(connectivity)
            return player
        }

        /** Never unregistered: the player lives as long as the process. */
        private fun RadioPlayer.watchNetwork(connectivity: ConnectivityManager) {
            connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                // Registering reports the current network, which isn't a change.
                private var current = connectivity.activeNetwork

                override fun onAvailable(network: Network) {
                    if (network == current) return
                    current = network
                    send(PlayerEvent.NetworkChanged)
                }
            })
        }
    }
}
