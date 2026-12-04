package net.afanasev.otonfm.common.config

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.installations.FirebaseInstallationsException
import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.FirebaseRemoteConfigClientException
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException
import com.google.firebase.remoteconfig.FirebaseRemoteConfigFetchThrottledException
import com.google.firebase.remoteconfig.FirebaseRemoteConfigServerException
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import net.afanasev.otonfm.BuildConfig
import net.afanasev.otonfm.common.log.Logger
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "RemoteConfig"

/**
 * The app's Firebase Remote Config parameters. This is the only place that fetches and
 * activates, so values change for every reader at once.
 *
 * [start] loads the values saved by the last fetch, fetches and activates new ones, and then
 * applies changes published in the console while the app is in the foreground. Until values
 * arrive, and while a parameter is unset or malformed, each one has its default.
 */
object RemoteConfig {

    // Read on each use: a static field holding it would hold its Context, which lint flags.
    private val remoteConfig get() = Firebase.remoteConfig
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val started = AtomicBoolean(false)

    /**
     * Starts loading the values and listening for changes. `OtonFmApplication` calls it, so it
     * runs on every process start; later calls do nothing.
     */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch { load() }
        listenForUpdates()
    }

    private suspend fun load() {
        // Before they load, reading the saved values blocks the thread.
        if (attempt("load") { remoteConfig.ensureInitialized().await() } != null) {
            publish()
        }

        val activated = attempt("fetch") {
            if (BuildConfig.DEBUG) {
                // Don't wait out the default 12 hours between fetches while testing.
                val settings = remoteConfigSettings { minimumFetchIntervalInSeconds = 0 }
                remoteConfig.setConfigSettingsAsync(settings).await()
            }
            remoteConfig.fetchAndActivate().await()
        }
        if (activated == true) publish()
    }

    /**
     * While the app is in the foreground, the SDK keeps a connection open, fetches a change
     * about a minute after it's published, and calls [ConfigUpdateListener.onUpdate]. The
     * change is activated at once. In the background the connection closes, and it reopens
     * when the app returns.
     */
    private fun listenForUpdates() {
        remoteConfig.addOnConfigUpdateListener(object : ConfigUpdateListener {
            override fun onUpdate(configUpdate: ConfigUpdate) {
                scope.launch {
                    if (attempt("activate") { remoteConfig.activate().await() } != null) publish()
                }
            }

            override fun onError(error: FirebaseRemoteConfigException) {
                report("listen", error)
            }
        })
    }

    /** Updates every parameter's value from the active config. */
    private fun publish() {
        // No parameters yet.
    }

    /**
     * Runs [block], and returns null if it fails. A failure that needs a fix is reported; one
     * that is routine, such as being offline, goes only to logcat.
     *
     * @param step a stable code for analytics: load, fetch or activate
     */
    private suspend fun <T> attempt(step: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        report(step, e)
        null
    }

    private fun report(step: String, e: Exception) {
        if (isRoutineFailure(e)) {
            Log.w(TAG, "Cannot $step", e)
        } else {
            Logger.onRemoteConfigError(step, failureCode(e), e)
        }
    }
}

/**
 * Whether [e] is expected now and then and fixes itself: the device is offline, or fetches
 * are throttled. Then the saved values stay in use until a later fetch.
 */
internal fun isRoutineFailure(e: Throwable): Boolean = when (e) {
    is FirebaseRemoteConfigFetchThrottledException -> true
    is FirebaseRemoteConfigClientException -> when (val cause = e.cause) {
        is IOException -> true
        // Offline, a new install can't get the installation token a fetch needs.
        is FirebaseInstallationsException -> cause.status == FirebaseInstallationsException.Status.UNAVAILABLE
        // The listener's connection failed every retry. A refused connection is a server
        // error instead, with its HTTP status.
        else -> e.code == FirebaseRemoteConfigException.Code.CONFIG_UPDATE_STREAM_ERROR
    }
    else -> false
}

/**
 * A stable code for a failure, or null when there is none. A server error gives its HTTP
 * status: 401 or 403 means the API key is wrong or doesn't allow the Remote Config API (or,
 * for the listener, the Remote Config Realtime API).
 */
internal fun failureCode(e: Throwable): String? {
    if (e is FirebaseRemoteConfigServerException && e.httpStatusCode > 0) {
        return "http_${e.httpStatusCode}"
    }
    val cause = e.cause
    if (cause is FirebaseInstallationsException) return "installations_${cause.status.name}"
    if (e is FirebaseRemoteConfigException && e.code != FirebaseRemoteConfigException.Code.UNKNOWN) {
        return e.code.name
    }
    return null
}
