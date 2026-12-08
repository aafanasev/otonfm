package net.afanasev.otonfm.player.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import net.afanasev.otonfm.player.net.Http
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

private const val TIMEOUT_MS = 6_000L

/**
 * The whole call, both addresses together when the relay is on. Connect and read timeouts apply
 * to each attempt, so a full stall on radio.co still leaves the relay [TIMEOUT_MS].
 */
private const val CALL_TIMEOUT_MS = 12_000L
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
    private val callFactory: Call.Factory = metadataCallFactory(),
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val statusUrl = "https://public.radio.co/stations/$stationId/status?v="
    private val nextTrackUrl = "https://public.radio.co/stations/$stationId/next?v="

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
            json.decodeFromString<StatusModel>(get(statusUrl + System.currentTimeMillis()))
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            onFetchError("status", failureType(e), e)
            null
        }
    }

    /** Returns the title of the next scheduled track, or null if unknown. */
    suspend fun fetchNextTrack(): String? {
        return try {
            val response = json.decodeFromString<NextTrackModel>(get(nextTrackUrl + System.currentTimeMillis()))
            response.nextTrack.title
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            onFetchError("next_track", failureType(e), e)
            null
        }
    }

    /**
     * GETs [url] and returns the body. Throws [HttpStatusException] on a non-2xx status, so a
     * failed request reports its status instead of a parse error. Cancelling the coroutine
     * cancels the call.
     */
    private suspend fun get(url: String): String {
        val call = callFactory.newCall(Request.Builder().url(url).build())
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val body = runCatching {
                        response.use {
                            if (!it.isSuccessful) throw HttpStatusException(it.code)
                            it.body.string()
                        }
                    }
                    continuation.resumeWith(body)
                }
            })
        }
    }
}

/** A response with a non-2xx [status]. */
internal class HttpStatusException(val status: Int) : Exception("HTTP $status")

/**
 * A failure category that stays the same across releases, unlike exception class names (which
 * R8 obfuscates) and messages (which hold URLs and timestamps).
 */
internal fun failureType(e: Throwable): String = when (e) {
    is HttpStatusException -> "http_${e.status}"
    is SocketTimeoutException -> "timeout"
    // OkHttp's call timeout is an InterruptedIOException with this message.
    is InterruptedIOException -> if (e.message == "timeout") "timeout" else "network"
    is SerializationException -> "parse"
    is IOException -> "network"
    else -> "unknown"
}

/**
 * A copy of the shared client with the track data's timeouts. A response that trickles in
 * restarts the read timeout with every byte, so only the call timeout ends it.
 */
private fun metadataCallFactory(): Call.Factory = Http.client.newBuilder()
    .connectTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
    .readTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
    .callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    .build()
