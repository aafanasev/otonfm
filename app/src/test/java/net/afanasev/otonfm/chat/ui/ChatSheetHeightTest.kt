package net.afanasev.otonfm.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Test

// Pixel sizes of a 420 dpi phone, where the 240 dp minimum is 630 px.
private const val MIN_CHAT = 630

class ChatSheetHeightTest {

    @Test
    fun `takes three quarters of the screen without the keyboard`() {
        assertEquals(1725, chatSheetHeight(maxHeight = 2300, imeHeight = 0, minChatHeight = MIN_CHAT))
    }

    @Test
    fun `keeps three quarters in portrait when the keyboard leaves enough room`() {
        assertEquals(1725, chatSheetHeight(maxHeight = 2300, imeHeight = 900, minChatHeight = MIN_CHAT))
    }

    @Test
    fun `takes three quarters in landscape without the keyboard`() {
        assertEquals(773, chatSheetHeight(maxHeight = 1030, imeHeight = 0, minChatHeight = MIN_CHAT))
    }

    @Test
    fun `takes the full height in landscape with the keyboard`() {
        assertEquals(1030, chatSheetHeight(maxHeight = 1030, imeHeight = 636, minChatHeight = MIN_CHAT))
    }

    @Test
    fun `grows only as far as the minimum above the keyboard needs`() {
        assertEquals(1040, chatSheetHeight(maxHeight = 1230, imeHeight = 560, minChatHeight = 480))
    }
}
