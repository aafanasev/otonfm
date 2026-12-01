package net.afanasev.otonfm.player.data

import android.content.SharedPreferences
import androidx.core.content.edit

private const val KEY_AT = "relay_at"
private const val KEY_NETWORK = "relay_network"
internal const val RELAY_MEMORY_MS = 6 * 60 * 60 * 1_000L

/**
 * Remembers that only the relay played, so the next plays start from it instead of waiting for
 * radio.co to time out. It holds for 6 hours on the same network connection, and survives an app
 * restart.
 *
 * Preferences rather than DataStore, because the first play needs the answer synchronously.
 *
 * @param now wall-clock time, which keeps counting while the app isn't running
 * @param networkId identifies the current network connection (Wi-Fi, mobile, VPN); null offline
 */
internal class RelayMemory(
    private val preferences: SharedPreferences,
    private val now: () -> Long,
    private val networkId: () -> Long?,
) {
    private var remembered: RememberedRelay? =
        if (preferences.contains(KEY_AT)) {
            RememberedRelay(preferences.getLong(KEY_AT, 0), preferences.getLong(KEY_NETWORK, 0))
        } else {
            null
        }

    val startRoute: StreamRoute
        get() = if (remembered?.isValid(now(), networkId()) == true) StreamRoute.RELAY else StreamRoute.DIRECT

    /** [route] is the one that played after the other failed. */
    fun remember(route: StreamRoute) {
        val network = networkId()
        val relay = if (route == StreamRoute.RELAY && network != null) RememberedRelay(now(), network) else null
        if (relay == remembered) return
        remembered = relay
        preferences.edit {
            if (relay != null) {
                putLong(KEY_AT, relay.at)
                putLong(KEY_NETWORK, relay.networkId)
            } else {
                clear()
            }
        }
    }
}

internal data class RememberedRelay(val at: Long, val networkId: Long) {
    /** A clock set back to before [at] counts as expired. */
    fun isValid(now: Long, currentNetworkId: Long?): Boolean =
        now - at in 0 until RELAY_MEMORY_MS && networkId == currentNetworkId
}
