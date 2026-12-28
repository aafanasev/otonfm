package net.afanasev.otonfm.player.service

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.afanasev.otonfm.BuildConfig
import net.afanasev.otonfm.R
import net.afanasev.otonfm.player.fsm.ControlSource
import net.afanasev.otonfm.player.fsm.Playback
import net.afanasev.otonfm.player.fsm.PlayerEvent
import net.afanasev.otonfm.player.fsm.RadioPlayer
import net.afanasev.otonfm.player.fsm.STATION_MEDIA_ID
import net.afanasev.otonfm.player.fsm.stationMediaItem
import net.afanasev.otonfm.player.net.Http
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

private const val ROOT_ID = "root"

/** The connect and read timeouts of Media3's DefaultHttpDataSource, which the stream used before. */
private const val STREAM_TIMEOUT_MS = 8_000L

/**
 * Controller commands that start or stop listening, credited in listening-session analytics.
 * Setting the media item is how Android Auto starts the station from its browse list.
 */
private val SESSION_COMMANDS_TRACKED = setOf(
    Player.COMMAND_PLAY_PAUSE,
    Player.COMMAND_STOP,
    Player.COMMAND_SET_MEDIA_ITEM,
    Player.COMMAND_CHANGE_MEDIA_ITEMS,
)

/**
 * Controllers that are the system's own media controls: System UI (lock screen, quick settings
 * player) and the Bluetooth stack (car stereos, headphones).
 */
private val SYSTEM_CONTROLLER_PACKAGES = setOf("com.android.systemui", "com.android.bluetooth")

/**
 * The notification and Android Auto artwork while there's no artwork. Media3 loads artwork itself
 * from a URI, so the app's screens don't use this; they show the drawable directly. Built from
 * the resource id, as the bundled artwork has always been loaded.
 */
private val DEFAULT_ARTWORK_URI =
    "android.resource://${BuildConfig.APPLICATION_ID}/${R.drawable.default_artwork}"

/**
 * Owns the ExoPlayer and attaches it to the app-scoped [RadioPlayer], which runs its commands
 * (play, stop, retries) directly on it, so they work with no UI alive. Media3 runs the service
 * in the foreground while playing and, by default, stops it when the app is swiped away while
 * not playing.
 */
class PlaybackService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val radioPlayer by lazy { RadioPlayer.get(this) }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // stop playing music when become noisy (e.g. unplug headphones)
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                mediaLibrarySession?.let {
                    if (it.player.isPlaying) {
                        // pause() too, so the state machine sees a pause from outside.
                        it.player.pause()
                        it.player.stop()
                    }
                }
            }
        }
    }

    private val libraryCallback = object : MediaLibrarySession.Callback {
        /** Tells the state machine who is playing or stopping, for listening-session analytics. */
        override fun onPlayerCommandRequest(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            playerCommand: Int,
        ): Int {
            if (playerCommand in SESSION_COMMANDS_TRACKED) {
                radioPlayer.send(PlayerEvent.ControllerCommand(controlSource(session, controller)))
            }
            return super.onPlayerCommandRequest(session, controller, playerCommand)
        }

        /**
         * Android Auto plays a browse item by sending back only its media id: Media3 doesn't
         * pass an item's URI between apps, and the default rejects items without one ("Could
         * not load your selection"). There is one station, so every request, including a voice
         * search, resolves to the same item the app's own play button uses. The list keeps its
         * size, so the start index of a set request (which comes through here) stays valid.
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(MutableList(mediaItems.size) { stationItem() })

        /**
         * What a play command starts while the player is empty. The media notification can outlive
         * the process, and its Play button then starts a new service in the foreground. Without an
         * item that service never plays, so Media3 never calls startForeground and Android crashes
         * the app with ForegroundServiceDidNotStartInTimeException.
         */
        @OptIn(UnstableApi::class) // Playback resumption is still marked unstable.
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(listOf(stationItem()), 0, C.TIME_UNSET),
            )

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .build()
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        @Suppress("WrongConstant") // RESULT_ERROR_BAD_VALUE is the stable alias for SessionError.ERROR_BAD_VALUE
        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            if (parentId != ROOT_ID) {
                return Futures.immediateFuture(
                    LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                )
            }
            val stationName = getString(R.string.app_name)
            val stationItem = MediaItem.Builder()
                .setMediaId(STATION_MEDIA_ID)
                .setUri(getString(R.string.stream_url))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(stationName)
                        .setArtist(stationName)
                        .setStation(stationName)
                        .setArtworkUri(DEFAULT_ARTWORK_URI.toUri())
                        .setIsBrowsable(false)
                        .setIsPlayable(true)
                        .build()
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(stationItem), params))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    @OptIn(UnstableApi::class) // The notification provider API is still marked unstable.
    override fun onCreate() {
        super.onCreate()
        // Media3's default small icon is a generic music note; show the station's own.
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply {
                setSmallIcon(R.drawable.ic_notification)
            },
        )
        initMediaSession()
        mediaLibrarySession?.let { radioPlayer.attach(it.player) }
        ContextCompat.registerReceiver(
            this,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onDestroy() {
        destroyMediaSession()
        unregisterReceiver(noisyReceiver)
        super.onDestroy()
    }

    @OptIn(UnstableApi::class) // The media source factory and bitmap loader APIs are still marked unstable.
    private fun initMediaSession() {
        val player = ExoPlayer.Builder(this)
            // The stream goes through the app's shared HTTP client.
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    DefaultDataSource.Factory(this, OkHttpDataSource.Factory(streamClient())),
                ),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true, /* handleAudioFocus */
            )
            // Holds a wake lock and a Wi-Fi lock while playing. Without them Android lets Wi-Fi drop
            // into power saving, and the live stream, which arrives only as fast as it plays, stalls.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        // The state machine decides the artwork; this puts it on the session's media item for the
        // notification and lock screen. Reaching Playing re-applies it, since (re)starting playback
        // sets a fresh media item without it.
        serviceScope.launch {
            radioPlayer.state
                .map { it.nowPlaying.artworkUri to (it.playback == Playback.Playing) }
                .distinctUntilChanged()
                .collect { (artworkUri, _) -> showArtwork(player, artworkUri) }
        }

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            requireNotNull(packageManager.getLaunchIntentForPackage(packageName)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, libraryCallback)
            .setSessionActivity(sessionActivity)
            // Artwork for the notification, lock screen and Android Auto also goes through the shared
            // client. DefaultDataSource still loads the android.resource:// default artwork. Media3
            // wraps any loader in a CacheBitmapLoader and in a SizeLimitedBitmapLoader, which scales
            // the decoded bitmap down to the session's limit. The limit here keeps the decode itself
            // small: relaxed as Media3 does for its own loader, so the power-of-2 decoder picks a size
            // close to the target, which SizeLimitedBitmapLoader then scales precisely.
            .setBitmapLoader(
                DataSourceBitmapLoader.Builder(this)
                    .setDataSourceFactory(
                        DefaultDataSource.Factory(this, OkHttpDataSource.Factory(Http.client)),
                    )
                    .setMaximumOutputDimension(MediaSession.getBitmapDimensionLimit(this) * 2 - 1)
                    .build(),
            )
            .build()
    }

    /** A copy of the shared client with the timeouts the stream has always had. */
    private fun streamClient(): OkHttpClient = Http.client.newBuilder()
        .connectTimeout(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    private fun stationItem(): MediaItem =
        stationMediaItem(getString(R.string.stream_url), getString(R.string.app_name))

    @OptIn(UnstableApi::class) // The controller type checks are still marked unstable.
    private fun controlSource(session: MediaSession, controller: MediaSession.ControllerInfo): ControlSource =
        when {
            session.isAutoCompanionController(controller) || session.isAutomotiveController(controller) ->
                ControlSource.ANDROID_AUTO

            session.isMediaNotificationController(controller) ||
                controller.packageName in SYSTEM_CONTROLLER_PACKAGES -> ControlSource.MEDIA_CONTROLS

            else -> ControlSource.OTHER
        }

    /** Replacing the item only when the artwork differs also stops this from looping on itself. */
    private fun showArtwork(player: Player, artworkUri: String?) {
        val uri = (artworkUri ?: DEFAULT_ARTWORK_URI).toUri()
        val currentItem = player.currentMediaItem ?: return
        if (currentItem.mediaMetadata.artworkUri == uri) return
        val updatedMetadata = currentItem.mediaMetadata.buildUpon()
            .setArtworkUri(uri)
            .build()
        player.replaceMediaItem(
            player.currentMediaItemIndex,
            currentItem.buildUpon().setMediaMetadata(updatedMetadata).build(),
        )
    }

    private fun destroyMediaSession() {
        serviceScope.cancel()
        mediaLibrarySession?.let {
            radioPlayer.detach(it.player)
            it.player.release()
            it.release()
            mediaLibrarySession = null
        }
    }
}
