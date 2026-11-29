package net.afanasev.otonfm.chat.data

object ProfanityFilter {
    private val bannedWords: Set<String> = setOf("абас", "хуй", "пизда", "нахуй", "блэт", "блядь")

    /** Splits on anything that isn't a letter. Built once: the filter runs on every keystroke. */
    private val nonLetters = Regex("[^\\p{L}]+")

    fun containsProfanity(text: String): Boolean {
        val words = text.lowercase().split(nonLetters).filter { it.isNotEmpty() }
        return words.any { it in bannedWords }
    }
}
