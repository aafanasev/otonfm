package net.afanasev.otonfm.player.net

import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.Source
import okio.buffer
import java.io.IOException

/**
 * About 10 s of the 192 kbps stream. Blocking in Russia lets the connection to radio.co open,
 * then cuts it off after about 16 KB.
 */
internal const val MIN_WORKING_STREAM_BYTES = 256 * 1024L

/**
 * Sends requests for radio.co addresses that have a relay copy through [fallback], which picks
 * radio.co or the relay and falls back to the other. It's an application interceptor on the
 * shared client, so it covers the stream, the track data and the artwork alike.
 *
 * - Every other request, every request while the relay is off, and every request but a GET
 *   passes through untouched.
 * - Track data and artwork have answered once their whole body has arrived, so the body is read
 *   here and returned held in memory. An error or timeout while reading falls back like any
 *   other failure. These bodies are small: JSON and artwork images.
 * - The stream has answered once its headers have arrived. Its body is counted as it's read, and
 *   if it ends or fails within [MIN_WORKING_STREAM_BYTES], its address counts as failed for the
 *   next request ([RelayFallback.brokeOff]).
 * - Requests to both addresses carry [userAgent], so the relay's logs show the app's traffic.
 * - A canceled call isn't retried. OkHttp's call timeout cancels the call too, so like any cancel
 *   it changes nothing ([RelayFallback.request]).
 *
 * It fails only with an [IOException]: OkHttp wraps anything else thrown in an interceptor.
 */
internal class RelayInterceptor(
    private val fallback: RelayFallback,
    private val userAgent: String,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.method != "GET") return chain.proceed(request)

        val stream = isStream(request.url)
        val isCanceled = { chain.call().isCanceled() }
        return fallback.request(request.url, isCanceled) { address ->
            val response = chain.proceed(
                request.newBuilder()
                    .url(address)
                    .header("User-Agent", userAgent)
                    .build(),
            )
            when {
                !response.isSuccessful -> response
                stream -> countingStream(response, isCanceled) { fallback.brokeOff(address) }
                else -> readWhole(response)
            }
        } ?: chain.proceed(request)
    }
}

/** [response] with its body read whole and held in memory. Throws if reading fails. */
private fun readWhole(response: Response): Response = response.use {
    val body = it.body
    val bytes = body.bytes()
    it.newBuilder().body(bytes.toResponseBody(body.contentType())).build()
}

/**
 * [response] with a body that calls [onBrokeOff] once if it ends or fails within
 * [MIN_WORKING_STREAM_BYTES]. A failure while the call is canceled, as when the player stops,
 * doesn't count.
 */
private fun countingStream(response: Response, isCanceled: () -> Boolean, onBrokeOff: () -> Unit): Response {
    val body = response.body
    val counting = CountingSource(body.source(), isCanceled, onBrokeOff)
    return response.newBuilder()
        .body(counting.buffer().asResponseBody(body.contentType(), body.contentLength()))
        .build()
}

private class CountingSource(
    delegate: Source,
    private val isCanceled: () -> Boolean,
    private val onBrokeOff: () -> Unit,
) : ForwardingSource(delegate) {

    private var bytesRead = 0L
    private var reported = false

    override fun read(sink: Buffer, byteCount: Long): Long {
        val read = try {
            super.read(sink, byteCount)
        } catch (e: IOException) {
            if (!isCanceled()) brokeOff()
            throw e
        }
        if (read == -1L) brokeOff() else bytesRead += read
        return read
    }

    private fun brokeOff() {
        if (reported || bytesRead >= MIN_WORKING_STREAM_BYTES) return
        reported = true
        onBrokeOff()
    }
}
