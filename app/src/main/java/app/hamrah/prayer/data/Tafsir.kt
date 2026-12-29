// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import android.content.Context
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** One explanation; verses that are explained together share it. */
data class Explained(val first: Int, val last: Int, val text: String)

/** Short explanations in Arabic from QuranEnc.com. [id] is stored and stands in addresses: never change it. */
enum class TafsirText(val id: String, val title: String, val holder: String) {
    MUYASSAR("arabic_moyassar", "التفسير الميسر", "King Fahd Complex · QuranEnc.com"),
    MUKHTASAR("arabic_mokhtasar", "المختصر في تفسير القرآن الكريم", "Tafsir Center · QuranEnc.com"),
}

/**
 * The explanation of the verses. The app does not bring it along: the text of a surah comes from its source when it
 * is first opened and then stays on the phone, pressed together.
 */
class Tafsir(context: Context, private val fetcher: Fetcher = Fetcher()) {
    private val home = File(context.noBackupFilesDir, "tafsir")
    private val prefs = context.getSharedPreferences("tafsir", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var last: Pair<Int, List<Explained>>? = null

    private val state = MutableStateFlow(prefs.getBoolean(ALL, false))

    /** Whether it stands under every verse, or only where it is opened. */
    val everywhere: StateFlow<Boolean> = state.asStateFlow()

    private val source = MutableStateFlow(TafsirText.entries.firstOrNull { it.id == prefs.getString(SOURCE, null) } ?: TafsirText.MUYASSAR)
    val text: StateFlow<TafsirText> = source.asStateFlow()

    suspend fun choose(text: TafsirText) = lock.withLock {
        prefs.edit { putString(SOURCE, text.id) }
        source.value = text
        last = null
    }

    fun setEverywhere(on: Boolean) {
        prefs.edit { putBoolean(ALL, on) }
        state.value = on
    }

    /** From the phone if it is there, otherwise from the internet. Throws a [FetchException]. */
    suspend fun surah(number: Int, verses: Int): List<Explained> = lock.withLock {
        last?.takeIf { it.first == number }?.second ?: withContext(Dispatchers.IO) {
            val folder = File(home, source.value.id)
            val kept = File(folder, "$number.gz")
            read(kept, verses) ?: load(number, folder, kept, verses)
        }.also { last = number to it }
    }

    private fun read(kept: File, verses: Int): List<Explained>? = try {
        if (kept.exists()) GZIPInputStream(kept.inputStream()).bufferedReader().use { parse(it.readText(), verses) } else null
    } catch (_: IOException) {
        null // Damaged: it is brought again.
    }

    private suspend fun load(number: Int, folder: File, kept: File, verses: Int): List<Explained> {
        val raw = File(folder, "$number.json")
        raw.delete()
        fetcher.fetch("${QuranTexts.QURANENC}/translation/sura/${source.value.id}/$number", raw, check = { parse(it.readText(), verses) != null }, packed = true)
        val text = raw.readText()
        val part = File(folder, "$number.tmp")
        GZIPOutputStream(part.outputStream()).bufferedWriter().use { it.write(text) }
        kept.delete()
        part.renameTo(kept)
        raw.delete()
        return parse(text, verses).orEmpty()
    }

    companion object {
        private const val ALL = "everywhere"

        private const val SOURCE = "source"

        /** Null when it is not the explanation of a surah with that many [verses]. */
        internal fun parse(text: String, verses: Int): List<Explained>? {
            val entries = QuranTexts.answerOf(text).entries.sortedBy { it.key.ayah }
            if (entries.isEmpty() || entries.any { it.key.ayah !in 1..verses }) return null
            return buildList {
                for ((ref, verse) in entries) {
                    val said = verse.text
                    if (said.isEmpty()) continue
                    val before = lastOrNull()
                    if (before != null && before.text == said && before.last == ref.ayah - 1) set(lastIndex, before.copy(last = ref.ayah))
                    else add(Explained(ref.ayah, ref.ayah, said))
                }
            }
        }

        /** Shorter paragraphs of whole sentences: easier to read, and to lay out. */
        internal fun paragraphs(text: String, about: Int = 500): List<String> = text.split("\n").filter(String::isNotBlank).flatMap { block ->
            val parts = mutableListOf(StringBuilder())
            for (sentence in SENTENCE.findAll(block)) {
                if (parts.last().length >= about) parts += StringBuilder()
                parts.last().append(sentence.value)
            }
            parts.map { it.trim().toString() }.filter(String::isNotEmpty)
        }

        private val SENTENCE = Regex("[^۔.؟!]+[۔.؟!]*[”’\"')\\]]*\\s*|[۔.؟!]+")
    }
}
