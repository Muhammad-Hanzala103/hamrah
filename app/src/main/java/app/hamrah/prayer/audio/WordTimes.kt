// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** When which word is recited. Kept as one line for a verse: "5|1,1300,4000|2,4010,5000". */
internal object WordTimes {
    /** From the answer of quran.com, whose rows are [index, word, start, end]. Null when it looks different. */
    fun compact(answer: String): String? = try {
        (Json.parseToJsonElement(answer).jsonObject["audio_files"] as? JsonArray)?.mapNotNull { file ->
            val verse = (file as JsonObject)["verse_key"]?.jsonPrimitive?.content?.substringAfter(":") ?: return@mapNotNull null
            val words = file["segments"]?.jsonArray.orEmpty().map { it.jsonArray }.filter { it.size >= 4 }
            (listOf(verse) + words.map { row -> row.drop(1).take(3).joinToString(",") { "${it.jsonPrimitive.int}" } }).joinToString("|")
        }?.joinToString("\n")?.ifEmpty { null }
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    fun parse(text: String): Map<Int, List<IntArray>> = text.lineSequence().mapNotNull { line ->
        val parts = line.split("|")
        val words = parts.drop(1).map { part -> part.split(",").mapNotNull(String::toIntOrNull).toIntArray() }.filter { it.size == 3 }
        parts[0].toIntOrNull()?.let { it to words }
    }.toMap()

    /** Signs of pause stand alone in the text but are no words. */
    private fun wordsIn(verse: String, head: Boolean, isBismillah: Boolean): List<MatchResult> {
        val all = WORD.findAll(verse).filter { word -> word.value.any { it in 'ء'..'ي' || it == 'ٱ' } }.toList()
        return if (!head) all else if (isBismillah) all.take(BISMILLAH) else all.drop(BISMILLAH)
    }

    /** What of [verse] a recording holds: everything, or its part before or after the Bismillah at its [head]. */
    fun wholeOf(verse: String, head: Boolean = false, isBismillah: Boolean = false): Pair<Int, Int>? =
        wordsIn(verse, head, isBismillah).takeIf { it.isNotEmpty() }?.let { it.first().range.first to it.last().range.last + 1 }

    /**
     * The word of [verse] heard at [millis]. Null when there are no published times, or when they do not fit
     * this text or this recording of [length]: a word is never guessed, the whole verse is marked then.
     * [head] tells whether the text begins with the four words of the Bismillah, which has a recording of its own.
     */
    fun wordAt(verse: String, times: List<IntArray>?, millis: Int, length: Int, head: Boolean = false, isBismillah: Boolean = false): Pair<Int, Int>? {
        if (times.isNullOrEmpty() || !fits(times, length)) return null
        val words = wordsIn(verse, head, isBismillah)
        if (times.maxOf { it[0] } != words.size) return null
        val said = times.lastOrNull { it[1] <= millis } ?: times.first()
        return words.getOrNull(said[0] - 1)?.let { it.range.first to it.range.last + 1 }
    }

    /** The times of another recording would run past the end of this one, or stop long before it. */
    private fun fits(times: List<IntArray>, length: Int): Boolean =
        times.zipWithNext().all { (one, next) -> one[1] <= next[1] } && length - times.maxOf { it[2] } in -250..9_000

    private const val BISMILLAH = 4
    private val WORD = Regex("\\S+")
}
