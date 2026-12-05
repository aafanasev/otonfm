package net.afanasev.otonfm.chat.data

private val NON_LETTERS = Regex("[^\\p{L}]+")

/**
 * Finds words that start with one of [bannedWords]. The list holds stems, so that one entry
 * covers all endings. Stems match only the beginning of a word, because inside words they
 * are too common ("манд" in "команда").
 *
 * Case is ignored, and ё equals е, because people type either. An empty list allows every
 * message.
 */
class ProfanityFilter(bannedWords: List<String>) {

    // Every word starts with "", so a blank entry left in the list would block every message.
    private val stems = bannedWords.map { normalize(it.trim()) }.filter { it.isNotEmpty() }

    fun containsProfanity(text: String): Boolean =
        normalize(text).split(NON_LETTERS).any { word -> stems.any(word::startsWith) }

    private fun normalize(text: String) = text.lowercase().replace('ё', 'е')
}
