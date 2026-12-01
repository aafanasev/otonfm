package net.afanasev.otonfm.player.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings

private const val TAG = "RelayConfig"
private const val KEY_RELAY_BASE_URL = "relay_base_url"
private const val DEFAULT_RELAY_BASE_URL = "https://relay.oton.fm"

/** An hour rather than the default 12, so the relay can be moved or turned off in time. */
private const val MIN_FETCH_INTERVAL_SEC = 3_600L

/**
 * The relay's address from Remote Config, so it can be moved or turned off (an empty value)
 * without a release. The default is in code, because a listener who needs the relay may not
 * reach Remote Config either.
 */
internal class RelayConfig {

    /** Without a trailing slash; null while the relay is turned off. */
    @Volatile
    var baseUrl: String? = DEFAULT_RELAY_BASE_URL
        private set

    /** Applies the values fetched earlier, then fetches new ones. */
    fun load() {
        val config = Firebase.remoteConfig
        config.setConfigSettingsAsync(remoteConfigSettings { minimumFetchIntervalInSeconds = MIN_FETCH_INTERVAL_SEC })
        // Reading before this completes would block on disk.
        config.ensureInitialized().addOnSuccessListener { apply(config) }
        config.fetchAndActivate()
            .addOnSuccessListener { apply(config) }
            .addOnFailureListener { Log.w(TAG, "Cannot fetch the relay address", it) }
    }

    private fun apply(config: FirebaseRemoteConfig) {
        val value = config.getValue(KEY_RELAY_BASE_URL)
        // A static value means the parameter isn't set at all, unlike one set to empty.
        if (value.source == FirebaseRemoteConfig.VALUE_SOURCE_STATIC) return
        baseUrl = parseRelayBaseUrl(value.asString())
    }
}

/** Null for anything that isn't HTTPS: the relay serves nothing else. */
internal fun parseRelayBaseUrl(value: String): String? =
    value.trim().trimEnd('/').takeIf { it.startsWith("https://") && it.length > "https://".length }
