package net.afanasev.otonfm.common.config

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true }

/**
 * The chat's card for sending a recording to the Telegram bot: the `audio_submission` parameter,
 * a JSON object shared with the iOS app. A text left out of it is null, and the card shows the
 * app's own translated one.
 */
@Serializable
data class AudioSubmission(
    val enabled: Boolean = false,
    @SerialName("bot_username") val botUsername: String = "",
    val title: String? = null,
    val subtitle: String? = null,
    @SerialName("button_title") val buttonTitle: String? = null,
) {
    /**
     * Opens the bot in any Telegram app. Unlike a `https://t.me` link, it never opens a browser.
     * `start` tells the bot which app the listener came from; iOS sends `voice_ios`.
     */
    val telegramUrl: String
        // The username may start with @, as the iOS app allows.
        get() = "tg://resolve?domain=${botUsername.removePrefix("@")}&start=voice_android"

    companion object {
        /**
         * Returns null when the card is off: the parameter is unset (an empty value), disabled or
         * has no bot.
         *
         * @throws SerializationException if [value] is malformed
         */
        fun parse(value: String): AudioSubmission? {
            if (value.isEmpty()) return null
            return json.decodeFromString<AudioSubmission>(value)
                .takeIf { it.enabled && it.botUsername.isNotEmpty() }
        }
    }
}
