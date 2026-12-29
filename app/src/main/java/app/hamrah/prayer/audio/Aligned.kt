// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

/**
 * For each letter of [said], Urdu in its own script, the place in [shown], the same text in Latin letters. The words
 * are laid side by side by their consonants: "نماز" and "namaz" both sound n-m-z. Where one script has a word more
 * than the other, its neighbour stands for it.
 */
internal fun alignedWords(said: String, shown: String): IntArray {
    val from = WORD.findAll(said).toList()
    val to = WORD.findAll(shown).toList()
    val result = IntArray(said.length)
    if (from.isEmpty() || to.isEmpty()) return result
    val pairs = pair(from.map { sound(it.value) }, to.map { sound(it.value) })
    var place = to.first().range.first
    var word = 0
    for (index in said.indices) {
        while (word < from.lastIndex && index >= from[word + 1].range.first) word++
        place = to[pairs[word]].range.first
        result[index] = place
    }
    return result
}

/** The counterpart in [to] for every word of [from], never going back. */
private fun pair(from: List<String>, to: List<String>): IntArray {
    val best = Array(from.size + 1) { FloatArray(to.size + 1) }
    for (i in 1..from.size) best[i][0] = -GAP * i
    for (j in 1..to.size) best[0][j] = -GAP * j
    for (i in 1..from.size) for (j in 1..to.size) {
        best[i][j] = maxOf(best[i - 1][j - 1] + likeness(from[i - 1], to[j - 1]), best[i - 1][j] - GAP, best[i][j - 1] - GAP)
    }
    val result = IntArray(from.size) { -1 }
    var i = from.size
    var j = to.size
    while (i > 0 && j > 0) {
        when (best[i][j]) {
            best[i - 1][j - 1] + likeness(from[i - 1], to[j - 1]) -> result[--i] = --j
            best[i - 1][j] - GAP -> i--
            else -> j--
        }
    }
    var last = 0
    for (index in result.indices) if (result[index] < 0) result[index] = last else last = result[index]
    return result
}

private const val GAP = 0.6f

private fun likeness(one: String, other: String): Float = when {
    one == other -> if (one.isEmpty()) 1f else 2f
    one.isEmpty() || other.isEmpty() -> -0.4f
    one.startsWith(other) || other.startsWith(one) -> 1f
    one[0] == other[0] -> 0.5f
    else -> -0.5f
}

/** The consonants of a word that both scripts write, each in one letter. */
private fun sound(word: String): String {
    var plain = word.lowercase()
    for ((two, one) in DOUBLE) plain = plain.replace(two, one)
    return buildString {
        for (char in plain) {
            val letter = SOUNDS[char] ?: continue
            if (lastOrNull() != letter) append(letter)
        }
    }
}

private val WORD = Regex("\\S+")
private val DOUBLE = listOf("sh" to "ش", "ch" to "چ", "kh" to "ک", "gh" to "گ", "th" to "ت", "ph" to "پ", "پھ" to "پ")
private val SOUNDS = buildMap {
    listOf(
        "bب", "pپ", "tتٹط", "sسصثc", "jج", "cچ", "kکكقخqk", "dدڈ", "zزذضظژ", "rرڑ", "xش", "gگغ", "fف", "lل", "mم", "nنں",
    ).forEach { group -> group.forEach { put(it, group[0]) } }
}
