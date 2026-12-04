package net.afanasev.otonfm.player.data

import net.afanasev.otonfm.BuildConfig

/** Sent to radio.co and the relay, so the relay's logs show which app listens. */
internal const val USER_AGENT = "OtonFM-Android/${BuildConfig.VERSION_NAME}"

/**
 * Chooses radio.co or our relay, which passes radio.co through, for each request. The relay is
 * for listeners who can't reach radio.co, in Russia. Elsewhere [relayBaseUrl] is empty, and
 * requests go to radio.co alone, with no fallback.
 *
 * With the relay on, a request goes first to whichever address answered last, and on failure
 * at once to the other. Until one has answered or failed, [relayFirst] picks the first.
 *
 * With [untilAnswered], the first address counts as failed until it answers, so a request that
 * hangs past the caller's own timeout and is abandoned leaves the next one starting with the
 * other address. It suits only a caller that makes one request at a time, such as the player,
 * since concurrent requests would each see the other's mark.
 *
 * @param relayBaseUrl the relay's address, or empty when it's off. Read for each request.
 * @param relayFirst whether to start with the relay. Read for each request until an address has
 * answered or failed, so a change usually applies from the next app start.
 */
internal class RelayFallback(
    @PublishedApi internal val relayBaseUrl: () -> String,
    @PublishedApi internal val relayFirst: () -> Boolean,
    @PublishedApi internal val untilAnswered: Boolean = false,
) {

    /** Whether to start with the relay, once an address has answered or failed. */
    @Volatile
    @PublishedApi
    internal var startWithRelay: Boolean? = null

    /**
     * Runs [attempt] with the relay's address, or with null for radio.co. With the relay on, it
     * runs once more with the other address if the first throws an exception that
     * [canFallBack] accepts. Throws the last failure if both fail.
     */
    inline fun <T> request(canFallBack: (Exception) -> Boolean, attempt: (relayBaseUrl: String?) -> T): T {
        val baseUrl = relayBaseUrl()
        if (baseUrl.isEmpty()) return attempt(null)

        val previous = startWithRelay
        val relay = previous ?: relayFirst()
        if (untilAnswered) startWithRelay = !relay
        val firstError = try {
            return attempt(if (relay) baseUrl else null).also { startWithRelay = relay }
        } catch (e: Exception) {
            if (!canFallBack(e)) {
                startWithRelay = previous
                throw e
            }
            e
        }
        startWithRelay = !relay
        try {
            return attempt(if (relay) null else baseUrl)
        } catch (e: Exception) {
            if (e !== firstError) e.addSuppressed(firstError)
            throw e
        }
    }

    /** Starts the next request with the other address, after [relay] answered but then failed. */
    fun failed(relay: Boolean) {
        startWithRelay = !relay
    }
}
