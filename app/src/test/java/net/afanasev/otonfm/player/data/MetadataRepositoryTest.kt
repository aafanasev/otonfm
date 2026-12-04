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
private const val RELAY = "https://relay.test"

private class Reports {
    /** source to type */
    val metadataErrors = mutableListOf<Pair<String, String>>()
    val artworkMismatches = mutableListOf<Int>()
}

/** With the relay off by default, as everywhere but Russia. */
private fun repositoryOf(
    engine: MockEngine,
    reports: Reports = Reports(),
    relayBaseUrl: String = "",
    relayFirst: Boolean = false,
) = MetadataRepository(
    stationId = STATION_ID,
    stationName = "Test FM",
    onFetchError = { source, type, _ -> reports.metadataErrors += source to type },
    onArtworkMismatch = { attempt, _, _ -> reports.artworkMismatches += attempt },
    httpClient = metadataHttpClient(engine),
    relayBaseUrl = { relayBaseUrl },
    relayFirst = { relayFirst },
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

        val artwork = repository.fetchArtworkUri("Now Playing")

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

        val artwork = repository.fetchArtworkUri("Expected Track")

        assertNull(artwork)
        assertEquals(listOf(1, 2, 3), reports.artworkMismatches)
    }

    @Test
    fun `fetchArtworkUri reports and swallows HTTP errors`() = runTest {
        val engine = MockEngine { respondError(HttpStatusCode.InternalServerError) }
        val reports = Reports()
        val repository = repositoryOf(engine, reports)

        val artwork = repository.fetchArtworkUri("Any Title")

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
            repositoryOf(MockEngine { throw error() }, reports).fetchNextTrack()
            assertEquals(listOf("next_track" to type), reports.metadataErrors)
        }
    }

    @Test
    fun `unparseable response reports parse`() = runTest {
        val engine = MockEngine { respond(content = "<html>", status = HttpStatusCode.OK, headers = jsonHeaders()) }
        val reports = Reports()

        assertNull(repositoryOf(engine, reports).fetchNextTrack())
        assertEquals(listOf("next_track" to "parse"), reports.metadataErrors)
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

        assertEquals("Upcoming Song", repository.fetchNextTrack())
    }

    @Test
    fun `fetchNextTrack reports and swallows errors`() = runTest {
        val engine = MockEngine { respondError(HttpStatusCode.InternalServerError) }
        val reports = Reports()
        val repository = repositoryOf(engine, reports)

        val nextTrack = repository.fetchNextTrack()

        assertNull(nextTrack)
        assertEquals(listOf("next_track" to "http_500"), reports.metadataErrors)
    }

    @Test
    fun `falls back to the relay when radio co fails, and stays on it`() = runTest {
        val hosts = mutableListOf<String>()
        val engine = MockEngine { request ->
            hosts += request.url.host
            if (request.url.host == "public.radio.co") throw java.net.UnknownHostException("public.radio.co")
            assertEquals("/next", request.url.encodedPath)
            assertEquals(USER_AGENT, request.headers[HttpHeaders.UserAgent])
            respond(content = """{"next_track":{"title":"Upcoming Song"}}""", headers = jsonHeaders())
        }
        val reports = Reports()
        val repository = repositoryOf(engine, reports, relayBaseUrl = RELAY)

        assertEquals("Upcoming Song", repository.fetchNextTrack())
        assertEquals("Upcoming Song", repository.fetchNextTrack())
        assertEquals(listOf("public.radio.co", "relay.test", "relay.test"), hosts)
        assertEquals(emptyList<Pair<String, String>>(), reports.metadataErrors)
    }

    @Test
    fun `with the relay off, doesn't fall back`() = runTest {
        val hosts = mutableListOf<String>()
        val engine = MockEngine { request ->
            hosts += request.url.host
            throw java.net.UnknownHostException(request.url.host)
        }
        val reports = Reports()

        assertNull(repositoryOf(engine, reports).fetchNextTrack())
        assertEquals(listOf("public.radio.co"), hosts)
        assertEquals(listOf("next_track" to "network"), reports.metadataErrors)
    }

    @Test
    fun `with relayFirst, starts on the relay`() = runTest {
        val hosts = mutableListOf<String>()
        val engine = MockEngine { request ->
            hosts += request.url.host
            respond(content = """{"next_track":{"title":"Upcoming Song"}}""", headers = jsonHeaders())
        }

        assertEquals("Upcoming Song", repositoryOf(engine, relayBaseUrl = RELAY, relayFirst = true).fetchNextTrack())
        assertEquals(listOf("relay.test"), hosts)
    }

    @Test
    fun `artwork from the relay loads through the relay`() = runTest {
        val engine = MockEngine { request ->
            if (request.url.host == "public.radio.co") throw java.net.SocketTimeoutException("timed out")
            respond(
                content = """{"current_track":{"title":"Now Playing","artwork_url_large":"https://images.radio.co/station_logos/a.jpg"}}""",
                headers = jsonHeaders(),
            )
        }

        val artwork = repositoryOf(engine, relayBaseUrl = RELAY).fetchArtworkUri("Now Playing")

        assertEquals("$RELAY/images/station_logos/a.jpg", artwork)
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

        val job = launch { repository.fetchArtworkUri("Any Title") }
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

        val job = launch { repository.fetchNextTrack() }
        started.await()
        job.cancelAndJoin()

        assertEquals(emptyList<Pair<String, String>>(), reports.metadataErrors)
    }
}
