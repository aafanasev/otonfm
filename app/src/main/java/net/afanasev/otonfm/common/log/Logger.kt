package net.afanasev.otonfm.common.log

import android.os.Bundle
import android.util.Log
import androidx.credentials.exceptions.GetCredentialException
import androidx.media3.common.PlaybackException
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.analytics.analytics
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestoreException

/**
 * All analytics events. Parameters hold stable codes only: never exception messages, which are
 * free text and may contain ids, and never class names, which R8 obfuscates in release builds.
 * The full error still goes to logcat.
 */
object Logger {

    private const val TAG = "Logger"
    private val analytics = Firebase.analytics

    //region User properties

    /**
     * The theme in use, including the default. Register `theme` as a user-scoped custom
     * dimension in GA4 to report on it.
     */
    fun setThemeProperty(theme: String) {
        analytics.setUserProperty("theme", theme)
    }

    //endregion

    //region UI events

    fun onThemeSelect(theme: String) {
        analytics.logEvent("theme_select", Bundle().apply {
            putString("theme", theme)
        })
    }

    /** @param channel email, github, etc */
    fun onContactSelect(channel: String) {
        analytics.logEvent("contact_select", Bundle().apply {
            putString("channel", channel)
        })

    }

    /** A tap on the home screen's share button, whether or not the listener then shares. */
    fun onShareButtonClick() {
        analytics.logEvent("share_btn_click", null)
    }

    //endregion

    //region Exceptions

    fun logMissingEmailClient() {
        Log.e(TAG, "No email client found")

        analytics.logEvent("no_email_client", null)
    }

    fun logAdminStatusError(error: FirebaseFirestoreException) {
        Log.e(TAG, "Admin status error", error)
        analytics.logEvent("admin_status_error", Bundle().apply {
            putString("code", error.code.name)
        })
    }

    //endregion

    //region Player

    /** @param state the playback state when the button was clicked */
    fun onPlayButtonClick(state: String) {
        analytics.logEvent("play_btn_click", Bundle().apply {
            putString("state", state)
        })
    }

    /**
     * One listening session, sent when it ends. Register `duration_sec` as a custom metric in
     * GA4 to sum it.
     *
     * @param startSource in_app, android_auto, media_controls, other or unknown
     * @param endReason stop, service_destroyed or error_<reason>
     * @param endSource who stopped it, only for a stop: a start source, or system
     */
    fun onListenSession(durationSec: Long, startSource: String, endReason: String, endSource: String?) {
        analytics.logEvent("listen_session", Bundle().apply {
            putLong("duration_sec", durationSec)
            putString("start_source", startSource)
            putString("end_reason", endReason)
            endSource?.let { putString("end_source", it) }
        })
    }

    /**
     * @param source which request failed: status or next_track
     * @param type a stable failure category, such as timeout or http_503
     */
    fun onMetadataFetchError(source: String, type: String, throwable: Throwable) {
        Log.e(TAG, "Cannot load $source", throwable)

        analytics.logEvent("metadata_fetch_error", Bundle().apply {
            putString("source", source)
            putString("type", type)
        })
    }

    fun onArtworkMismatch(attempt: Int, maxAttempts: Int, retryDelayMs: Long) {
        Log.w(TAG, "Current track and status mismatch ($attempt of $maxAttempts). Wait $retryDelayMs ms.")

        analytics.logEvent("artwork_mismatch", Bundle().apply {
            putInt("attempt", attempt)
            putInt("max_count", maxAttempts)
            putLong("delay", retryDelayMs)
        })
    }

    /**
     * @param cause null when the stream timed out. Only a [PlaybackException] adds a `type`: other
     * causes come from the media controller, which `reason` already says.
     */
    fun onPlaybackError(reason: String, cause: Throwable?) {
        Log.e(TAG, "Playback error: $reason", cause)

        analytics.logEvent("playback_error", Bundle().apply {
            putString("reason", reason)
            (cause as? PlaybackException)?.let { putString("type", it.errorCodeName) }
        })
    }

    //endregion

    //region Chat

    fun onChatButtonClick() {
        analytics.logEvent("chat_btn_click", null)
    }

    fun onChatSignIn() {
        analytics.logEvent("chat_sign_in", null)
    }

    /** A tap on the card that opens the Telegram bot for recordings. */
    fun onAudioSubmissionClick() {
        analytics.logEvent("audio_submission_click", null)
    }

    /** @param durationMs from tapping send until the server stored the message */
    fun onChatMessageSend(durationMs: Long) {
        analytics.logEvent("chat_message_send", Bundle().apply {
            putLong("duration_ms", durationMs)
        })
    }

    /** @param durationMs from starting to listen until the server's messages arrived */
    fun onChatLoad(durationMs: Long) {
        analytics.logEvent("chat_load", Bundle().apply {
            putLong("duration_ms", durationMs)
        })
    }

    /**
     * @param kind which step failed, such as send or sign_in
     * @param error null for a timeout, which has no exception
     */
    fun logChatError(kind: String, error: Throwable?) {
        Log.e(TAG, "Chat error: $kind", error)
        analytics.logEvent("chat_error", Bundle().apply {
            putString("kind", kind)
            error?.let(::errorCode)?.let { putString("code", it) }
        })
    }

    //endregion

    //region Remote Config

    /**
     * Remote Config failed for a reason other than being offline or throttled.
     *
     * @param step load (the values saved on the device), fetch, activate, or listen (for
     * changes while the app runs)
     * @param code such as http_403, installations_BAD_CONFIG or CONFIG_UPDATE_UNAVAILABLE, or
     * null when there is none
     */
    fun onRemoteConfigError(step: String, code: String?, error: Throwable) {
        Log.e(TAG, "Remote config $step failed", error)
        analytics.logEvent("remote_config_error", Bundle().apply {
            putString("step", step)
            code?.let { putString("code", it) }
        })
    }

    /** @param key the parameter whose value isn't in the expected format */
    fun logRemoteConfigParseError(key: String, error: Throwable) {
        Log.e(TAG, "Remote config $key is malformed", error)
        analytics.logEvent("remote_config_parse_error", Bundle().apply {
            putString("key", key)
        })
    }

    //endregion

    /** A stable code for Firebase and Credential Manager errors, or null for anything else. */
    private fun errorCode(error: Throwable): String? = when (error) {
        is FirebaseFirestoreException -> error.code.name
        is FirebaseAuthException -> error.errorCode
        is FirebaseNetworkException -> "NETWORK"
        is GetCredentialException -> error.type
        else -> null
    }

}
