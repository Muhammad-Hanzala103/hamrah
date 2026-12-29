// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import android.content.Context
import androidx.core.content.edit
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One explanation; verses that are explained together share it. */
data class Explained(val first: Int, val last: Int, val text: String)

/** Short explanations in Arabic from QuranEnc.com. [id] is stored and stands in addresses: never change it. */
enum class TafsirText(val id: String, val title: String, val holder: String) {
    MUYASSAR("arabic_moyassar", "التفسير الميسر", "King Fahd Complex · QuranEnc.com"),
    MUKHTASAR("arabic_mokhtasar", "المختصر في تفسير القرآن الكريم", "Tafsir Center · QuranEnc.com"),
}

/** The explanation of the verses, from the app itself. */
class Tafsir(context: Context) {
    private val open: (String) -> InputStream = context.assets::open
    private val old = File(context.noBackupFilesDir, "tafsir")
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

    suspend fun surah(number: Int): List<Explained> = lock.withLock {
        last?.takeIf { it.first == number }?.second ?: withContext(Dispatchers.IO) {
            old.deleteRecursively() // Version 1.0.0 brought it from the internet.
            open(QuranTexts.pathOf(source.value.id)).bufferedReader().useLines { read(it, number) }
        }.also { last = number to it }
    }

    companion object {
        private const val ALL = "everywhere"

        private const val SOURCE = "source"

        /** Verses that follow each other with the same words are explained together. */
        internal fun read(lines: Sequence<String>, surah: Int): List<Explained> = buildList {
            val here = lines.dropWhile { !it.startsWith("$surah|") }.takeWhile { it.startsWith("$surah|") }.joinToString("\n")
            for ((ref, verse) in QuranTexts.parse(here)) {
                if (verse.text.isEmpty()) continue
                val before = lastOrNull()
                if (before != null && before.text == verse.text && before.last == ref.ayah - 1) set(lastIndex, before.copy(last = ref.ayah))
                else add(Explained(ref.ayah, ref.ayah, verse.text))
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
