// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

/** Where the parts of the Quran begin in the copies of Pakistan and India, and what stands in their margins. */
object Mushaf {
    /** The verse a para is named after, and how many of its first words are the name. The first para begins with the Fatihah. */
    private val named = ("2:1 1,2:142 1,2:253 2,3:92 2,4:24 1,4:148 3,5:83 2,6:111 2,7:88 2,8:41 1,9:94 1,11:6 3,12:53 2,15:2 1,17:1 2," +
        "18:75 2,21:1 2,23:1 2,25:21 2,27:60 2,29:45 3,33:31 2,36:22 2,39:32 2,41:47 2,46:1 1,51:31 3,58:1 3,67:1 2,78:1 1")
        .split(",").map { it.split(" ").let { (place, words) -> AyahRef.parse(place)!! to words.toInt() } }

    /** The first verse of every para. */
    val paras: List<AyahRef> = named.mapIndexed { index, (place, _) -> if (index == 0) AyahRef(1, 1) else place }
    private val manzils = listOf(1, 5, 10, 17, 26, 37, 50)

    fun paraOf(place: AyahRef): Int = paras.indexOfLast { it.surah < place.surah || it.surah == place.surah && it.ayah <= place.ayah } + 1
    fun manzilOf(surah: Int): Int = manzils.indexOfLast { it <= surah } + 1

    /** The opening words, as they stand in the text. */
    fun paraName(para: Int, quran: Map<Int, List<Ayah>>): String {
        val (place, words) = named[para - 1]
        return quran.getValue(place.surah)[place.ayah - 1].shown.substringAfter('\n').split(" ").filter { word -> word.any(Char::isLetter) }.take(words).joinToString(" ").let { if (it.startsWith("و")) it.replaceFirst("\u0651", "") else it }
    }

    fun para(number: Int, quran: Map<Int, List<Ayah>>): List<Ayah> {
        val first = paras[number - 1]
        val next = paras.getOrNull(number)
        return (first.surah..(next?.surah ?: 114)).flatMap { quran.getValue(it) }
            .filter { (it.surah > first.surah || it.number >= first.ayah) && (next == null || it.surah < next.surah || it.number < next.ayah) }
    }

    /** The last verse of every ruku, surah by surah, as the printed copies count them: 558. */
    private val rukuEnds: List<Set<Int>> = (
        "7 7,20,29,39,46,59,61,71,82,86,96,103,112,121,129,141,147,152,163,167,176,182,188,196,210,216,221,228,231,235,242,248,253,257,260,266,273,281,283,286 " +
        "9,20,30,41,54,63,71,80,91,101,109,120,129,143,148,155,171,180,189,200 " +
        "10,14,22,25,33,42,50,59,70,76,87,91,96,100,104,112,115,126,134,141,152,162,171,176 5,11,19,26,34,43,50,56,66,77,86,93,100,108,115,120 " +
        "10,20,30,41,50,55,60,70,82,90,94,100,110,121,129,140,144,150,154,165 " +
        "10,25,31,39,47,53,58,64,72,84,93,99,108,126,129,141,147,151,157,162,171,181,188,206 10,19,28,37,44,48,58,64,69,75 " +
        "6,16,24,29,37,42,59,66,72,80,89,99,110,118,122,129 10,20,30,40,53,60,70,82,92,103,109 8,24,35,49,60,68,83,95,109,123 " +
        "6,20,29,35,42,49,57,68,79,93,104,111 7,18,26,31,37,43 6,12,21,27,34,41,52 15,25,44,60,79,99 9,21,25,34,40,50,60,65,70,76,83,89,100,110,119,128 " +
        "10,22,30,40,52,60,70,77,84,93,100,111 12,17,22,31,44,49,53,59,70,82,101,110 15,40,50,65,82,98 24,54,76,89,104,115,128,135 10,29,41,50,75,93,112 " +
        "10,22,25,33,38,48,57,64,72,78 22,32,50,77,92,118 10,20,26,34,40,50,57,61,64 9,20,34,44,60,77 9,33,51,68,104,122,140,159,175,191,227 " +
        "14,31,44,58,66,82,93 13,21,28,42,50,60,75,82,88 13,22,30,44,51,63,69 10,19,27,40,53,60 11,19,30,34 11,22,30 8,20,27,34,40,52,58,68,73 " +
        "9,21,30,36,45,54 7,14,26,37,45 12,32,50,67,83 21,74,113,138,182 14,26,40,64,88 9,21,31,41,52,63,70,75 9,20,27,37,50,60,68,78,85 8,18,25,32,44,54 " +
        "9,19,29,43,53 15,25,35,45,56,67,89 29,42,59 11,21,26,37 10,20,26,35 11,19,28,38 10,17,26,29 10,18 15,29,45 23,46,60 28,49 25,32,62 22,40,55 25,45,78 " +
        "40,74,96 10,19,25,29 6,13,22 10,17,24 6,13 9,14 8,11 8,11 10,18 7,12 7,12 14,30 33,52 37,52 35,44 20,28 19,28 19,20 31,56 30,40 22,31 40,50 30,40 " +
        "26,46 42 29 19 36 25 22 17 19 26 30 20 15 21 11 8 8 19 5 8 8 11 11 8 3 9 5 4 7 3 6 3 5 4 5 6"
        ).split(" ").map { ends -> ends.split(",").mapTo(mutableSetOf(), String::toInt) }

    fun endsRuku(ayah: Ayah): Boolean = ayah.number in rukuEnds[ayah.surah - 1]

    /** The ruku of its surah in which verse [ayah] stands. */
    fun rukuOf(ayah: Int, surah: List<Ayah>): Int = surah.take(ayah - 1).count(::endsRuku) + 1

    /** How far a reader is who has read [verses] up to and with [last]. */
    fun rukusUntil(last: AyahRef, verses: List<Ayah>): Rukus =
        Rukus(verses.filter { it.surah < last.surah || it.surah == last.surah && it.number <= last.ayah }.count(::endsRuku), verses.count(::endsRuku))
}

/** Rukus that are finished, of [all]. */
data class Rukus(val passed: Int, val all: Int)

/** Words of a verse, counted like in [QuotedVerse], that stand in the same order in a few other places. */
data class SameWords(val place: AyahRef, val from: Int, val to: Int, val elsewhere: List<AyahRef>)

/**
 * Finds where the same words occur again, as some printed copies note it in the margin for those who learn by
 * heart. Only the text itself is compared; phrases found in more than [MOST] places are too common to help.
 */
class SameWordsIndex(private val verses: List<Ayah>) {
    /** For every word of the Quran its verse in [verses], its place in the verse and the word itself as a number. */
    private val verse: IntArray
    private val place: IntArray
    private val word: IntArray
    private val firstWord = IntArray(verses.size + 1)
    private val places: Map<Long, List<Int>>

    init {
        val ids = HashMap<String, Int>()
        val all = mutableListOf<Triple<Int, Int, Int>>()
        verses.forEachIndexed { index, ayah ->
            firstWord[index] = all.size
            ayah.shown.substringAfter('\n').split(" ").forEachIndexed { at, text ->
                val plain = TextSearch.skeleton(text)
                if (plain.isNotBlank()) all += Triple(index, at, ids.getOrPut(plain) { ids.size })
            }
        }
        firstWord[verses.size] = all.size
        verse = IntArray(all.size) { all[it].first }
        place = IntArray(all.size) { all[it].second }
        word = IntArray(all.size) { all[it].third }
        val found = HashMap<Long, MutableList<Int>>()
        for (at in word.indices) keyAt(at)?.let { found.getOrPut(it) { ArrayList(1) } += at }
        places = found.filterValues { it.size in 2..MOST }
    }

    /** Null when the phrase would reach into the next verse. */
    private fun keyAt(at: Int): Long? {
        if (at + LENGTH > word.size || verse[at + LENGTH - 1] != verse[at]) return null
        return (0 until LENGTH).fold(0L) { key, step -> (key shl 15) or word[at + step].toLong() }
    }

    private fun sameFrom(one: Int, other: Int): Int {
        var length = 0
        while (one + length < word.size && other + length < word.size && word[one + length] == word[other + length] &&
            verse[one + length] == verse[one] && verse[other + length] == verse[other]
        ) length++
        return length
    }

    /** The longest phrases of the verses from [first] to [last], both places in the list this was made from. */
    fun of(first: Int, last: Int): List<SameWords> {
        val found = mutableListOf<Pair<Int, SameWords>>()
        var at = firstWord[first]
        while (at < firstWord[last + 1]) {
            val others = keyAt(at)?.let(places::get)?.filter { verse[it] !in first..last }.orEmpty()
            if (others.isEmpty()) {
                at++
                continue
            }
            val length = others.maxOf { sameFrom(at, it) }
            val same = others.filter { sameFrom(at, it) == length }.map { refOf(verse[it]) }.distinct()
            found += length to SameWords(refOf(verse[at]), place[at], place[at + length - 1], same)
            at += length
        }
        return found.sortedByDescending { it.first }.map { it.second }
    }

    private fun refOf(index: Int) = AyahRef(verses[index].surah, verses[index].number)

    private companion object {
        const val LENGTH = 4
        const val MOST = 4
    }
}
