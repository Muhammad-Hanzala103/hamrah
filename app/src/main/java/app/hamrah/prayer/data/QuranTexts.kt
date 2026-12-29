// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import android.content.Context
import androidx.core.content.edit
import app.hamrah.prayer.ui.textLanguage
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What a source asks for from whoever shows its text. */
enum class TextTerms { FREE, NOT_FOR_EARNING, UNCHANGED }

/**
 * What the reader can put beside the text of the Quran. Each stands under the terms of its source. Those that may be
 * passed on are in the app; the phone brings the others when its owner chooses them. [id] is stored: never change it.
 */
enum class ReadingText(
    val id: String, val language: TextLanguage, val title: String, val titleUrdu: String, val holder: String, val terms: TextTerms, val link: String,
) {
    KANZ_UL_IMAN(
        "ur.kanzuliman", TextLanguage.URDU, "Kanz ul Iman", "کنز الایمان", "Ahmad Raza Khan · tanzil.net", TextTerms.NOT_FOR_EARNING, "https://tanzil.net/trans/",
    ),
    JUNAGARHI(
        "urdu_junagarhi", TextLanguage.URDU, "Muhammad Junagarhi", "محمد جوناگڑھی", "Rowwad Translation Center · QuranEnc.com", TextTerms.UNCHANGED,
        "https://quranenc.com/en/browse/urdu_junagarhi",
    ),
    ROWWAD(
        "english_rwwad", TextLanguage.ENGLISH, "Rowwad Translation Center", "رواد ترجمہ سینٹر", "QuranEnc.com", TextTerms.UNCHANGED,
        "https://quranenc.com/en/browse/english_rwwad",
    ),
    NOOR_INTERNATIONAL(
        "english_saheeh", TextLanguage.ENGLISH, "Noor International Center", "نور انٹرنیشنل سینٹر", "QuranEnc.com", TextTerms.UNCHANGED,
        "https://quranenc.com/en/browse/english_saheeh",
    ),

    /** The same words in the script of Pakistan and India, with its signs of pause. */
    INDOPAK(
        "indopak", TextLanguage.ARABIC, "Indo-Pak", "پاک و ہند کا رسم الخط", "fawazahmed0/quran-api", TextTerms.FREE, "https://github.com/fawazahmed0/quran-api",
    ),
    ;

    val isScript get() = this == INDOPAK

    /** Tanzil.net does not allow its list to be passed on, so this one text is not in the app. */
    val isInApp get() = this != KANZ_UL_IMAN

    companion object {
        /** Those worth offering to a reader of [language], the usual one first. */
        /** What stands under the verses until the reader decides; who reads Arabic needs none. */
        fun usualFor(language: TextLanguage): ReadingText? = when (language) {
            TextLanguage.URDU, TextLanguage.ROMAN -> JUNAGARHI
            TextLanguage.ENGLISH -> ROWWAD
            TextLanguage.ARABIC -> null
        }

        fun translationsFor(language: TextLanguage): List<ReadingText> = entries.filter { !it.isScript }.sortedBy { (it.language == TextLanguage.ENGLISH) != (language == TextLanguage.ENGLISH || language == TextLanguage.ARABIC) }
    }
}

/** One verse of such a text; [notes] are the footnotes of its source. */
data class ReadVerse(val text: String, val notes: String = "")

/** What is chosen, and what is on its way. */
data class QuranReading(
    val translation: ReadingText? = null, val script: ReadingText? = null,
    val loading: ReadingText? = null, val percent: Int = 0, val problem: FetchProblem? = null,
) {
    val chosen get() = translation to script
}

/** What [Library] needs to know of the chosen texts. */
interface ChosenTexts {
    val chosen: Pair<ReadingText?, ReadingText?>
    fun read(text: ReadingText): Map<AyahRef, ReadVerse>
}

/** The chosen texts: from the app itself, or brought once from their source as a whole and then read without a connection. */
class QuranTexts(context: Context, private val fetcher: Fetcher = Fetcher()) : ChosenTexts {
    private val folder = File(context.noBackupFilesDir, "texts")
    private val open: (String) -> InputStream = context.assets::open
    private val language = { context.resources.configuration.textLanguage() }
    private val prefs = context.getSharedPreferences("quran_texts", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val mutable = MutableStateFlow(QuranReading(translation(), chosenIn(SCRIPT)))
    val state: StateFlow<QuranReading> = mutable.asStateFlow()

    override val chosen get() = state.value.chosen

    init {
        // Version 1.0.0 brought these from the internet.
        ReadingText.entries.filter { it.isInApp }.forEach { file(it).delete() }
    }

    private fun chosenIn(key: String) = ReadingText.entries.firstOrNull { it.id == prefs.getString(key, null) }?.takeIf { it.isInApp || file(it).exists() }
    private fun translation() = if (prefs.contains(TRANSLATION)) chosenIn(TRANSLATION) else ReadingText.usualFor(language())

    /** After the language of the app was changed: whoever has not decided gets the usual translation of the new one. */
    fun followLanguage() = mutable.update { it.copy(translation = translation()) }
    private fun file(text: ReadingText) = File(folder, "${text.id}.gz")

    /** The version its source gave it; empty when the source has none. */
    fun versionOf(text: ReadingText): String = if (text.isInApp) open(pathOf(text.id)).bufferedReader().use { versionIn(it.readLine()) } else ""

    /** Shows [text] from now on, and brings it first when it is not here. */
    suspend fun choose(text: ReadingText) = lock.withLock {
        mutable.update { it.copy(loading = text, percent = 0, problem = null) }
        try {
            if (!text.isInApp && !file(text).exists()) withContext(Dispatchers.IO) { bring(text) }
            prefs.edit { putString(if (text.isScript) SCRIPT else TRANSLATION, text.id) }
            mutable.update { if (text.isScript) it.copy(script = text) else it.copy(translation = text) }
        } catch (failed: FetchException) {
            mutable.update { it.copy(problem = failed.problem) }
        } finally {
            mutable.update { it.copy(loading = null) }
        }
    }

    /** No translation, or the script of the app again. The file stays for the next time. */
    fun without(script: Boolean) {
        prefs.edit { putString(if (script) SCRIPT else TRANSLATION, NONE) }
        mutable.update { if (script) it.copy(script = null) else it.copy(translation = null) }
    }

    override fun read(text: ReadingText): Map<AyahRef, ReadVerse> = if (text.isInApp) open(pathOf(text.id)).bufferedReader().use { parse(it.readText()) } else try {
        GZIPInputStream(file(text).inputStream()).bufferedReader().use { parse(it.readText()) }
    } catch (_: IOException) {
        file(text).delete() // Damaged: it is offered again.
        without(text.isScript)
        emptyMap()
    }

    private suspend fun bring(text: ReadingText) {
        val raw = File(folder, "${text.id}.raw")
        val verses = try {
            fetcher.fetch("$TANZIL${text.id}&type=txt-2", raw, check = { fromTanzil(it.readText()).size == VERSES }, packed = true) { mutable.update { now -> now.copy(percent = 50) } }
            fromTanzil(raw.readText())
        } finally {
            raw.delete()
        }
        if (verses.size != VERSES) throw FetchException(FetchProblem.DAMAGED)
        val part = File(folder, "${text.id}.tmp")
        try {
            GZIPOutputStream(part.outputStream()).bufferedWriter().use { it.write(write(verses)) }
        } catch (error: IOException) {
            part.delete()
            throw FetchException(FetchProblem.FULL, error)
        }
        file(text).delete()
        if (!part.renameTo(file(text))) throw FetchException(FetchProblem.FULL)
    }

    companion object {
        private const val TRANSLATION = "translation"
        private const val SCRIPT = "script"

        /** Decided against one, which is not the same as not decided yet. */
        private const val NONE = ""
        private const val VERSES = 6236
        private const val TANZIL = "https://tanzil.net/trans/?transID="

        /** Made by tools/texts/texts.mjs. The first line of each file names version, source, title and address. */
        internal fun pathOf(id: String) = "texts/$id.txt"
        internal fun versionIn(head: String?) = head.orEmpty().removePrefix("#").substringBefore('|')

        /** "surah|ayah|text"; what stands behind a # belongs to the source. */
        internal fun fromTanzil(text: String): Map<AyahRef, ReadVerse> = text.lineSequence().mapNotNull { line ->
            val parts = line.split("|", limit = 3).takeIf { it.size == 3 && !line.startsWith("#") } ?: return@mapNotNull null
            AyahRef(parts[0].toIntOrNull() ?: return@mapNotNull null, parts[1].toIntOrNull() ?: return@mapNotNull null) to ReadVerse(parts[2].trim())
        }.toMap()

        /** Breaks of lines and the footnotes are put away in signs that no text uses. */
        internal fun write(verses: Map<AyahRef, ReadVerse>): String = verses.entries.joinToString("\n") { (ref, verse) ->
            "${ref.surah}|${ref.ayah}|" + (verse.text + if (verse.notes.isEmpty()) "" else "\u001F" + verse.notes).replace("\r", "").replace('\n', '\u001E')
        }

        internal fun parse(text: String): Map<AyahRef, ReadVerse> = text.lineSequence().filter { it.isNotEmpty() && !it.startsWith("#") }.associate { line ->
            val (surah, ayah, rest) = line.split("|", limit = 3)
            val whole = rest.replace('\u001E', '\n')
            AyahRef(surah.toInt(), ayah.toInt()) to ReadVerse(whole.substringBefore('\u001F'), whole.substringAfter('\u001F', ""))
        }
    }
}
