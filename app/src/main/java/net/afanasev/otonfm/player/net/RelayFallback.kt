package net.afanasev.otonfm.player.net

import net.afanasev.otonfm.common.config.RemoteConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Response
import java.io.IOException

private const val STREAM_HOST = "s4.radio.co"
private const val API_HOST = "public.radio.co"
private const val IMAGES_HOST = "images.radio.co"

/**
 * Chooses between radio.co and our relay, which passes radio.co through, for every request to
 * a radio.co address that has a relay copy (see [relayCopy]). The relay is for listeners who
 * can't reach radio.co, in Russia. Elsewhere [relayBaseUrl] is empty, and requests go to
 * radio.co alone, with no fallback.
 *
 * The app shares one instance, in [Http], so the stream, the track data and the artwork share
 * one memory of the address that answered. Only [RelayInterceptor] calls it.
 *
 * - A request goes to the remembered address, or while nothing is remembered to the one
 *   [relayFirst] picks. If that fails, it goes once to the other.
 * - The address that answers is remembered until the process ends. A first attempt that fails
 *   points the memory at the other address. When both fail, the memory is cleared, so the next
 *   request starts in the [relayFirst] order.
 * - While the stream's first attempt waits for its headers, its address counts as failed. The
 *   player gives up on a stream that hangs by canceling it, so the next stream request starts on
 *   the other address. Track data and artwork have their own timeouts, which fail and fall back
 *   within the request, and a second attempt follows a real failure of the first, so neither
 *   moves the memory while it waits.
 * - A canceled request changes nothing more, whether the app canceled it or OkHttp's call timeout
 *   did.
 * - A stream that breaks off early ([brokeOff]) sends the next stream request to the other
 *   address, whatever the memory says. In Russia radio.co may answer small requests and cut off
 *   only the stream, so a track data answer from radio.co mustn't send the stream back there.
 *
 * @param relayBaseUrl the relay's address without a trailing slash, or empty when it's off.
 * Read for each request.
 * @param relayFirst whether to start with the relay. Read only while nothing is remembered.
 */
internal class RelayFallback(
    private val relayBaseUrl: () -> String = { RemoteConfig.relayBaseUrl },
    private val relayFirst: () -> Boolean = { RemoteConfig.relayFirst },
) {

    private val lock = Any()

    /** Whether the remembered address is the relay, or null when nothing is remembered. */
    private var remembered: Boolean? = null

    /** Whether the stream that broke off last came from the relay, until the next stream request. */
    private var streamBrokeOff: Boolean? = null

    /**
     * Sends a GET request for [url] through the relay rule. [attempt] makes one request to the
     * address it's given and returns its response, or throws an [IOException]. A response
     * counts as answered when its status is 2xx; any other is closed before the other address is
     * tried.
     *
     * When both fail, returns the last response, or throws the last exception, so callers still
     * see the HTTP status. An exception thrown while [isCanceled] is true is thrown at once,
     * with no second attempt and no failure recorded beyond the stream's mark while it waits.
     *
     * @return null when [url] has no relay copy or the relay is off: the caller sends the request
     * unchanged.
     */
    fun request(url: HttpUrl, isCanceled: () -> Boolean, attempt: (address: HttpUrl) -> Response): Response? {
        val relayUrl = relayCopy(url, relayBaseUrl()) ?: return null

        val first = synchronized(lock) {
            val brokeOff = if (isStream(url)) streamBrokeOff.also { streamBrokeOff = null } else null
            if (brokeOff != null) !brokeOff else remembered ?: relayFirst()
        }

        var lastError: IOException? = null
        for (relay in listOf(first, !first)) {
            val isFirst = relay == first
            // While the stream's first attempt waits, its address counts as failed (the hang rule).
            if (isFirst && isStream(url)) remember(!relay)
            val response = try {
                attempt(if (relay) relayUrl else url)
            } catch (e: IOException) {
                if (isCanceled()) throw e
                lastError?.let { if (it !== e) e.addSuppressed(it) }
                lastError = e
                if (isFirst) remember(!relay)
                continue
            }
            if (response.isSuccessful) {
                remember(relay)
                return response
            }
            if (isFirst) {
                response.close()
                lastError = null
                remember(!relay)
            } else {
                forget()
                return response
            }
        }
        forget()
        throw checkNotNull(lastError)
    }

    /**
     * Called when the stream from [address] ended or failed early, after its headers arrived.
     * The address counts as failed for the next request, and the next stream request starts
     * on the other address whatever the memory says by then.
     */
    fun brokeOff(address: HttpUrl) {
        val relay = !isRadioCo(address)
        synchronized(lock) {
            remembered = !relay
            streamBrokeOff = relay
        }
    }

    private fun remember(relay: Boolean) {
        synchronized(lock) { remembered = relay }
    }

    private fun forget() {
        synchronized(lock) { remembered = null }
    }
}

/** Whether [url] is the radio.co stream, the one request whose body is never read whole. */
internal fun isStream(url: HttpUrl): Boolean =
    url.host == STREAM_HOST && url.pathSegments.size == 2 && url.pathSegments[1] == "listen"

private fun isRadioCo(url: HttpUrl): Boolean = url.host == "radio.co" || url.host.endsWith(".radio.co")

/**
 * The relay's copy of the radio.co address [url], with its query string, or null when it has
 * none or [relayBaseUrl] is empty or malformed:
 *
 * | radio.co | Relay |
 * |---|---|
 * | `https://s4.radio.co/<station>/listen` | `<relay>/listen` |
 * | `https://public.radio.co/stations/<station>/status` | `<relay>/status` |
 * | `https://public.radio.co/stations/<station>/next` | `<relay>/next` |
 * | `https://images.radio.co/<path>` | `<relay>/images/<path>` |
 *
 * Other radio.co addresses have no copy, such as `media.radio.co` artwork, for which the relay
 * answers 403.
 */
internal fun relayCopy(url: HttpUrl, relayBaseUrl: String): HttpUrl? {
    if (relayBaseUrl.isEmpty()) return null
    val segments = url.pathSegments
    val path = when (url.host) {
        STREAM_HOST -> if (isStream(url)) "/listen" else null
        API_HOST -> if (segments.size == 3 && segments[0] == "stations" && segments[2] in setOf("status", "next")) {
            "/${segments[2]}"
        } else {
            null
        }
        IMAGES_HOST -> if (url.encodedPath != "/") "/images${url.encodedPath}" else null
        else -> null
    } ?: return null
    return "$relayBaseUrl$path".toHttpUrlOrNull()
        ?.newBuilder()
        ?.encodedQuery(url.encodedQuery)
        ?.build()
}
