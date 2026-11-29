package net.afanasev.otonfm.player.fsm

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/** The station's media id, in the Android Auto browse tree and on the item that plays. */
internal const val STATION_MEDIA_ID = "station"

/**
 * The item the player plays, whoever starts it: the app's play button or a controller such as
 * Android Auto. It sets only the artist, never a title: Media3 prefers the item's metadata to
 * the stream's, so a fixed title would stop the track name from updating.
 */
internal fun stationMediaItem(streamUrl: String, stationName: String): MediaItem =
    MediaItem.Builder()
        .setMediaId(STATION_MEDIA_ID)
        .setUri(streamUrl)
        .setMediaMetadata(MediaMetadata.Builder().setArtist(stationName).build())
        .build()
