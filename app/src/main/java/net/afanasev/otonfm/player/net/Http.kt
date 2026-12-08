package net.afanasev.otonfm.player.net

import net.afanasev.otonfm.BuildConfig
import okhttp3.OkHttpClient

/** Sent to radio.co and the relay, so the relay's logs show the app's traffic. */
private const val USER_AGENT = "OtonFM-Android/${BuildConfig.VERSION_NAME}"

/**
 * The app's one HTTP client. The stream, the track data and the artwork (on screen and for
 * Media3) all go through [client], or through a `newBuilder()` copy of it for other timeouts,
 * which shares its connection pool, dispatcher and interceptors. Don't build another
 * [OkHttpClient].
 *
 * Its [RelayInterceptor] sends radio.co requests to our relay where radio.co is blocked, with
 * one [RelayFallback] memory for all of them.
 *
 * It's in `player` because only the player makes HTTP requests: Firebase and Credential Manager
 * use their own networking.
 */
object Http {

    /** Built on first use, so a process that makes no requests doesn't pay for it. */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(RelayInterceptor(RelayFallback(), USER_AGENT))
            .build()
    }
}
