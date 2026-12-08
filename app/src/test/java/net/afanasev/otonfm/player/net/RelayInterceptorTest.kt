package net.afanasev.otonfm.player.net

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

private const val RELAY = "https://relay.test"
private const val USER_AGENT = "OtonFM-Android/test"

private const val STREAM_URL = "https://s4.radio.co/sTest/listen"
private const val STATUS_URL = "https://public.radio.co/stations/sTest/status?v=1"
private const val ARTWORK_URL = "https://images.radio.co/station_logos/sTest.png?w=300"

/**
 * Stands for the network, behind [RelayInterceptor]: records each request and answers it with
 * [answer], so nothing leaves the test.
 */
private class FakeNetwork(var answer: (Interceptor.Chain) -> Response = { respond(it, 200, "ok") }) : Interceptor {
    val requests = mutableListOf<Request>()

    val asked get() = requests.map { it.url.toString() }

    override fun intercept(chain: Interceptor.Chain): Response {
        requests += chain.request()
        return answer(chain)
    }
}

private fun respond(chain: Interceptor.Chain, code: Int, body: String): Response =
    respond(chain, code, body.toResponseBody())

private fun respond(chain: Interceptor.Chain, code: Int, body: ResponseBody): Response =
    Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("")
        .body(body)
        .build()

private fun isRelay(chain: Interceptor.Chain) = chain.request().url.host == "relay.test"

private fun clientOf(
    network: Interceptor,
    relayBaseUrl: String = RELAY,
    relayFirst: Boolean = false,
    configure: OkHttpClient.Builder.() -> Unit = {},
): OkHttpClient {
    val fallback = RelayFallback(relayBaseUrl = { relayBaseUrl }, relayFirst = { relayFirst })
    return OkHttpClient.Builder()
        .addInterceptor(RelayInterceptor(fallback, USER_AGENT))
        .addInterceptor(network)
        .apply(configure)
        .build()
}

private fun get(client: OkHttpClient, url: String): String =
    client.newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }

/** A body of [size] bytes that then fails with [error], or ends when it's null. */
private fun bodyOf(size: Long, error: (() -> IOException)? = null): ResponseBody {
    val bytes = Buffer().write(ByteArray(size.toInt()))
    val source = object : Source by bytes {
        override fun read(sink: Buffer, byteCount: Long): Long {
            val read = bytes.read(sink, byteCount)
            if (read == -1L && error != null) throw error()
            return read
        }
    }
    return source.buffer().asResponseBody(null, -1)
}

class RelayInterceptorTest {

    @Test
    fun `maps each radio co address to the relay, keeping the query`() {
        val network = FakeNetwork()
        val client = clientOf(network, relayFirst = true)

        get(client, STATUS_URL)
        get(client, "https://public.radio.co/stations/sTest/next?v=2")
        get(client, ARTWORK_URL)
        get(client, STREAM_URL)

        assertEquals(
            listOf(
                "$RELAY/status?v=1",
                "$RELAY/next?v=2",
                "$RELAY/images/station_logos/sTest.png?w=300",
                "$RELAY/listen",
            ),
            network.asked,
        )
    }

    @Test
    fun `leaves other addresses untouched`() {
        val network = FakeNetwork { respond(it, 503, "") }
        val client = clientOf(network, relayFirst = true)
        val urls = listOf(
            "https://media.radio.co/artwork.jpg",
            "https://public.radio.co/stations/sTest/history",
            "https://s4.radio.co/sTest/other",
            "https://example.com/stations/sTest/status",
        )

        urls.forEach { get(client, it) }

        assertEquals(urls, network.asked)
        assertTrue(network.requests.all { it.header("User-Agent") == null })
    }

    @Test
    fun `with the relay off, leaves radio co requests untouched`() {
        val network = FakeNetwork { respond(it, 503, "") }
        val client = clientOf(network, relayBaseUrl = "", relayFirst = true)

        val code = client.newCall(Request.Builder().url(STATUS_URL).build()).execute().use { it.code }

        assertEquals(503, code)
        assertEquals(listOf(STATUS_URL), network.asked)
        assertNull(network.requests.single().header("User-Agent"))
    }

    @Test
    fun `a non-2xx status falls back, and the caller gets the other address's answer`() {
        val network = FakeNetwork { if (isRelay(it)) respond(it, 200, "relay") else respond(it, 503, "") }
        val client = clientOf(network)

        assertEquals("relay", get(client, STATUS_URL))
        assertEquals("relay", get(client, STATUS_URL))
        assertEquals(listOf(STATUS_URL, "$RELAY/status?v=1", "$RELAY/status?v=1"), network.asked)
    }

    @Test
    fun `when both answer non-2xx, the caller gets the last status`() {
        val network = FakeNetwork { respond(it, if (isRelay(it)) 502 else 503, "") }
        val client = clientOf(network)

        val code = client.newCall(Request.Builder().url(STATUS_URL).build()).execute().use { it.code }

        assertEquals(502, code)
        assertEquals(2, network.requests.size)
    }

    @Test
    fun `when both fail, the caller gets the last attempt's own exception`() {
        val relayDown = IOException("relay is down")
        val network = FakeNetwork { throw if (isRelay(it)) relayDown else IOException("radio.co is down") }
        val client = clientOf(network)

        val error = assertThrows(IOException::class.java) { get(client, STATUS_URL) }

        assertEquals(relayDown, error)
    }

    @Test
    fun `doesn't retry requests other than GET`() {
        val network = FakeNetwork { respond(it, 503, "") }
        val client = clientOf(network)
        val post = Request.Builder().url(STATUS_URL).post("x".toRequestBody()).build()

        val code = client.newCall(post).execute().use { it.code }

        assertEquals(503, code)
        assertEquals(listOf(STATUS_URL), network.asked)
    }

    @Test
    fun `a canceled call isn't retried`() {
        val network = FakeNetwork {
            it.call().cancel()
            throw IOException("Canceled")
        }
        val client = clientOf(network)

        assertThrows(IOException::class.java) { get(client, STATUS_URL) }
        assertEquals(listOf(STATUS_URL), network.asked)
    }

    @Test
    fun `a canceled artwork request on the relay doesn't send the next stream request to radio co`() {
        var cancel = false
        val network = FakeNetwork {
            when {
                !isRelay(it) -> respond(it, 503, "")
                cancel -> {
                    it.call().cancel()
                    throw IOException("Canceled")
                }
                else -> respond(it, 200, "relay")
            }
        }
        val client = clientOf(network)
        get(client, STATUS_URL)

        cancel = true
        assertThrows(IOException::class.java) { get(client, ARTWORK_URL) }
        cancel = false

        assertEquals("relay", get(client, STREAM_URL))
        assertEquals(
            listOf(STATUS_URL, "$RELAY/status?v=1", "$RELAY/images/station_logos/sTest.png?w=300", "$RELAY/listen"),
            network.asked,
        )
    }

    @Test
    fun `sets the User-Agent on requests to radio co and the relay`() {
        val network = FakeNetwork { if (isRelay(it)) respond(it, 200, "relay") else respond(it, 503, "") }
        val client = clientOf(network)

        client.newCall(Request.Builder().url(STATUS_URL).header("User-Agent", "okhttp").build()).execute().close()

        assertEquals(listOf(USER_AGENT, USER_AGENT), network.requests.map { it.header("User-Agent") })
    }

    @Test
    fun `a stream that ends within 256 KB sends the next stream request to the other address`() {
        val network = FakeNetwork { respond(it, 200, bodyOf(16 * 1024L)) }
        val client = clientOf(network)

        get(client, STREAM_URL)
        get(client, STREAM_URL)

        assertEquals(listOf(STREAM_URL, "$RELAY/listen"), network.asked)
    }

    @Test
    fun `a stream that fails within 256 KB sends the next stream request to the other address`() {
        val network = FakeNetwork { respond(it, 200, bodyOf(16 * 1024L) { IOException("reset") }) }
        val client = clientOf(network)

        assertThrows(IOException::class.java) { get(client, STREAM_URL) }
        assertThrows(IOException::class.java) { get(client, STREAM_URL) }

        assertEquals(listOf(STREAM_URL, "$RELAY/listen"), network.asked)
    }

    @Test
    fun `a stream that ends after 256 KB stays on its address`() {
        val network = FakeNetwork { respond(it, 200, bodyOf(MIN_WORKING_STREAM_BYTES)) }
        val client = clientOf(network)

        get(client, STREAM_URL)
        get(client, STREAM_URL)

        assertEquals(listOf(STREAM_URL, STREAM_URL), network.asked)
    }

    @Test
    fun `a stream that fails because it was canceled stays on its address`() {
        lateinit var chain: Interceptor.Chain
        val network = FakeNetwork {
            chain = it
            respond(it, 200, bodyOf(16 * 1024L) { chain.call().cancel(); IOException("Canceled") })
        }
        val client = clientOf(network)

        assertThrows(IOException::class.java) { get(client, STREAM_URL) }
        assertThrows(IOException::class.java) { get(client, STREAM_URL) }

        assertEquals(listOf(STREAM_URL, STREAM_URL), network.asked)
    }

    @Test
    fun `a short JSON body doesn't count as a cut-off`() {
        val network = FakeNetwork { respond(it, 200, """{"status":"online"}""") }
        val client = clientOf(network)

        get(client, STATUS_URL)
        get(client, STREAM_URL)

        assertEquals(listOf(STATUS_URL, STREAM_URL), network.asked)
    }

    @Test
    fun `an error while reading track data or artwork falls back before the call returns`() {
        val network = FakeNetwork {
            if (isRelay(it)) respond(it, 200, "relay") else respond(it, 200, bodyOf(1024L) { IOException("reset") })
        }
        val client = clientOf(network)

        assertEquals("relay", get(client, ARTWORK_URL))
        assertEquals("relay", get(client, STATUS_URL))
        assertEquals(listOf(ARTWORK_URL, "$RELAY/images/station_logos/sTest.png?w=300", "$RELAY/status?v=1"), network.asked)
    }
}

/** Timing cases against real sockets: radio.co and the relay are each a [MockWebServer]. */
class RelayInterceptorTimingTest {

    private val radioCo = MockWebServer()
    private val relay = MockWebServer()

    @Before
    fun setUp() {
        radioCo.start()
        relay.start()
    }

    @After
    fun tearDown() {
        radioCo.close()
        relay.close()
    }

    /** Sends radio.co's addresses to [radioCo], after [RelayInterceptor] has chosen them. */
    private val toRadioCo = Interceptor { chain ->
        val url = chain.request().url
        if (!url.host.endsWith(".radio.co")) return@Interceptor chain.proceed(chain.request())
        val local = url.newBuilder().scheme("http").host(radioCo.hostName).port(radioCo.port).build()
        chain.proceed(chain.request().newBuilder().url(local).build())
    }

    /** @param callTimeoutMs longer for the tests that move megabytes, so a slow machine has time. */
    private fun client(relayOn: Boolean = true, callTimeoutMs: Long = 800): OkHttpClient =
        clientOf(toRadioCo, relayBaseUrl = if (relayOn) relay.url("").toString().removeSuffix("/") else "") {
            connectTimeout(1, TimeUnit.SECONDS)
            readTimeout(200, TimeUnit.MILLISECONDS)
            callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
        }

    /** 2000 bytes, of which only the first half arrives before the read timeout. */
    private fun stallingHalfway(): MockResponse = MockResponse.Builder()
        .body("x".repeat(2000))
        .throttleBody(1000, 1, TimeUnit.SECONDS)
        .build()

    /** 10 bytes every 50 ms: never long enough apart for the read timeout. */
    private fun tricklingIn(): MockResponse = MockResponse.Builder()
        .body("x".repeat(1000))
        .throttleBody(10, 50, TimeUnit.MILLISECONDS)
        .build()

    @Test
    fun `track data whose body stalls halfway falls back to the relay's complete body`() {
        radioCo.enqueue(stallingHalfway())
        relay.enqueue(MockResponse.Builder().body("""{"status":"relay"}""").build())

        assertEquals("""{"status":"relay"}""", get(client(), STATUS_URL))
        assertEquals("/status?v=1", relay.takeRequest().target)
    }

    @Test
    fun `artwork whose body stalls halfway falls back to the relay's complete body`() {
        val image = "p".repeat(5000)
        radioCo.enqueue(stallingHalfway())
        relay.enqueue(MockResponse.Builder().body(image).build())

        assertEquals(image, get(client(), ARTWORK_URL))
        assertEquals("/images/station_logos/sTest.png?w=300", relay.takeRequest().target)
    }

    @Test
    fun `with the relay off, track data that trickles in fails at the call timeout`() {
        radioCo.enqueue(tricklingIn())

        val error = assertThrows(InterruptedIOException::class.java) { get(client(relayOn = false), STATUS_URL) }

        assertEquals("timeout", error.message)
    }

    @Test
    fun `with the relay on, track data that trickles in fails at the call timeout, and the next request starts on radio co again`() {
        val client = client()
        radioCo.enqueue(tricklingIn())

        val error = assertThrows(InterruptedIOException::class.java) { get(client, STATUS_URL) }

        assertEquals("timeout", error.message)
        assertEquals(0, relay.requestCount)

        // The call timeout cancels the call, and a canceled request changes nothing.
        radioCo.enqueue(MockResponse.Builder().body("radio.co").build())
        assertEquals("radio.co", get(client, STATUS_URL))
        assertEquals(0, relay.requestCount)
    }

    @Test
    fun `artwork larger than the limit reaches the caller whole, without falling back`() {
        val image = Random(1).nextBytes(MAX_HELD_BODY_BYTES.toInt() + 100_000)
        radioCo.enqueue(MockResponse.Builder().chunkedBody(Buffer().write(image), 64 * 1024).build())

        val bytes = client(callTimeoutMs = 10_000).newCall(Request.Builder().url(ARTWORK_URL).build()).execute().use {
            assertNull(it.header("Content-Length"))
            it.body.bytes()
        }

        assertTrue(image.contentEquals(bytes))
        assertEquals(0, relay.requestCount)
    }

    @Test
    fun `artwork larger than the limit has answered, so a stall after the limit reaches the caller`() {
        val size = MAX_HELD_BODY_BYTES + 100_000
        radioCo.enqueue(
            MockResponse.Builder()
                .body(Buffer().write(ByteArray(size.toInt())))
                .throttleBody(MAX_HELD_BODY_BYTES + 1000, 1, TimeUnit.SECONDS)
                .build(),
        )
        relay.enqueue(MockResponse.Builder().body("relay").build())

        assertThrows(IOException::class.java) { get(client(callTimeoutMs = 10_000), ARTWORK_URL) }
        assertEquals(0, relay.requestCount)
    }

    @Test
    fun `artwork just under the limit is still read whole, and falls back when it stalls`() {
        val size = MAX_HELD_BODY_BYTES - 1
        radioCo.enqueue(
            MockResponse.Builder()
                .body(Buffer().write(ByteArray(size.toInt())))
                .throttleBody(size - 1000, 1, TimeUnit.SECONDS)
                .build(),
        )
        relay.enqueue(MockResponse.Builder().body("relay").build())

        assertEquals("relay", get(client(callTimeoutMs = 10_000), ARTWORK_URL))
        assertEquals(1, relay.requestCount)
    }
}
