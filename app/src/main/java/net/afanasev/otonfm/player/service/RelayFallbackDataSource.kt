package net.afanasev.otonfm.player.service

import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import net.afanasev.otonfm.player.data.RELAY_STREAM_URL
import net.afanasev.otonfm.player.data.RelayFallback

/**
 * Opens the stream from radio.co or, when that fails, from the relay. See [RelayFallback] for
 * which one is tried first.
 *
 * Only opening falls back. When a playing stream breaks, the player reopens it, which tries the
 * address that was playing first.
 */
@OptIn(UnstableApi::class) // The data source API is still marked unstable.
internal class RelayFallbackDataSource(
    private val upstream: HttpDataSource,
    private val fallback: RelayFallback,
) : DataSource by upstream {

    override fun open(dataSpec: DataSpec): Long =
        fallback.request(canFallBack = { it is HttpDataSource.HttpDataSourceException }) { relay ->
            // Clears a failed first attempt: a data source must be closed before it opens again.
            upstream.close()
            upstream.open(if (relay) dataSpec.withUri(RELAY_STREAM_URL.toUri()) else dataSpec)
        }

    class Factory(
        private val upstream: HttpDataSource.Factory,
        private val fallback: RelayFallback,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            RelayFallbackDataSource(upstream.createDataSource(), fallback)
    }
}
