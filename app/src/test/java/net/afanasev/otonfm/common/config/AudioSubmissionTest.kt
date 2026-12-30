package net.afanasev.otonfm.common.config

import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AudioSubmissionTest {

    @Test
    fun `reads the value the iOS app uses`() {
        val value = """
            {
              "enabled": true,
              "bot_username": "OtonFMBot",
              "title": "Аһаҕас эфииргэ илдьиттэ ыыт!",
              "subtitle": "Телеграмҥа саҥаҕын устан ыыт",
              "button_title": "Отправить аудио"
            }
        """
        val expected = AudioSubmission(
            enabled = true,
            botUsername = "OtonFMBot",
            title = "Аһаҕас эфииргэ илдьиттэ ыыт!",
            subtitle = "Телеграмҥа саҥаҕын устан ыыт",
            buttonTitle = "Отправить аудио",
        )
        assertEquals(expected, AudioSubmission.parse(value))
    }

    @Test
    fun `is off when unset, disabled or without a bot`() {
        assertNull(AudioSubmission.parse(""))
        assertNull(AudioSubmission.parse("{}"))
        assertNull(AudioSubmission.parse("""{"enabled": false, "bot_username": "OtonFMBot"}"""))
        assertNull(AudioSubmission.parse("""{"enabled": true}"""))
    }

    @Test
    fun `leaves out texts the parameter doesn't set and ignores new fields`() {
        assertEquals(
            AudioSubmission(enabled = true, botUsername = "OtonFMBot"),
            AudioSubmission.parse("""{"enabled": true, "bot_username": "OtonFMBot", "color": "red"}"""),
        )
    }

    @Test
    fun `fails on a malformed value`() {
        assertThrows(SerializationException::class.java) { AudioSubmission.parse("not json") }
    }

    @Test
    fun `links to the bot with or without an at sign`() {
        val url = "tg://resolve?domain=OtonFMBot&start=voice_android"
        assertEquals(url, AudioSubmission(botUsername = "OtonFMBot").telegramUrl)
        assertEquals(url, AudioSubmission(botUsername = "@OtonFMBot").telegramUrl)
    }
}
