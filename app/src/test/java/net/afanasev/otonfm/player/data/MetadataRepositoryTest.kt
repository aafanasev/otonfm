package net.afanasev.otonfm.player.data

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val STATION_ID = "sTest123"
private const val RELAY = "https://relay.example.com"

private class Reports {
    /** source to type */
    val metadataErrors = mutableListOf<Pair<String, String>>()
    val artworkMismatches = mutableListOf<Int>()
}

private fun repositoryOf(
    engine: MockEngine,
    reports: Reports = Reports(),
    relayBaseUrl: String? = RELAY,
) = MetadataRepository(
    stationId = STATION_ID,
    stationName = "Test FM",
    onFetchError = { source, type, _ -> reports.metadataErrors += source to type },
    onArtworkMismatch = { attempt, _, _ -> reports.artworkMismatches += attempt },
    relayBaseUrl = { relayBaseUrl },
    httpClient = metadataHttpClient(engine),
)

private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, "application/json")

class MetadataRepositoryTest {

    @Test
    fun `fetchArtworkUri returns artwork when title matches`() = runTest {
        val engine = MockEngine { request ->
            assertEquals(true, request.url.encodedPath.contains(STATION_ID))
            respond(
                content = """{"current_track":{"title":"Now Playing","artwork_url_large":"https://example.com/art.jpg"}}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val reports = Reports()
        val repository = repositoryOf(engine, reports)

        val artwork = repository.fetchArtworkUri("Now Playing", StreamRoute.DIRECT)

        assertEquals("https://example.com/art.jpg", artwork)
        assertEquals(emptyList<Int>(), reports.artworkMismatches)
    }

    @Test
    fun `fetchArtworkUri retries and gives up on persistent title mismatch`() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"current_track":{"title":"Different Track","artwork_url_large":"https://example.com/art.jpg"}}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val reports = Reports()
        val repository = repositoryOf(engine, reports)

        val artwork = repository.fetchArtworkUri("Expected Track", StreamRoute.DIRECT)

        assertNull(artwork)
        assertEquals(listOf(1, 2, 3), reports.artworkMismatches)
    }

    @Test
    fun `fetchArtworkUri reports and swallows HTTP errors`() = runTest {
        val engine = MockEngine { respondError(HttpStatusCode.InternalServerError) }
        val reports = Reports()
        val repository = repositoryOf(engine, reports)

        val artwork = repository.fetchArtworkUri("Any Title", StreamRoute.DIRECT)

        assertNull(artwork)
        assertEquals(List(3) { "status" to "http_500" }, reports.metadataErrors)
        assertEquals(emptyList<Int>(), reports.artworkMismatches)
    }

    @Test
    fun `fetch errors report a stable type`() = runTest {
        val cases = mapOf<() -> Throwable, String>(
            { java.net.UnknownHostException("public.radio.co") } to "network",
            { java.net.SocketTimeoutException("read timed out") } to "timeout",
            { IllegalStateException("boom") } to "unknown",
        )
        for ((error, type) in cases) {
            val reports = Reports()
            repositoryOf(MockEngine { throw error() }, reports).fetchNextTrack(StreamRoute.DIRECT)
            assertEquals(listOf("next_track" to type), reports.metadataErrors)
        }
    }

    @Test
    fun `unparseable response reports parse`() = runTest {
        val engine = MockEngine { respond(content = "<html>", status = HttpStatusCode.OK, headers = jsonHeaders()) }
        val reports = Reports()

        assertNull(repositoryOf(engine, reports).fetchNextTrack(StreamRoute.DIRECT))
        assertEquals(listOf("next_track" to "parse"), reports.metadataErrors)
    }

    private fun statusEngine(artwork: String, requests: MutableList<String>) = MockEngine { request ->
        requests += request.url.toString().substringBefore('?')
        respond(
            content = if (request.url.encodedPath.endsWith("/next")) {
                """{"next_track":{"title":"Next"}}"""
            } else {
                """{"current_track":{"title":"Now","artwork_url_large":"$artwork"}}"""
            },
            status = HttpStatusCode.OK,
            headers = jsonHeaders(),
        )
    }

    @Test
    fun `the relay route fetches through the relay and rewrites only radio_co images`() = runTest {
        val expected = mapOf(
            "https://images.radio.co/station_logos/a.jpg" to "$RELAY/images/station_logos/a.jpg",
            "https://is1-ssl.mzstatic.com/a.jpg" to "https://is1-ssl.mzstatic.com/a.jpg",
            "https://media.radio.co/artwork/a.jpg" to "https://media.radio.co/artwork/a.jpg",
        )
        for ((original, rewritten) in expected) {
            val requests = mutableListOf<String>()
            val repository = repositoryOf(statusEngine(original, requests))
            assertEquals(rewritten, repository.fetchArtworkUri("Now", StreamRoute.RELAY))
            assertEquals("Next", repository.fetchNextTrack(StreamRoute.RELAY))
            assertEquals(listOf("$RELAY/status", "$RELAY/next"), requests)
        }
    }

    @Test
    fun `the direct route, or a relay that is turned off, fetches from radio_co`() = runTest {
        val artwork = "https://images.radio.co/station_logos/a.jpg"
        for ((relay, route) in listOf(RELAY to StreamRoute.DIRECT, null to StreamRoute.RELAY)) {
            val requests = mutableListOf<String>()
            val repository = repositoryOf(statusEngine(artwork, requests), relayBaseUrl = relay)
            assertEquals(artwork, repository.fetchArtworkUri("Now", route))
            assertEquals(listOf("https://public.radio.co/stations/$STATION_ID/status"), requests)
        }
    }

    @Test
    fun `requests carry the app's user agent`() = runTest {
        var agent: String? = null
        val engine = MockEngine { request ->
            agent = request.headers[HttpHeaders.UserAgent]
            respondError(HttpStatusCode.InternalServerError)
        }
        repositoryOf(engine).fetchNextTrack(StreamRoute.DIRECT)
        assertEquals(USER_AGENT, agent)
    }

    @Test
    fun `fetchNextTrack returns next track title`() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"next_track":{"title":"Upcoming Song"}}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val repository = repositoryOf(engine)

        assertEquals("Upcoming Song", repository.fetchNextTrack(StreamRoute.DIRECT))
    }

    @Test
    fun `fetchNextTrack reports and swallows errors`() = runTest {
        val engine = MockEngine { respondError(HttpStatusCode.InternalServerError) }
        val reports = Reports()
        val repository = repositoryOf(engine, reports)

        val nextTrack = repository.fetchNextTrack(StreamRoute.DIRECT)

        assertNull(nextTrack)
        assertEquals(listOf("next_track" to "http_500"), reports.metadataErrors)
    }

    @Test
    fun `cancelled fetchArtworkUri reports nothing`() = runTest {
        val started = CompletableDeferred<Unit>()
        val engine = MockEngine {
            started.complete(Unit)
            awaitCancellation()
        }
        val reports = Reports()
        val repository = repositoryOf(engine, reports)

        val job = launch { repository.fetchArtworkUri("Any Title", StreamRoute.DIRECT) }
        started.await()
        job.cancelAndJoin()

        assertEquals(emptyList<Pair<String, String>>(), reports.metadataErrors)
        assertEquals(emptyList<Int>(), reports.artworkMismatches)
    }

    @Test
    fun `cancelled fetchNextTrack reports nothing`() = runTest {
        val started = CompletableDeferred<Unit>()
        val engine = MockEngine {
            started.complete(Unit)
            awaitCancellation()
        }
        val reports = Reports()
        val repository = repositoryOf(engine, reports)

        val job = launch { repository.fetchNextTrack(StreamRoute.DIRECT) }
        started.await()
        job.cancelAndJoin()

        assertEquals(emptyList<Pair<String, String>>(), reports.metadataErrors)
    }
}
