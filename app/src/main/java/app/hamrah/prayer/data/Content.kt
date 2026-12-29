// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.Native
import kotlinx.serialization.Serializable

/** The chapters of reading matter shipped with the app, one file each below assets/content. */
enum class Section(val file: String) {
    KALIMAS("kalimas"),
    BASICS("basics"),
    NAMAZ("namaz"),
    DUAS("duas"),
    ROZA("roza"),
    ZAKAT("zakat"),
    HAJJ("hajj"),
    NAMES_ALLAH("names_allah"),
    NAMES_PROPHET("names_prophet"),
    HISTORY("history"),
    MASAIL_WOMEN("masail_women"),
    MASAIL_MEN("masail_men"),
    NIKAH("nikah"),
    CLEAN("clean"),
    HUQUQ("huquq"),
    NEWBORN("newborn"),

    /** One topic for every entry of IslamicDay, shown in the calendar. */
    DAYS("days"),
}

/** Order of the texts in the files. */
enum class TextLanguage {
    ENGLISH, URDU, ROMAN, ARABIC;

    val isRtl get() = this == URDU || this == ARABIC

    /** Readers of Urdu in either script get the Urdu edition of the Quran under a verse. */
    val readsUrdu get() = this == URDU || this == ROMAN
}

private val URDU_LETTERS = "ٹڈڑںےۓگچپ".toSet()

/** Whether a text is mainly in the script of Arabic and Urdu, not in Latin letters. */
fun isArabicScript(text: String): Boolean = text.count { it in '\u0600'..'\u06FF' && it.isLetter() } * 2 > text.count(Char::isLetter)

/** Whether a text is Urdu in its own script: it uses letters that Arabic does not have. */
fun isUrdu(text: String): Boolean = text.any { it in URDU_LETTERS } && isArabicScript(text)

private val VOWELLED = Regex("\\S*[\u064B-\u0652\u0670]\\S*(?:\\s+\\S*[\u064B-\u0652\u0670]\\S*)*")
private val VOWEL_SIGNS = '\u064B'..'\u0652'

/**
 * Arabic quoted in an Urdu text: words with all their vowel signs, one after the other. Single signs, as in an
 * izafat or in the name of Allah, are Urdu as well.
 */
fun arabicIn(urdu: String): List<IntRange> = VOWELLED.findAll(urdu).filter { run ->
    val signs = run.value.count { it in VOWEL_SIGNS || it == '\u0670' }
    signs >= 3 && signs >= run.value.split(' ', '\n').size * 3 / 2 && run.value.none { it in URDU_LETTERS }
}.map { it.range }.toList()

@Serializable
data class Topic(
    val id: String,
    val title: List<String>,
    /** English, Urdu, Roman Urdu, the original Arabic, the source and the explanation in Arabic; the last three may be missing or empty. */
    val points: List<List<String>>,
    /** Id of one YouTube video in Urdu, for Urdu and Roman Urdu alike. */
    val video: String? = null,
    /** Id of one with an English speaker. Without it English readers see no link. */
    val videoEn: String? = null,
    /** Only when the Urdu video is much longer than ten minutes. */
    val videoMinutes: Int? = null,
) {
    fun video(language: TextLanguage) = when (language) {
        TextLanguage.ENGLISH -> videoEn
        TextLanguage.URDU, TextLanguage.ROMAN -> video
        TextLanguage.ARABIC -> null
    }

    fun title(language: TextLanguage) = title.getOrElse(language.ordinal) { title[0] }
    val entries: List<Point> get() = points.map(::Point)
}

@JvmInline
value class Point(private val parts: List<String>) {
    fun text(language: TextLanguage): String =
        if (language == TextLanguage.ARABIC) inArabic.orEmpty() else parts[language.ordinal]

    /** In the order of [TextLanguage]. */
    val texts: List<String> get() = TextLanguage.entries.map(::text)

    /** The explanation in Arabic, not the quoted original. */
    val inArabic: String? get() = parts.getOrNull(5)?.takeIf(String::isNotEmpty)

    /** Written out, or a place in the Quran such as "@2:255" or "@112:1-4". */
    val arabic: String? get() = parts.getOrNull(3)?.takeIf(String::isNotEmpty)
    val source: String? get() = parts.getOrNull(4)?.takeIf(String::isNotEmpty)
}

/** "@112:1-4" as single verses; null when the Arabic is written out. */
fun quranPlaces(arabic: String): List<AyahRef>? {
    if (!arabic.startsWith("@")) return null
    val (surah, verses) = arabic.drop(1).split(":")
    val range = verses.split("-").map(String::toInt)
    return (range.first()..range.last()).map { AyahRef(surah.toInt(), it) }
}

data class ContentHit(val section: Section, val topic: Topic, val point: Point, val score: Double)

/** Finds words whichever way they are written: with or without vowel signs, in Arabic or Urdu letters. See core/src/text.rs. */
object TextSearch {
    /** Roman Urdu has no fixed spelling: "Janazah" and "janaza", "azaan" and "azan", "rozay" and "roze" are the same here. */
    fun normal(text: String): String = Native.normal(text)

    /** Without the letter alif, which the Uthmani text often leaves to a small sign. */
    fun skeleton(text: String) = normal(text).replace("ا", "").replace("ء", "")

    /** Empty when nothing worth searching for was typed. */
    fun words(query: String): List<String> = Native.words(query).toList()

    /** How many letters differ, are missing, too many or have changed places; anything above [most] counts as one more than that. */
    fun distance(a: String, b: String, most: Int): Int = Native.distance(a, b, most)

    /** The numbers of the lines that hold every word. The text of [lines] is already in [normal] form; what stands before a tab is not part of it. */
    fun holding(lines: ByteArray, words: List<String>): Set<Int> = Native.holding(lines, words.toTypedArray()).toSet()

    /** A text already in [normal] form holds every word. */
    fun holdsAll(normalText: String, words: List<String>) = words.isNotEmpty() && words.all { it in normalText }
}

/** The search over everything in assets/content. Answers a question by the texts that share most of its words. */
class ContentIndex(sections: Map<Section, List<Topic>>) {
    private class Entry(val section: Section, val topic: Topic, val point: Point) {
        val title = " " + TextSearch.normal(topic.title.joinToString(" ")) + " "
        val body = " " + TextSearch.normal((point.texts + listOfNotNull(point.source)).joinToString(" ")) + " "
    }

    private val entries = sections.flatMap { (section, topics) ->
        topics.flatMap { topic -> topic.entries.map { Entry(section, topic, it) } }
    }

    private companion object {
        const val LIST = 39
        const val UNKNOWN = 0.5
    }

    /** Every word of the texts in its plain form, with the way it is mostly written. */
    private val written: Map<String, String> by lazy {
        val seen = HashMap<String, HashMap<String, Int>>()
        val word = Regex("[\\p{L}\\p{M}\u0027’]+")
        entries.forEach { entry ->
            (entry.topic.title + entry.point.texts).forEach { text ->
                word.findAll(text).forEach { match ->
                    val plain = TextSearch.normal(match.value)
                    if (plain.length > 2 && ' ' !in plain) seen.getOrPut(plain, ::HashMap).merge(match.value.lowercase(), 1, Int::plus)
                }
            }
        }
        seen.mapValues { (_, forms) -> forms.maxBy { it.value }.key }
    }

    /** [query] with the words nobody knows here replaced by the nearest known ones, or null when nothing is nearer. */
    fun corrected(query: String): String? {
        val words = TextSearch.words(query)
        var changed = false
        val better = words.map { word ->
            if (word.length < 4 || written.keys.any { word in it }) return@map written[word] ?: word
            val allowed = if (word.length > 6) 2 else 1
            val near = written.keys.map { it to TextSearch.distance(word, it, allowed) }.filter { it.second <= allowed }
                .minWithOrNull(compareBy({ it.second }, { it.first[0] != word[0] }, { it.first }))
            if (near == null) word else written.getValue(near.first).also { changed = true }
        }
        return better.joinToString(" ").takeIf { changed }
    }

    /** With [whole] the words that stand nowhere count too, so a question about something else finds nothing by one chance word. */
    fun search(query: String, limit: Int = 30, without: Set<Section> = emptySet(), whole: Boolean = false): List<ContentHit> {
        val words = TextSearch.words(query)
        if (words.isEmpty()) return emptyList()
        // Rare words say more about what is meant than common ones.
        val weights = words.associateWith { word ->
            val found = entries.count { word in it.title || word in it.body }
            if (found == 0) 0.0 else 1.0 / (1 + kotlin.math.ln(found.toDouble()))
        }
        val known = weights.values.sum()
        if (known == 0.0) return emptyList()
        val total = if (whole) known + UNKNOWN * weights.values.count { it == 0.0 } else known
        return entries.filter { it.section !in without }.mapNotNull { entry ->
            val score = words.sumOf { word ->
                val weight = weights.getValue(word)
                when {
                    " $word " in entry.title -> 2.0 * weight
                    word in entry.title -> 1.5 * weight
                    " $word " in entry.body -> 1.0 * weight
                    word in entry.body -> 0.7 * weight
                    else -> 0.0
                }
            }
            if (score < total * 0.5) null else ContentHit(entry.section, entry.topic, entry.point, score)
        }.sortedByDescending { it.score }
            // The best point stands for its topic; in a list of names every entry is an answer of its own.
            .distinctBy { if (it.topic.points.size > LIST) it.point else it.topic.id }.take(limit)
    }
}
