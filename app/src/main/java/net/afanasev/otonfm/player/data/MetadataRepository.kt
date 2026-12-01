package net.afanasev.otonfm.player.data

import io.ktor.client.HttpClient
import io.ktor.client.call.NoTransformationFoundException
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.android.Android
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.serialization.ContentConvertException
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.SocketTimeoutException

private const val TIMEOUT_MS = 6_000L
private const val RETRY_MAX_COUNT = 3
private const val RETRY_DELAY_MS = 2_000L
private const val RADIO_CO_IMAGES = "https://images.radio.co/"

/**
 * Station metadata: the fixed [stationName], plus artwork and the next track fetched from the
 * [radio.co](https://radio.co) public status API. Fetch failures are reported through the
 * callbacks and returned as null.
 *
 * On the relay route both come through the relay, if there is one; it answers with the same JSON.
 *
 * [onFetchError] gets a stable failure category for analytics (see [failureType]) as well as
 * the throwable.
 */
class MetadataRepository(
    stationId: String,
    val stationName: String,
    private val onFetchError: (source: String, type: String, throwable: Throwable) -> Unit,
    private val onArtworkMismatch: (attempt: Int, maxAttempts: Int, retryDelayMs: Long) -> Unit,
    private val relayBaseUrl: () -> String?,
    private val httpClient: HttpClient = metadataHttpClient(Android.create()),
) {

    private val directBaseUrl = "https://public.radio.co/stations/$stationId"

    /**
     * Returns the artwork for [expectedTitle], or null if unavailable or mismatched. A failed
     * fetch is reported only as a fetch error, not also as a mismatch.
     */
    suspend fun fetchArtworkUri(expectedTitle: String, route: StreamRoute): String? {
        repeat(RETRY_MAX_COUNT) { attemptIdx ->
            val status = loadStatus(route)
            if (status != null) {
                if (status.currentTrack.title == expectedTitle) {
                    return status.currentTrack.artworkUri?.let { imageUri(it, route) }
                }
                onArtworkMismatch(attemptIdx + 1, RETRY_MAX_COUNT, RETRY_DELAY_MS)
            }
            delay(RETRY_DELAY_MS)
        }

        return null
    }

    private suspend fun loadStatus(route: StreamRoute): StatusModel? {
        return try {
            httpClient.get(url("status", route)).body()
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            onFetchError("status", failureType(e), e)
            null
        }
    }

    /** Returns the title of the next scheduled track, or null if unknown. */
    suspend fun fetchNextTrack(route: StreamRoute): String? {
        return try {
            val response: NextTrackModel = httpClient.get(url("next", route)).body()
            response.nextTrack.title
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            onFetchError("next_track", failureType(e), e)
            null
        }
    }

    private fun relayBaseUrl(route: StreamRoute): String? =
        if (route == StreamRoute.RELAY) relayBaseUrl() else null

    private fun url(path: String, route: StreamRoute): String =
        "${relayBaseUrl(route) ?: directBaseUrl}/$path?v=${System.currentTimeMillis()}"

    /** The relay leaves the addresses in its JSON as they are, and serves only images.radio.co. */
    private fun imageUri(uri: String, route: StreamRoute): String {
        val relay = relayBaseUrl(route)
        return if (relay != null && uri.startsWith(RADIO_CO_IMAGES)) {
            "$relay/images/${uri.removePrefix(RADIO_CO_IMAGES)}"
        } else {
            uri
        }
    }
}

/**
 * A failure category that stays the same across releases, unlike exception class names (which
 * R8 obfuscates) and messages (which hold URLs and timestamps).
 */
internal fun failureType(e: Throwable): String = when (e) {
    is ResponseException -> "http_${e.response.status.value}"
    is HttpRequestTimeoutException, is ConnectTimeoutException, is SocketTimeoutException -> "timeout"
    is ContentConvertException, is SerializationException, is NoTransformationFoundException -> "parse"
    is IOException -> "network"
    else -> "unknown"
}

/** [engine] is a parameter so tests run the same configuration on a mock engine. */
internal fun metadataHttpClient(engine: HttpClientEngine): HttpClient = HttpClient(engine) {
    // Throw on non-2xx, so a failed request reports its status instead of a parse error.
    expectSuccess = true
    install(ContentNegotiation) {
        json(Json {
            ignoreUnknownKeys = true
            isLenient = true
        })
    }
    install(UserAgent) {
        agent = USER_AGENT
    }
    install(HttpTimeout) {
        requestTimeoutMillis = TIMEOUT_MS
        connectTimeoutMillis = TIMEOUT_MS
        socketTimeoutMillis = TIMEOUT_MS
    }
}
