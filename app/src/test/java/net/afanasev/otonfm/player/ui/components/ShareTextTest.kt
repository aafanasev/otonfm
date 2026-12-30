package net.afanasev.otonfm.player.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareTextTest {

    @Test
    fun `shares the artist and song with the link`() {
        assertEquals(
            "Дайаана - Үрдүккэ көттөрбүн\nhttps://oton.fm",
            TrackTitle(song = "Үрдүккэ көттөрбүн", artist = "Дайаана").toShareText("OTON FM"),
        )
    }

    @Test
    fun `shares a title without an artist as it is`() {
        assertEquals(
            "Сахалыы mix\nhttps://oton.fm",
            TrackTitle(song = "Сахалыы mix").toShareText("OTON FM"),
        )
    }

    @Test
    fun `shares the station while no track is known`() {
        assertEquals("OTON FM\nhttps://oton.fm", TrackTitle(song = "").toShareText("OTON FM"))
    }
}
