package net.afanasev.otonfm.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

private const val RADIO_CO = "radio.co"
private const val RELAY = "relay"

/** Answers from each address that isn't down, and records the addresses it was asked. */
private class Servers(var down: Set<String> = emptySet()) {
    val asked = mutableListOf<String>()

    fun get(relay: Boolean): String {
        val address = if (relay) RELAY else RADIO_CO
        asked += address
        if (address in down) throw IOException("$address is down")
        return address
    }
}

private fun RelayFallback.get(servers: Servers): String =
    request(canFallBack = { it is IOException }) { relay -> servers.get(relay) }

class RelayFallbackTest {

    @Test
    fun `starts with radio co`() {
        val servers = Servers()

        assertEquals(RADIO_CO, RelayFallback().get(servers))
        assertEquals(listOf(RADIO_CO), servers.asked)
    }

    @Test
    fun `falls back to the relay at once and stays on it`() {
        val servers = Servers(down = setOf(RADIO_CO))
        val fallback = RelayFallback()

        assertEquals(RELAY, fallback.get(servers))
        assertEquals(RELAY, fallback.get(servers))
        assertEquals(listOf(RADIO_CO, RELAY, RELAY), servers.asked)
    }

    @Test
    fun `returns to radio co when the relay fails`() {
        val servers = Servers(down = setOf(RADIO_CO))
        val fallback = RelayFallback()
        fallback.get(servers)
        servers.down = setOf(RELAY)
        servers.asked.clear()

        assertEquals(RADIO_CO, fallback.get(servers))
        assertEquals(RADIO_CO, fallback.get(servers))
        assertEquals(listOf(RELAY, RADIO_CO, RADIO_CO), servers.asked)
    }

    @Test
    fun `when both fail, throws the last failure and starts the next request with the other`() {
        val servers = Servers(down = setOf(RADIO_CO, RELAY))
        val fallback = RelayFallback()

        val error = assertThrows(IOException::class.java) { fallback.get(servers) }
        assertEquals("$RELAY is down", error.message)
        assertEquals("$RADIO_CO is down", error.suppressed.single().message)

        assertThrows(IOException::class.java) { fallback.get(servers) }
        assertEquals(listOf(RADIO_CO, RELAY, RELAY, RADIO_CO), servers.asked)
    }

    @Test
    fun `after an answer fails, the next request starts with the other address`() {
        val servers = Servers()
        val fallback = RelayFallback()
        fallback.get(servers)

        fallback.failed(relay = false)

        assertEquals(RELAY, fallback.get(servers))
        assertEquals(listOf(RADIO_CO, RELAY), servers.asked)
    }

    @Test
    fun `an error it can't fall back on is thrown at once and changes nothing`() {
        val fallback = RelayFallback(untilAnswered = true)
        val cancelled = IllegalStateException("cancelled")
        val servers = Servers()

        val error = assertThrows(IllegalStateException::class.java) {
            fallback.request(canFallBack = { it is IOException }) { throw cancelled }
        }

        assertSame(cancelled, error)
        assertEquals(RADIO_CO, fallback.get(servers))
        assertEquals(listOf(RADIO_CO), servers.asked)
    }

    @Test
    fun `with untilAnswered, a request made while another hangs starts with the other address`() {
        val fallback = RelayFallback(untilAnswered = true)
        val servers = Servers()

        // The outer request stands for one the player abandoned; it hasn't answered yet.
        val next = fallback.request(canFallBack = { false }) { fallback.get(servers) }

        assertEquals(RELAY, next)
    }

    @Test
    fun `without untilAnswered, a request made while another runs starts where the last answer was`() {
        val fallback = RelayFallback()
        val servers = Servers()

        val next = fallback.request(canFallBack = { false }) { fallback.get(servers) }

        assertEquals(RADIO_CO, next)
    }
}
