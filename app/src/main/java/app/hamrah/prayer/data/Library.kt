// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.io.InputStream
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json

/**
 * [arabic] is the Uthmani text, which is searched and compared. [shown] is what is read on the screen: the same or
 * the script the reader chose, and at the head of a surah the Bismillah on a line of its own. [translation] is empty
 * until the reader has chosen one; it stands in [language].
 */
data class Ayah(
    val surah: Int, val number: Int, val arabic: String, val translation: String = "", val shown: String = arabic,
    val language: TextLanguage = TextLanguage.URDU, val notes: String = "", private val letters: UrduRoman? = null,
) {
    /** The translation for a reader of [language]: Urdu in Latin letters for whoever reads Roman Urdu. */
    fun meaning(language: TextLanguage): String =
        if (language == TextLanguage.ROMAN && this.language == TextLanguage.URDU && letters != null) letters.toRoman(translation) else translation

    /** With the number in its ring, as printed at the end of every verse. */
    val withNumber get() = shown + ring

    /** Held to the last word, so a line never begins with the ring. */
    val ring get() = "\u2009\u2060\u06DD" + easternDigits("$number")
}

/** The digits as they stand in a printed Quran of our region; a point stays between them. */
fun easternDigits(number: String) = number.map { if (it in '0'..'9') '\u06F0' + (it - '0') else it }.joinToString("")

data class AyahRef(val surah: Int, val ayah: Int) {
    override fun toString() = "$surah:$ayah"

    companion object {
        fun parse(text: String): AyahRef? {
            val (surah, ayah) = text.split(":").mapNotNull(String::toIntOrNull).takeIf { it.size == 2 } ?: return null
            return AyahRef(surah, ayah)
        }
    }
}

/**
 * [n] is the number in the edition of the app, [ref] that of the Arabic numbering where it is another one.
 * [grades] are those of named scholars, as the source gives them: "Sahih · Zubair Ali Zai".
 * [from] says where the source found it, [about] explains it and [points] are what is learned from it; each in
 * English, Urdu and Arabic, and only in the collection of HadeethEnc.
 * [v] tells for every text in braces where it stands in the Quran, or is empty: see [QuotedVerse].
 */
@Serializable
data class Hadith(
    val n: String, val ar: String = "", val ur: String = "", val en: String = "", val ref: String? = null,
    val grades: List<String> = emptyList(), val v: List<String> = emptyList(),
    val from: List<String> = emptyList(), val about: List<String> = emptyList(), val points: List<List<String>> = emptyList(),
    /** Whom the translations name as the one it is told from; null where they do not say it plainly. Added by [HadithStore]. */
    @Transient val by: Narrator? = null,
    @Transient val verdict: HadithVerdict = HadithVerdict.NONE,
) {
    /** Which of the three texts of [from], [about] and [points] is for a reader of [language]. */
    fun place(language: TextLanguage) = when (language) {
        TextLanguage.ENGLISH -> 0
        TextLanguage.URDU, TextLanguage.ROMAN -> 1
        TextLanguage.ARABIC -> 2
    }
}

/** "2:158:0-158:16": the surah, then verse and word where a quotation begins and where it ends. Words count from 0. */
data class QuotedVerse(val surah: Int, val first: Int, val from: Int, val last: Int, val to: Int) {
    /** The quoted words as the Quran of the app has them; the number stands where a verse was quoted to its end. */
    fun shown(surah: List<Ayah>): String = (first..last).joinToString(" ") { number ->
        val ayah = surah[number - 1]
        val words = ayah.arabic.split(" ")
        val end = if (number == last) to else words.lastIndex
        // Behind the last word there may still be a sign.
        val isWhole = words.drop(end + 1).none { word -> word.any(Char::isLetter) }
        words.subList(if (number == first) from else 0, if (isWhole) words.size else end + 1).joinToString(" ") + if (isWhole) ayah.ring else ""
    }

    companion object {
        private val FORM = Regex("(\\d+):(\\d+):(\\d+)-(\\d+):(\\d+)")
        fun parse(text: String): QuotedVerse? = FORM.matchEntire(text)?.destructured?.let { (s, a, i, b, j) -> QuotedVerse(s.toInt(), a.toInt(), i.toInt(), b.toInt(), j.toInt()) }
    }
}

/** How many texts a collection has in each language. */
@Serializable
data class HadithCounts(val all: Int, val arabic: Int, val english: Int, val urdu: Int)

@Serializable
data class HadithBook(
    val id: Int, val name: String, val count: Int,
    /** How many hadiths have each [HadithVerdict], in its order. */
    val grades: List<Int> = emptyList(),
)

@Serializable
data class HadithRef(val book: Int, val n: String)

/** A large prime, so that neighbouring days do not show neighbouring hadiths. */
private const val DAILY_STEP = 7919L

@Serializable
data class HadithIndex(val books: List<HadithBook>, val daily: List<HadithRef> = emptyList(), val counts: HadithCounts? = null) {
    /** The same hadith for everybody on a given day. */
    fun of(date: LocalDate): HadithRef = daily[Math.floorMod(date.toEpochDay() * DAILY_STEP, daily.size.toLong()).toInt()]
}

/** The Quran and what else is read, from the app itself; [texts] are what the reader chose to stand beside the Quran. */
class Library(private val open: (path: String) -> InputStream, private val texts: ChosenTexts? = null) {
    private val lock = Mutex()
    private var quran: Map<Int, List<Ayah>>? = null

    /** What [quran] was put together with. */
    private var quranWith: Pair<ReadingText?, ReadingText?>? = null
    private var hadithIndex: HadithIndex? = null
    private var urduRoman: UrduRoman? = null
    private val romanLock = Mutex()
    private val sections = mutableMapOf<Section, List<Topic>>()
    private var contentIndex: ContentIndex? = null
    private var verseTexts: List<Pair<Ayah, String>>? = null
    private var sameWords: SameWordsIndex? = null

    /** Where the words of one page occur again. */
    suspend fun sameWords(first: AyahRef, last: AyahRef): List<SameWords> {
        val quran = quran()
        val index = lock.withLock {
            sameWords ?: withContext(Dispatchers.Default) { SameWordsIndex((1..114).flatMap(quran::getValue)) }.also { sameWords = it }
        }
        fun placeOf(ref: AyahRef) = (1 until ref.surah).sumOf { quran.getValue(it).size } + ref.ayah - 1
        return withContext(Dispatchers.Default) { index.of(placeOf(first), placeOf(last)) }
    }

    /** How Urdu is written in Latin letters: the list made for translations first, then the words of the app's own texts. */
    suspend fun urduRoman(): UrduRoman = romanLock.withLock {
        urduRoman ?: withContext(Dispatchers.IO) {
            fun lines(path: String) = text(path).lineSequence().map { it.split('\t') }.filter { it.size == 2 }
            UrduRoman.parse(lines("urdu-roman.txt").map { (urdu, roman) -> urdu to roman }, lines("roman-urdu.txt").map { (roman, urdu) -> urdu to roman })
        }.also { urduRoman = it }
    }

    suspend fun surah(number: Int): List<Ayah> = quran().getValue(number)

    suspend fun quran(): Map<Int, List<Ayah>> = lock.withLock {
        val chosen = texts?.chosen
        quran?.takeIf { quranWith == chosen } ?: withContext(Dispatchers.Default) {
            val meaning = chosen?.first?.let { texts?.read(it) }.orEmpty()
            // Signs of pause stand on a space that Android stretches in a full line, but forgets when it is
            // asked for the place of a letter. This one is never stretched.
            val script = chosen?.second?.let { texts?.read(it) }.orEmpty().mapValues { it.value.text.replace('\u00A0', '\u202F') }
            val own = verses("quran/quran-uthmani.txt")
            val letters = if (chosen?.first?.language == TextLanguage.URDU) urduRoman() else null
            val opening = AyahRef(1, 1)
            val bismillah = script[opening] ?: own.first().third
            own.map { (surah, ayah, text) ->
                val ref = AyahRef(surah, ayah)
                val isHead = ayah == 1 && surah != 1 && surah != 9
                // Tanzil writes the four words of the Bismillah before the first verse.
                val arabic = if (isHead) text.split(" ").drop(BISMILLAH).joinToString(" ") else text
                Ayah(
                    surah, ayah, arabic, meaning[ref]?.text.orEmpty(), (if (isHead) bismillah + "\n" else "") + (script[ref] ?: arabic),
                    chosen?.first?.language ?: TextLanguage.URDU, meaning[ref]?.notes.orEmpty(), letters,
                )
            }.groupBy { it.surah }
        }.also {
            quran = it
            quranWith = chosen
            verseTexts = null
            sameWords = null
        }
    }

    suspend fun hadithIndex(): HadithIndex = lock.withLock {
        hadithIndex ?: withContext(Dispatchers.IO) {
            Json.decodeFromString<HadithIndex>(text("hadith/enc/index.json"))
        }.also { hadithIndex = it }
    }

    suspend fun hadiths(book: Int): List<Hadith> = withContext(Dispatchers.IO) {
        Json.decodeFromString(text("hadith/enc/$book.json"))
    }

    suspend fun hadithOf(date: LocalDate): Pair<HadithBook, Hadith> {
        val index = hadithIndex()
        val ref = index.of(date)
        return index.books.first { it.id == ref.book } to hadiths(ref.book).first { it.n == ref.n }
    }

    suspend fun topics(section: Section): List<Topic> = lock.withLock { topicsLocked(section) }

    private suspend fun topicsLocked(section: Section) = sections[section] ?: withContext(Dispatchers.IO) {
        Json.decodeFromString<List<Topic>>(text("content/${section.file}.json"))
    }.also { sections[section] = it }

    suspend fun content(): ContentIndex = lock.withLock {
        contentIndex ?: Section.entries.associateWith { topicsLocked(it) }
            .let { all -> withContext(Dispatchers.Default) { ContentIndex(all) } }
            .also { contentIndex = it }
    }

    private val braces = Regex("\\{([^{}]*)\\}")

    /** The Arabic of [hadith] with the quoted verses in the script of the Quran, their signs of pause and numbers. */
    suspend fun arabicOf(hadith: Hadith): String {
        if (hadith.v.none(String::isNotEmpty)) return hadith.ar
        val verses = quran()
        var turn = 0
        return braces.replace(hadith.ar) { quote ->
            val place = hadith.v.getOrNull(turn++)?.let(QuotedVerse::parse)
            if (place == null) quote.value else "\uFD3F" + place.shown(verses.getValue(place.surah)) + "\uFD3E"
        }
    }

    /** The Arabic of a [Point], with its verses taken from the Quran text of the app. */
    suspend fun arabicOf(point: Point): String? {
        val arabic = point.arabic ?: return null
        val places = quranPlaces(arabic) ?: return arabic
        val verses = quran().getValue(places.first().surah)
        return places.joinToString(" ") { verses[it.ayah - 1].withNumber }
    }

    /** Verses in which the Arabic or the translation holds every word. */
    suspend fun searchQuran(query: String, limit: Int = 30): List<Ayah> {
        val words = TextSearch.words(query)
        if (words.isEmpty()) return emptyList()
        val all = quran()
        return withContext(Dispatchers.Default) {
            val texts = verseTexts ?: all.values.flatten()
                .map { it to TextSearch.normal(it.arabic) + " | " + TextSearch.normal(it.translation) + " | " + TextSearch.normal(it.meaning(TextLanguage.ROMAN)) }.also { verseTexts = it }
            texts.asSequence().filter { TextSearch.holdsAll(it.second, words) }.map { it.first }.take(limit).toList()
        }
    }

    /**
     * The verses in [recited], as voice typing wrote it down: either several whole verses of one
     * surah in their order, or the single verse that fits best.
     */
    suspend fun versesLike(recited: String): List<Ayah> {
        fun wordsOf(text: String) = TextSearch.skeleton(text).split(" ").filter { it.length > 1 }.toSet()
        val words = wordsOf(recited)
        if (words.isEmpty()) return emptyList()
        val all = quran()
        return withContext(Dispatchers.Default) {
            var together = emptyList<Ayah>()
            var covered = 0.0
            var single: Ayah? = null
            var likeness = 0.4
            for (verses in all.values) {
                val whole = mutableListOf<Ayah>()
                val heard = mutableSetOf<String>()
                for (ayah in verses) {
                    val verse = wordsOf(ayah.arabic)
                    val shared = verse.filter { it in words }
                    val score = 2.0 * shared.size / (verse.size + words.size)
                    if (score > likeness) {
                        likeness = score
                        single = ayah
                    }
                    if (verse.size >= 2 && shared.size >= verse.size * 0.7) {
                        whole += ayah
                        heard += shared
                    }
                }
                if (heard.size.toDouble() / words.size > covered) {
                    covered = heard.size.toDouble() / words.size
                    together = whole
                }
            }
            if (covered >= likeness && covered >= 0.5) together.take(12) else listOfNotNull(single)
        }
    }

    /** Lines of the Tanzil format "surah|ayah|text"; comments and the licence are skipped. */
    private fun verses(path: String): List<Triple<Int, Int, String>> =
        text(path).lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map {
            val (surah, ayah, verse) = it.split("|", limit = 3)
            Triple(surah.toInt(), ayah.toInt(), verse)
        }.toList()

    private fun text(path: String) = open(path).bufferedReader().use { it.readText() }

    private companion object {
        const val BISMILLAH = 4
    }
}
