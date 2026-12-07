package net.afanasev.otonfm.player.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.junit.Test
import java.util.concurrent.CountDownLatch

private const val STATION_ID = "sTest123"

private class Reports {
    /** source to type */
    val metadataErrors = mutableListOf<Pair<String, String>>()
    val artworkMismatches = mutableListOf<Int>()
}

/**
 * [interceptor] answers every request, as an application interceptor, so nothing goes to the
 * network.
 */
private fun repositoryOf(interceptor: Interceptor, reports: Reports = Reports()) = MetadataRepository(
    stationId = STATION_ID,
    stationName = "Test FM",
    onFetchError = { source, type, _ -> reports.metadataErrors += source to type },
    onArtworkMismatch = { attempt, _, _ -> reports.artworkMismatches += attempt },
    callFactory = OkHttpClient.Builder().addInterceptor(interceptor).build(),
)

private fun respond(chain: Interceptor.Chain, code: Int, body: ResponseBody): Response =
    Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("")
        .body(body)
        .build()

private fun respond(chain: Interceptor.Chain, content: String, code: Int = 200): Response =
    respond(chain, code, content.toResponseBody(JSON))

private fun respondError(chain: Interceptor.Chain, code: Int): Response = respond(chain, "", code)

private val JSON: MediaType = "application/json".toMediaType()

/**
 * A body whose read throws [error]. OkHttp turns anything but an IOException thrown by an
 * interceptor into an IOException, so this is how a non-I/O failure reaches the repository.
 */
private fun bodyThrowing(error: Throwable): ResponseBody = object : ResponseBody() {
    override fun contentType(): MediaType = JSON
    override fun contentLength(): Long = -1
    override fun source(): BufferedSource = object : ForwardingSource(Buffer()) {
        override fun read(sink: Buffer, byteCount: Long): Long = throw error
    }.buffer()
}

class MetadataRepositoryTest {

    @Test
    fun `fetchArtworkUri returns artwork when title matches`() = runTest {
        val interceptor = Interceptor { chain ->
            assertEquals(true, chain.request().url.encodedPath.contains(STATION_ID))
            respond(
                chain,
                content = """{"current_track":{"title":"Now Playing","artwork_url_large":"https://example.com/art.jpg"}}""",
            )
        }
        val reports = Reports()
        val repository = repositoryOf(interceptor, reports)

        val artwork = repository.fetchArtworkUri("Now Playing")

        assertEquals("https://example.com/art.jpg", artwork)
        assertEquals(emptyList<Int>(), reports.artworkMismatches)
    }

    @Test
    fun `fetchArtworkUri retries and gives up on persistent title mismatch`() = runTest {
        val interceptor = Interceptor { chain ->
            respond(
                chain,
                content = """{"current_track":{"title":"Different Track","artwork_url_large":"https://example.com/art.jpg"}}""",
            )
        }
        val reports = Reports()
        val repository = repositoryOf(interceptor, reports)

        val artwork = repository.fetchArtworkUri("Expected Track")

        assertNull(artwork)
        assertEquals(listOf(1, 2, 3), reports.artworkMismatches)
    }

    @Test
    fun `fetchArtworkUri reports and swallows HTTP errors`() = runTest {
        val interceptor = Interceptor { chain -> respondError(chain, 500) }
        val reports = Reports()
        val repository = repositoryOf(interceptor, reports)

        val artwork = repository.fetchArtworkUri("Any Title")

        assertNull(artwork)
        assertEquals(List(3) { "status" to "http_500" }, reports.metadataErrors)
        assertEquals(emptyList<Int>(), reports.artworkMismatches)
    }

    @Test
    fun `fetch errors report a stable type`() = runTest {
        val cases = mapOf(
            Interceptor { throw java.net.UnknownHostException("public.radio.co") } to "network",
            Interceptor { throw java.net.SocketTimeoutException("read timed out") } to "timeout",
            // OkHttp's call timeout.
            Interceptor { throw java.io.InterruptedIOException("timeout") } to "timeout",
            Interceptor { chain -> respond(chain, 200, bodyThrowing(IllegalStateException("boom"))) } to "unknown",
        )
        for ((interceptor, type) in cases) {
            val reports = Reports()
            repositoryOf(interceptor, reports).fetchNextTrack()
            assertEquals(listOf("next_track" to type), reports.metadataErrors)
        }
    }

    @Test
    fun `unparseable response reports parse`() = runTest {
        val interceptor = Interceptor { chain -> respond(chain, content = "<html>") }
        val reports = Reports()

        assertNull(repositoryOf(interceptor, reports).fetchNextTrack())
        assertEquals(listOf("next_track" to "parse"), reports.metadataErrors)
    }

    @Test
    fun `fetchNextTrack returns next track title`() = runTest {
        val interceptor = Interceptor { chain -> respond(chain, content = """{"next_track":{"title":"Upcoming Song"}}""") }
        val repository = repositoryOf(interceptor)

        assertEquals("Upcoming Song", repository.fetchNextTrack())
    }

    @Test
    fun `fetchNextTrack reports and swallows errors`() = runTest {
        val interceptor = Interceptor { chain -> respondError(chain, 500) }
        val reports = Reports()
        val repository = repositoryOf(interceptor, reports)

        val nextTrack = repository.fetchNextTrack()

        assertNull(nextTrack)
        assertEquals(listOf("next_track" to "http_500"), reports.metadataErrors)
    }

    @Test
    fun `cancelled fetchArtworkUri reports nothing`() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val interceptor = Interceptor { chain ->
            started.complete(Unit)
            release.await()
            respondError(chain, 500)
        }
        val reports = Reports()
        val repository = repositoryOf(interceptor, reports)

        val job = launch { repository.fetchArtworkUri("Any Title") }
        started.await()
        job.cancelAndJoin()
        release.countDown()

        assertEquals(emptyList<Pair<String, String>>(), reports.metadataErrors)
        assertEquals(emptyList<Int>(), reports.artworkMismatches)
    }

    @Test
    fun `cancelled fetchNextTrack reports nothing`() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val interceptor = Interceptor { chain ->
            started.complete(Unit)
            release.await()
            respondError(chain, 500)
        }
        val reports = Reports()
        val repository = repositoryOf(interceptor, reports)

        val job = launch { repository.fetchNextTrack() }
        started.await()
        job.cancelAndJoin()
        release.countDown()

        assertEquals(emptyList<Pair<String, String>>(), reports.metadataErrors)
    }
}
