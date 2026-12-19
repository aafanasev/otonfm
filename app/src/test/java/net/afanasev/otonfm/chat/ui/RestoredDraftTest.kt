package net.afanasev.otonfm.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RestoredDraftTest {

    @Test
    fun `restores the failed text into an empty field`() {
        assertEquals("hello", restoredDraft(currentDraft = "", failedText = "hello"))
    }

    @Test
    fun `restores the failed text over whitespace only`() {
        assertEquals("hello", restoredDraft(currentDraft = "  ", failedText = "hello"))
    }

    @Test
    fun `keeps a newer draft typed while the send waited`() {
        assertEquals("next one", restoredDraft(currentDraft = "next one", failedText = "hello"))
    }
}
