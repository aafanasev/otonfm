package net.afanasev.otonfm

import android.app.Application
import net.afanasev.otonfm.common.config.RemoteConfig

/**
 * Starts app-wide work. Every process start runs it, including ones with no activity: Android
 * Auto or Bluetooth starting playback, or a push arriving.
 */
class OtonFmApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        RemoteConfig.start()
    }
}
