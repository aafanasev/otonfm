package net.afanasev.otonfm.chat.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfanityFilterTest {

    private val filter = ProfanityFilter(listOf("говн", "манд", "долбоеб", "ёбан"))

    @Test
    fun `matches a stem with any ending`() {
        assertTrue(filter.containsProfanity("говн"))
        assertTrue(filter.containsProfanity("какое говно"))
    }

    @Test
    fun `does not match a stem inside a word`() {
        assertFalse(filter.containsProfanity("наша команда"))
    }

    @Test
    fun `ignores case and punctuation`() {
        assertTrue(filter.containsProfanity("это,ГОВНО!"))
        assertTrue(ProfanityFilter(listOf("ГОВН")).containsProfanity("говно"))
    }

    @Test
    fun `treats ё and е as the same letter`() {
        assertTrue(filter.containsProfanity("долбоёб"))
        assertTrue(filter.containsProfanity("ебаный"))
        assertTrue(filter.containsProfanity("Ёбаный"))
    }

    @Test
    fun `allows everything without banned words`() {
        assertFalse(ProfanityFilter(emptyList()).containsProfanity("говно"))
    }

    @Test
    fun `ignores blank banned words`() {
        assertFalse(ProfanityFilter(listOf("", " ")).containsProfanity("привет"))
    }

    @Test
    fun `trims banned words`() {
        assertTrue(ProfanityFilter(listOf(" говн ")).containsProfanity("говно"))
    }

    @Test
    fun `allows empty text`() {
        assertFalse(filter.containsProfanity(""))
    }
}
