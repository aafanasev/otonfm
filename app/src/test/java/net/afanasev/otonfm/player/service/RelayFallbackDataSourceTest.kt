package net.afanasev.otonfm.player.service

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import net.afanasev.otonfm.player.data.RelayFallback
import org.junit.Assert.assertEquals
import org.junit.Test

/** Answers only with response headers; the tests here don't open it. */
@OptIn(UnstableApi::class)
private class HeadersOnlyDataSource(private val headers: Map<String, List<String>>) : HttpDataSource {
    override fun getResponseHeaders(): Map<String, List<String>> = headers
    override fun open(dataSpec: DataSpec): Long = throw UnsupportedOperationException()
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = throw UnsupportedOperationException()
    override fun getUri(): Uri? = null
    override fun close() = Unit
    override fun addTransferListener(transferListener: TransferListener) = Unit
    override fun setRequestProperty(name: String, value: String) = Unit
    override fun clearRequestProperty(name: String) = Unit
    override fun clearAllRequestProperties() = Unit
    override fun getResponseCode(): Int = 200
}

@OptIn(UnstableApi::class)
class RelayFallbackDataSourceTest {

    @Test
    fun `passes on the response headers, so the player strips the stream's track titles`() {
        val headers = mapOf("icy-metaint" to listOf("16000"))
        val dataSource = RelayFallbackDataSource(HeadersOnlyDataSource(headers), RelayFallback({ "" }, { false }))

        assertEquals(headers, dataSource.responseHeaders)
    }
}
