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

/**
 * Station metadata: the fixed [stationName], plus artwork and the next track fetched from the
 * [radio.co](https://radio.co) public status API. Fetch failures are reported through the
 * callbacks and returned as null.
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
) {

    private val statusUrl = "https://public.radio.co/stations/$stationId/status?v="
    private val nextTrackUrl = "https://public.radio.co/stations/$stationId/next?v="

    /**
     * Returns the artwork for [expectedTitle], or null if unavailable or mismatched. A failed
     * fetch is reported only as a fetch error, not also as a mismatch.
     */
    suspend fun fetchArtworkUri(expectedTitle: String): String? {
        for (attempt in 1..RETRY_MAX_COUNT) {
            val status = loadStatus()
            if (status != null) {
                if (status.currentTrack.title == expectedTitle) {
                    return status.currentTrack.artworkUri
                }
                onArtworkMismatch(attempt, RETRY_MAX_COUNT, RETRY_DELAY_MS)
            }
            // No wait after the last attempt: the default artwork can show at once.
            if (attempt < RETRY_MAX_COUNT) delay(RETRY_DELAY_MS)
        }

        return null
    }

    private suspend fun loadStatus(): StatusModel? {
        return try {
            httpClient.get(statusUrl + System.currentTimeMillis()).body()
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            onFetchError("status", failureType(e), e)
            null
        }
    }

    /** Returns the title of the next scheduled track, or null if unknown. */
    suspend fun fetchNextTrack(): String? {
        return try {
            val response: NextTrackModel = httpClient.get(nextTrackUrl + System.currentTimeMillis()).body()
            response.nextTrack.title
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            onFetchError("next_track", failureType(e), e)
            null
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
    install(HttpTimeout) {
        requestTimeoutMillis = TIMEOUT_MS
        connectTimeoutMillis = TIMEOUT_MS
        socketTimeoutMillis = TIMEOUT_MS
    }
}
