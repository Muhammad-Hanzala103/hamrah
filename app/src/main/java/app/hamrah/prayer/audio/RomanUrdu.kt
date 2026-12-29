// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

/**
 * Roman Urdu in Urdu letters, only for the voice: an Urdu voice reads Latin letters with an English
 * accent. Known words come from the app's own texts; any other word is written letter by letter,
 * which is good enough to be heard and is never shown.
 */
class RomanUrdu(private val words: Map<String, String>) {
    fun toUrdu(text: String): String = WORD.replace(text) { match ->
        val word = match.value.lowercase().replace('’', '\'').replace('‘', '\'').trimEnd('\'')
        words[word] ?: word.split('-').joinToString(" ") { words[it] ?: letters(it) }
    }.replace(Regex("(?<=[^0-9.])\\.(?=\\s|$)"), "۔").replace(",", "،").replace("?", "؟")

    /** Whether a text in Latin letters is Roman Urdu rather than English. */
    fun isRoman(text: String): Boolean {
        val found = WORD.findAll(text).map { it.value.lowercase() }.toList()
        return found.isNotEmpty() && found.count { it in SMALL_WORDS } * 7 >= found.size
    }

    private fun letters(word: String): String = buildString {
        var at = 0
        while (at < word.length) {
            val two = word.drop(at).take(2)
            val pair = PAIRS[two]
            val vowel = word[at] in "aeiou"
            when {
                pair != null -> { append(pair); at += 2; continue }
                at > 0 && word[at] == word[at - 1] -> Unit // A doubled consonant is one letter.
                at == 0 && vowel -> append("ا").append(if (word[at] == 'o') "و" else "")
                at == word.lastIndex && vowel -> append(LAST.getValue(word[at]))
                vowel -> append(if (word[at] == 'o') "و" else "")
                else -> append(SINGLE[word[at]] ?: "")
            }
            at++
        }
    }

    companion object {
        fun parse(lines: Sequence<String>) = RomanUrdu(lines.mapNotNull { line -> line.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap())

        private val WORD = Regex("[A-Za-z][A-Za-z'’‘-]*")
        private val SMALL_WORDS = setOf(
            "hai", "hain", "ka", "ki", "ke", "ko", "se", "mein", "aur", "nahi", "aap", "yeh", "woh", "par", "kya", "bhi", "ho", "kar", "tha", "thi", "koi", "liye", "abhi", "ne",
        )
        private val PAIRS = mapOf(
            "kh" to "خ", "gh" to "غ", "sh" to "ش", "ch" to "چ", "th" to "تھ", "dh" to "دھ", "ph" to "پھ", "bh" to "بھ", "jh" to "جھ",
            "aa" to "ا", "ee" to "ی", "oo" to "و", "ai" to "ے", "ei" to "ے", "au" to "و", "ay" to "ے",
        )
        private val LAST = mapOf('a' to "ا", 'e' to "ے", 'i' to "ی", 'o' to "و", 'u' to "و")
        private val SINGLE = mapOf(
            'b' to "ب", 'c' to "ک", 'd' to "د", 'f' to "ف", 'g' to "گ", 'h' to "ہ", 'j' to "ج", 'k' to "ک", 'l' to "ل", 'm' to "م", 'n' to "ن",
            'p' to "پ", 'q' to "ق", 'r' to "ر", 's' to "س", 't' to "ت", 'v' to "و", 'w' to "و", 'x' to "کس", 'y' to "ی", 'z' to "ز",
        )
    }
}
