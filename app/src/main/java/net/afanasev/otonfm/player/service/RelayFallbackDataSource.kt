package net.afanasev.otonfm.player.service

import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import net.afanasev.otonfm.player.data.RelayFallback
import java.io.IOException

/**
 * About 10 s of the 192 kbps stream. Blocking in Russia lets the connection open, then cuts it
 * off after about 16 KB.
 */
private const val MIN_WORKING_BYTES = 256 * 1024L

private const val RELAY_STREAM_PATH = "/listen"

/**
 * Opens the stream from radio.co or, when that fails, from the relay. See [RelayFallback] for
 * which one is tried first.
 *
 * A stream that breaks off before [MIN_WORKING_BYTES] also counts as its address failing, so
 * the player's reopen tries the other one. One that breaks later is reopened at the same address.
 */
@OptIn(UnstableApi::class) // The data source API is still marked unstable.
internal class RelayFallbackDataSource(
    private val upstream: HttpDataSource,
    private val fallback: RelayFallback,
) : DataSource by upstream {

    private var openedRelay = false
    private var bytesRead = 0L

    override fun open(dataSpec: DataSpec): Long =
        fallback.request(canFallBack = { it is HttpDataSource.HttpDataSourceException }) { relayBaseUrl ->
            // Clears a failed first attempt: a data source must be closed before it opens again.
            upstream.close()
            val spec = if (relayBaseUrl == null) dataSpec else dataSpec.withUri("$relayBaseUrl$RELAY_STREAM_PATH".toUri())
            upstream.open(spec).also {
                openedRelay = relayBaseUrl != null
                bytesRead = 0
            }
        }

    // A default method in DataSource, so `by upstream` doesn't forward it. Without it the player
    // doesn't see icy-metaint, and leaves the stream's track titles in the audio.
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = try {
            upstream.read(buffer, offset, length)
        } catch (e: IOException) {
            brokeOff()
            throw e
        }
        if (read == C.RESULT_END_OF_INPUT) brokeOff() else bytesRead += read
        return read
    }

    private fun brokeOff() {
        if (bytesRead < MIN_WORKING_BYTES) fallback.failed(openedRelay)
    }

    class Factory(
        private val upstream: HttpDataSource.Factory,
        private val fallback: RelayFallback,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            RelayFallbackDataSource(upstream.createDataSource(), fallback)
    }
}
