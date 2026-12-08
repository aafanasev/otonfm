package net.afanasev.otonfm.player.net

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private const val RADIO_CO = "radio.co"
private const val RELAY = "https://relay.test"

private val STREAM = "https://s4.radio.co/sTest/listen".toHttpUrl()
private val STATUS = "https://public.radio.co/stations/sTest/status?v=1".toHttpUrl()
private val ARTWORK = "https://images.radio.co/station_logos/sTest.png".toHttpUrl()

/**
 * Answers from each address that isn't down, and records the addresses it was asked: [RADIO_CO]
 * or [RELAY]. A down address throws, or answers with [downStatus] when it's set.
 */
private class Servers(var down: Set<String> = emptySet(), val downStatus: Int? = null) {
    val asked = mutableListOf<String>()
    val closed = mutableListOf<String>()

    fun get(address: HttpUrl): Response {
        val name = nameOf(address)
        asked += name
        if (name in down && downStatus == null) throw IOException("$name is down")
        val code = if (name in down) checkNotNull(downStatus) else 200
        return Response.Builder()
            .request(Request.Builder().url(address).build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(name)
            .body(bodyOf(name))
            .build()
    }

    /** A body that records when it's closed. */
    private fun bodyOf(name: String) = object : ForwardingSource(Buffer().writeUtf8(name)) {
        override fun close() {
            closed += name
            super.close()
        }
    }.buffer().asResponseBody()
}

/** Requests [url] from [servers] and returns the name of the address that answered. */
private fun get(fallback: RelayFallback, servers: Servers, url: HttpUrl = STATUS): String =
    checkNotNull(fallback.request(url, isCanceled = { false }, attempt = servers::get)).message

private fun fallback(relayFirst: Boolean = false) =
    RelayFallback(relayBaseUrl = { RELAY }, relayFirst = { relayFirst })

class RelayFallbackTest {

    @Test
    fun `starts with radio co`() {
        val servers = Servers()

        assertEquals(RADIO_CO, get(fallback(), servers))
        assertEquals(listOf(RADIO_CO), servers.asked)
    }

    @Test
    fun `with relayFirst, starts with the relay`() {
        val servers = Servers()

        assertEquals(RELAY, get(fallback(relayFirst = true), servers))
        assertEquals(listOf(RELAY), servers.asked)
    }

    @Test
    fun `with the relay off, leaves the request to the caller`() {
        val fallback = RelayFallback(relayBaseUrl = { "" }, relayFirst = { true })

        assertNull(fallback.request(STATUS, isCanceled = { false }) { error("asked $it") })
    }

    @Test
    fun `leaves addresses without a relay copy to the caller`() {
        val url = "https://media.radio.co/artwork.jpg".toHttpUrl()

        assertNull(fallback().request(url, isCanceled = { false }) { error("asked $it") })
    }

    @Test
    fun `turning the relay off applies to the next request`() {
        val servers = Servers(down = setOf(RADIO_CO))
        var relayBaseUrl = RELAY
        val fallback = RelayFallback(relayBaseUrl = { relayBaseUrl }, relayFirst = { false })
        get(fallback, servers)

        relayBaseUrl = ""

        assertNull(fallback.request(STATUS, isCanceled = { false }, attempt = servers::get))
        assertEquals(listOf(RADIO_CO, RELAY), servers.asked)
    }

    @Test
    fun `a changed relay address applies to the next request`() {
        var relayBaseUrl = RELAY
        val fallback = RelayFallback(relayBaseUrl = { relayBaseUrl }, relayFirst = { true })
        val asked = mutableListOf<HttpUrl>()
        val attempt = { address: HttpUrl -> Servers().get(address).also { asked += address } }
        fallback.request(STATUS, isCanceled = { false }, attempt = attempt)

        relayBaseUrl = "https://relay2.test"
        fallback.request(STATUS, isCanceled = { false }, attempt = attempt)

        assertEquals(listOf("https://relay.test/status?v=1", "https://relay2.test/status?v=1"), asked.map { it.toString() })
    }

    @Test
    fun `falls back to the relay at once and stays on it`() {
        val servers = Servers(down = setOf(RADIO_CO))
        val fallback = fallback()

        assertEquals(RELAY, get(fallback, servers))
        assertEquals(RELAY, get(fallback, servers, STREAM))
        assertEquals(listOf(RADIO_CO, RELAY, RELAY), servers.asked)
    }

    @Test
    fun `with relayFirst, falls back to radio co at once and stays on it`() {
        val servers = Servers(down = setOf(RELAY))
        val fallback = fallback(relayFirst = true)

        assertEquals(RADIO_CO, get(fallback, servers))
        assertEquals(RADIO_CO, get(fallback, servers))
        assertEquals(listOf(RELAY, RADIO_CO, RADIO_CO), servers.asked)
    }

    @Test
    fun `returns to radio co when the relay fails`() {
        val servers = Servers(down = setOf(RADIO_CO))
        val fallback = fallback()
        get(fallback, servers)
        servers.down = setOf(RELAY)
        servers.asked.clear()

        assertEquals(RADIO_CO, get(fallback, servers))
        assertEquals(RADIO_CO, get(fallback, servers))
        assertEquals(listOf(RELAY, RADIO_CO, RADIO_CO), servers.asked)
    }

    @Test
    fun `a changed relayFirst applies only once nothing is remembered`() {
        var relayFirst = false
        val servers = Servers()
        val fallback = RelayFallback(relayBaseUrl = { RELAY }, relayFirst = { relayFirst })
        get(fallback, servers)

        relayFirst = true

        assertEquals(RADIO_CO, get(fallback, servers))
    }

    @Test
    fun `when both fail, throws the last failure and clears the memory`() {
        val servers = Servers(down = setOf(RADIO_CO, RELAY))
        val fallback = fallback()

        val error = assertThrows(IOException::class.java) { get(fallback, servers) }
        assertEquals("$RELAY is down", error.message)
        assertEquals("$RADIO_CO is down", error.suppressed.single().message)

        assertThrows(IOException::class.java) { get(fallback, servers) }
        // The second request starts in the relayFirst order again, not with the relay.
        assertEquals(listOf(RADIO_CO, RELAY, RADIO_CO, RELAY), servers.asked)
    }

    @Test
    fun `a non-2xx status counts as failing, and is closed before the other address is tried`() {
        val servers = Servers(down = setOf(RADIO_CO), downStatus = 503)

        assertEquals(RELAY, get(fallback(), servers))
        assertEquals(listOf(RADIO_CO, RELAY), servers.asked)
        assertEquals(listOf(RADIO_CO), servers.closed)
    }

    @Test
    fun `when both answer non-2xx, returns the last response and clears the memory`() {
        val servers = Servers(down = setOf(RADIO_CO, RELAY), downStatus = 503)
        val fallback = fallback(relayFirst = true)

        val response = checkNotNull(fallback.request(STATUS, isCanceled = { false }, attempt = servers::get))

        assertEquals(503, response.code)
        assertEquals(RADIO_CO, response.message)
        servers.down = emptySet()
        assertEquals(RELAY, get(fallback, servers))
    }

    @Test
    fun `a request made while the stream's first attempt waits starts with the other address`() {
        val fallback = fallback()
        val servers = Servers()

        // The outer request stands for a stream that hangs and is abandoned: it hasn't answered yet.
        var inner: String? = null
        get(fallback, Servers(), STREAM) {
            inner = get(fallback, servers)
        }

        assertEquals(RELAY, inner)
    }

    @Test
    fun `a stream whose first attempt is canceled leaves the next request starting with the other address`() {
        val servers = Servers()
        val fallback = fallback()

        assertThrows(IOException::class.java) { cancelWhenAsked(fallback, STREAM) { true } }

        assertEquals(RELAY, get(fallback, servers, STREAM))
        assertEquals(listOf(RELAY), servers.asked)
    }

    @Test
    fun `a request made while track data waits starts with the remembered address`() {
        val fallback = fallback()

        var inner: String? = null
        get(fallback, Servers(), STATUS) {
            inner = get(fallback, Servers(), STREAM)
        }

        assertEquals(RADIO_CO, inner)
    }

    @Test
    fun `a request made while the second attempt waits starts with that attempt's address`() {
        val fallback = fallback()

        var inner: String? = null
        get(fallback, Servers(down = setOf(RADIO_CO)), STREAM) {
            if (it == RELAY) inner = get(fallback, Servers(), STREAM)
        }

        assertEquals(RELAY, inner)
    }

    @Test
    fun `when the stream's second attempt is canceled, the next stream request starts on it`() {
        // Codex's scenario: radio.co's stream times out, then the watchdog cancels the relay's.
        val servers = Servers()
        val fallback = fallback()

        assertThrows(IOException::class.java) { cancelWhenAsked(fallback, STREAM) { it == RELAY } }

        assertEquals(RELAY, get(fallback, servers, STREAM))
        assertEquals(listOf(RELAY), servers.asked)
    }

    @Test
    fun `when track data's first attempt fails and the second is canceled, the next request starts on the second`() {
        val servers = Servers()
        val fallback = fallback()

        assertThrows(IOException::class.java) { cancelWhenAsked(fallback, STATUS) { it == RELAY } }

        assertEquals(RELAY, get(fallback, servers))
        assertEquals(listOf(RELAY), servers.asked)
    }

    @Test
    fun `a canceled artwork request leaves the memory unchanged`() {
        // Codex's scenario: a track change cancels the artwork download while on the relay.
        val servers = Servers(down = setOf(RADIO_CO))
        val fallback = fallback()
        get(fallback, servers)
        servers.asked.clear()

        assertThrows(IOException::class.java) { cancelWhenAsked(fallback, ARTWORK) { true } }

        assertEquals(RELAY, get(fallback, servers, STREAM))
        assertEquals(RELAY, get(fallback, servers))
        assertEquals(listOf(RELAY, RELAY), servers.asked)
    }

    @Test
    fun `a canceled track data request leaves the memory unchanged`() {
        val servers = Servers()
        val fallback = fallback()

        assertThrows(IOException::class.java) { cancelWhenAsked(fallback, STATUS) { true } }

        assertEquals(RADIO_CO, get(fallback, servers, STREAM))
        assertEquals(listOf(RADIO_CO), servers.asked)
    }

    @Test
    fun `a canceled request is thrown at once without trying the other address`() {
        val fallback = fallback()
        val canceled = IOException("Canceled")
        var asked = 0

        val error = assertThrows(IOException::class.java) {
            fallback.request(STATUS, isCanceled = { true }) {
                asked++
                throw canceled
            }
        }

        assertSame(canceled, error)
        assertEquals(1, asked)
    }

    @Test
    fun `after the stream breaks off, the next request starts with the other address`() {
        val servers = Servers()
        val fallback = fallback()
        get(fallback, servers, STREAM)

        fallback.brokeOff(STREAM)

        assertEquals(RELAY, get(fallback, servers, STREAM))
        assertEquals(listOf(RADIO_CO, RELAY), servers.asked)
    }

    @Test
    fun `after the relay's stream breaks off, the next stream starts on radio co`() {
        val servers = Servers()
        val fallback = fallback(relayFirst = true)
        get(fallback, servers, STREAM)

        fallback.brokeOff("$RELAY/listen".toHttpUrl())

        assertEquals(RADIO_CO, get(fallback, servers, STREAM))
    }

    @Test
    fun `track data answered by radio co after a stream cut-off doesn't send the stream back there`() {
        val servers = Servers()
        val fallback = fallback()
        get(fallback, servers, STREAM)

        // Track data starts on radio.co before the stream breaks off there, and answers after.
        get(fallback, Servers(), STATUS) {
            fallback.brokeOff(STREAM)
        }

        assertEquals(RELAY, get(fallback, servers, STREAM))
        assertEquals(listOf(RADIO_CO, RELAY), servers.asked)
    }

    @Test
    fun `the cut-off counts only for the next stream request`() {
        val servers = Servers()
        val fallback = fallback()
        get(fallback, servers, STREAM)
        fallback.brokeOff(STREAM)
        get(fallback, servers, STREAM)
        servers.down = setOf(RELAY)

        // The relay's stream fails; radio.co then answers it and is remembered again.
        assertEquals(RADIO_CO, get(fallback, servers, STREAM))
        assertEquals(RADIO_CO, get(fallback, servers, STREAM))
        assertTrue(servers.asked.takeLast(2).all { it == RADIO_CO })
    }
}

/**
 * Like [get], but runs [during] while each attempt waits for its answer, with the name of the
 * address it's waiting for.
 */
private fun get(fallback: RelayFallback, servers: Servers, url: HttpUrl, during: (String) -> Unit): String =
    checkNotNull(
        fallback.request(url, isCanceled = { false }) { address ->
            during(nameOf(address))
            servers.get(address)
        },
    ).message

/**
 * Requests [url], failing each attempt with an [IOException]. The call is canceled while the
 * attempt waits on an address for which [cancel] is true, as when the player stops the stream.
 */
private fun cancelWhenAsked(fallback: RelayFallback, url: HttpUrl, cancel: (String) -> Boolean): Response? {
    var canceled = false
    return fallback.request(url, isCanceled = { canceled }) { address ->
        val name = nameOf(address)
        if (cancel(name)) canceled = true
        throw IOException(if (canceled) "Canceled" else "$name is down")
    }
}

private fun nameOf(address: HttpUrl): String = if (address.host.endsWith(".radio.co")) RADIO_CO else RELAY
