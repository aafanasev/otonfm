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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import net.afanasev.otonfm.common.config.RemoteConfig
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
 * Requests use the relay like the stream, but separately from it (see [RelayFallback]). The
 * relay answers with the same JSON.
 *
 * [onFetchError] gets a stable failure category for analytics (see [failureType]) as well as
 * the throwable.
 */
class MetadataRepository(
    stationId: String,
    val stationName: String,
    private val onFetchError: (source: String, type: String, throwable: Throwable) -> Unit,
    private val onArtworkMismatch: (attempt: Int, maxAttempts: Int, retryDelayMs: Long) -> Unit,
    private val httpClient: HttpClient = metadataHttpClient(Android.create()),
    relayBaseUrl: () -> String = { RemoteConfig.relayBaseUrl.value },
    relayFirst: () -> Boolean = { RemoteConfig.relayFirst.value },
) {

    private val radioCoBaseUrl = "https://public.radio.co/stations/$stationId"
    private val fallback = RelayFallback(relayBaseUrl, relayFirst)

    /**
     * Returns the artwork for [expectedTitle], or null if unavailable or mismatched. A failed
     * fetch is reported only as a fetch error, not also as a mismatch.
     */
    suspend fun fetchArtworkUri(expectedTitle: String): String? {
        repeat(RETRY_MAX_COUNT) { attemptIdx ->
            val status = loadStatus()
            if (status != null) {
                if (status.currentTrack.title == expectedTitle) {
                    return status.currentTrack.artworkUri
                }
                onArtworkMismatch(attemptIdx + 1, RETRY_MAX_COUNT, RETRY_DELAY_MS)
            }
            delay(RETRY_DELAY_MS)
        }

        return null
    }

    private suspend fun loadStatus(): StatusModel? {
        return try {
            fallback.request(::canFallBack) { relayBaseUrl ->
                val status: StatusModel = httpClient.get(url("status", relayBaseUrl)).body()
                if (relayBaseUrl == null) status else withRelayArtwork(status, relayBaseUrl)
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            onFetchError("status", failureType(e), e)
            null
        }
    }

    /** Returns the title of the next scheduled track, or null if unknown. */
    suspend fun fetchNextTrack(): String? {
        return try {
            fallback.request(::canFallBack) { relayBaseUrl ->
                httpClient.get(url("next", relayBaseUrl)).body<NextTrackModel>().nextTrack.title
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            onFetchError("next_track", failureType(e), e)
            null
        }
    }

    /** @param relayBaseUrl the relay's address, or null for radio.co */
    private fun url(path: String, relayBaseUrl: String?): String =
        "${relayBaseUrl ?: radioCoBaseUrl}/$path?v=${System.currentTimeMillis()}"

    private fun canFallBack(e: Exception): Boolean = e !is CancellationException

    /** The relay passes radio.co's addresses through unchanged, and serves images.radio.co itself. */
    private fun withRelayArtwork(status: StatusModel, relayBaseUrl: String): StatusModel {
        val artworkUri = status.currentTrack.artworkUri
        if (artworkUri == null || !artworkUri.startsWith(RADIO_CO_IMAGES)) return status
        val relayUri = "$relayBaseUrl/images/${artworkUri.removePrefix(RADIO_CO_IMAGES)}"
        return status.copy(currentTrack = status.currentTrack.copy(artworkUri = relayUri))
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
