package net.afanasev.otonfm.player.net

import okhttp3.OkHttpClient

/**
 * The app's one HTTP client. The stream, the track data and the artwork (on screen and for
 * Media3) all go through [client], or through a `newBuilder()` copy of it for other timeouts,
 * which shares its connection pool, dispatcher and interceptors. Don't build another
 * [OkHttpClient].
 *
 * It's in `player` because only the player makes HTTP requests: Firebase and Credential Manager
 * use their own networking.
 */
object Http {

    /** Built on first use, so a process that makes no requests doesn't pay for it. */
    val client: OkHttpClient by lazy { OkHttpClient() }
}
