package net.afanasev.otonfm

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import net.afanasev.otonfm.common.config.RemoteConfig
import net.afanasev.otonfm.player.net.Http

/**
 * Starts app-wide work. Every process start runs it, including ones with no activity: Android
 * Auto or Bluetooth starting playback, or a push arriving.
 *
 * As Coil's [SingletonImageLoader.Factory], it loads the artwork on screen through the app's
 * shared HTTP client.
 */
class OtonFmApplication : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        RemoteConfig.start()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
            .build()
}
