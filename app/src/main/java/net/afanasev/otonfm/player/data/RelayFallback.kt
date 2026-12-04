package net.afanasev.otonfm.player.data

import net.afanasev.otonfm.BuildConfig

/** Our relay for radio.co, for listeners who can't reach radio.co, mainly in Russia. */
internal const val RELAY_BASE_URL = "https://relay.oton.fm"
internal const val RELAY_STREAM_URL = "$RELAY_BASE_URL/listen"

/** Sent to radio.co and the relay, so the relay's logs show which app listens. */
internal const val USER_AGENT = "OtonFM-Android/${BuildConfig.VERSION_NAME}"

/**
 * Chooses between radio.co and the relay for each request. A request goes first to whichever
 * answered last, radio.co at the start, and on failure at once to the other.
 *
 * With [untilAnswered], the first address counts as failed until it answers, so a request that
 * hangs past the caller's own timeout and is abandoned leaves the next one starting with the
 * other address. It suits only a caller that makes one request at a time, such as the player,
 * since concurrent requests would each see the other's mark.
 */
internal class RelayFallback(
    @PublishedApi internal val untilAnswered: Boolean = false,
) {

    @Volatile
    @PublishedApi
    internal var relayFirst = false

    /**
     * Runs [attempt] on the address tried first, and once more on the other if it throws an
     * exception that [canFallBack] accepts. Throws the last failure if both fail.
     */
    inline fun <T> request(canFallBack: (Exception) -> Boolean, attempt: (relay: Boolean) -> T): T {
        val relay = relayFirst
        if (untilAnswered) relayFirst = !relay
        val firstError = try {
            return attempt(relay).also { relayFirst = relay }
        } catch (e: Exception) {
            if (!canFallBack(e)) {
                relayFirst = relay
                throw e
            }
            e
        }
        relayFirst = !relay
        try {
            return attempt(!relay)
        } catch (e: Exception) {
            if (e !== firstError) e.addSuppressed(firstError)
            throw e
        }
    }

    /** Starts the next request with the other address, after [relay] answered but then failed. */
    fun failed(relay: Boolean) {
        relayFirst = !relay
    }
}
