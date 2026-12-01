package net.afanasev.otonfm.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayTest {

    @Test
    fun `the relay is remembered for 6 hours on the same network`() {
        val relay = RememberedRelay(at = 1_000, networkId = 7)
        assertTrue(relay.isValid(now = 1_000, currentNetworkId = 7))
        assertTrue(relay.isValid(now = 1_000 + RELAY_MEMORY_MS - 1, currentNetworkId = 7))
        assertFalse(relay.isValid(now = 1_000 + RELAY_MEMORY_MS, currentNetworkId = 7))
        assertFalse(relay.isValid(now = 2_000, currentNetworkId = 8))
        assertFalse(relay.isValid(now = 2_000, currentNetworkId = null))
    }

    @Test
    fun `a clock set back forgets the relay`() {
        assertFalse(RememberedRelay(at = 1_000, networkId = 7).isValid(now = 999, currentNetworkId = 7))
    }

    @Test
    fun `an empty or unusable address turns the relay off`() {
        assertEquals("https://relay.example.com", parseRelayBaseUrl(" https://relay.example.com/ "))
        for (value in listOf("", " ", "https://", "http://relay.example.com", "relay.example.com")) {
            assertEquals(value, null, parseRelayBaseUrl(value))
        }
    }
}
