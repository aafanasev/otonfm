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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import net.afanasev.otonfm.BuildConfig
import net.afanasev.otonfm.common.log.Logger
import java.io.IOException

private const val TAG = "RemoteConfig"

/** Release builds fetch from the server at most this often. Debug builds fetch on every start. */
private const val FETCH_INTERVAL_SEC = 6 * 60 * 60L

private const val BANNED_WORDS = "banned_words"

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

    private val _bannedWords = MutableStateFlow<List<String>>(emptyList())

    /** Word stems not allowed in the chat. None by default. */
    val bannedWords: StateFlow<List<String>> = _bannedWords.asStateFlow()

    /** `OtonFmApplication` calls it, so it runs once on every process start. */
    fun start() {
        // Before they load, reading the saved values blocks the thread.
        remoteConfig.ensureInitialized()
            .addOnSuccessListener { publish() }
            .addOnFailureListener { report("load", it) }

        // A fetch reads the interval when it starts, so it waits for the setting to be saved.
        val settings = remoteConfigSettings {
            minimumFetchIntervalInSeconds = if (BuildConfig.DEBUG) 0 else FETCH_INTERVAL_SEC
        }
        remoteConfig.setConfigSettingsAsync(settings)
            .onSuccessTask { remoteConfig.fetchAndActivate() }
            .addOnSuccessListener { activated -> if (activated) publish() }
            .addOnFailureListener { report("fetch", it) }

        listenForUpdates()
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
                remoteConfig.activate()
                    .addOnSuccessListener { publish() }
                    .addOnFailureListener { report("activate", it) }
            }

            override fun onError(error: FirebaseRemoteConfigException) {
                report("listen", error)
            }
        })
    }

    /** Updates every value from the active config. A malformed value keeps the previous one. */
    private fun publish() {
        readStringList(BANNED_WORDS)?.let { _bannedWords.value = it }
    }

    private fun readStringList(key: String): List<String>? = try {
        parseStringList(remoteConfig.getString(key))
    } catch (e: SerializationException) {
        Logger.logRemoteConfigParseError(key, e)
        null
    }

    /**
     * Reports a failure that needs a fix. One that is routine, such as being offline, goes only
     * to logcat.
     *
     * @param step a stable code for analytics: load, fetch, activate or listen
     */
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

/**
 * Parses a JSON array of strings. An unset parameter has an empty value, so it means an
 * empty list.
 *
 * @throws SerializationException if [json] is anything else
 */
internal fun parseStringList(json: String): List<String> =
    if (json.isBlank()) emptyList() else Json.decodeFromString<List<String>>(json)
