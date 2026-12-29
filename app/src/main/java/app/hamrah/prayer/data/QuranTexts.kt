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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** What a source asks for from whoever shows its text. */
enum class TextTerms { FREE, NOT_FOR_EARNING, UNCHANGED }

/**
 * What the reader can put beside the text of the Quran. None of it comes with the app: each stands under the terms of
 * its source, so the phone brings it from there when its owner chooses it. [id] is stored: never change it.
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

    companion object {
        /** Those worth offering to a reader of [language], the usual one first. */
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

/** The chosen texts on this phone: brought once from their source as a whole, then read without a connection. */
class QuranTexts(context: Context, private val fetcher: Fetcher = Fetcher()) : ChosenTexts {
    private val folder = File(context.noBackupFilesDir, "texts")
    private val prefs = context.getSharedPreferences("quran_texts", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val mutable = MutableStateFlow(QuranReading(chosenIn(TRANSLATION), chosenIn(SCRIPT)))
    val state: StateFlow<QuranReading> = mutable.asStateFlow()

    override val chosen get() = state.value.chosen

    private fun chosenIn(key: String) = ReadingText.entries.firstOrNull { it.id == prefs.getString(key, null) }?.takeIf { file(it).exists() }
    private fun file(text: ReadingText) = File(folder, "${text.id}.gz")

    /** The version its source gave it when it was brought here; empty when the source has none. */
    fun versionOf(text: ReadingText): String = prefs.getString("version_${text.id}", null).orEmpty()

    /** Shows [text] from now on, and brings it first when it is not here. */
    suspend fun choose(text: ReadingText) = lock.withLock {
        mutable.update { it.copy(loading = text, percent = 0, problem = null) }
        try {
            if (!file(text).exists()) withContext(Dispatchers.IO) { bring(text) }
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
        prefs.edit { remove(if (script) SCRIPT else TRANSLATION) }
        mutable.update { if (script) it.copy(script = null) else it.copy(translation = null) }
    }

    override fun read(text: ReadingText): Map<AyahRef, ReadVerse> = try {
        GZIPInputStream(file(text).inputStream()).bufferedReader().use { parse(it.readText()) }
    } catch (_: IOException) {
        file(text).delete() // Damaged: it is offered again.
        without(text.isScript)
        emptyMap()
    }

    private suspend fun bring(text: ReadingText) {
        val raw = File(folder, "${text.id}.raw")
        val verses = try {
            when (text) {
                ReadingText.KANZ_UL_IMAN -> {
                    fetcher.fetch("$TANZIL${text.id}&type=txt-2", raw, check = { fromTanzil(it.readText()).size == VERSES }, packed = true) { mutable.update { now -> now.copy(percent = 50) } }
                    fromTanzil(raw.readText())
                }
                ReadingText.INDOPAK -> {
                    fetcher.fetch(INDOPAK, raw, check = { fingerprint(it, "SHA-256") == INDOPAK_SHA256 }, packed = true) { mutable.update { now -> now.copy(percent = 50) } }
                    fromQuranApi(raw.readText())
                }
                else -> fromQuranEnc(text)
            }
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

    /** Surah by surah, as this source gives it. */
    private suspend fun fromQuranEnc(text: ReadingText): Map<AyahRef, ReadVerse> {
        val list = File(folder, "list.raw").also { it.delete() }
        fetcher.fetch("$QURANENC/translations/list", list, packed = true)
        val version = try {
            json.decodeFromString<Versions>(list.readText()).translations.firstOrNull { it.key == text.id }?.version
        } catch (_: SerializationException) {
            null
        }
        list.delete()
        val all = mutableMapOf<AyahRef, ReadVerse>()
        for (surah in 1..114) {
            val raw = File(folder, "${text.id}-$surah.raw")
            fetcher.fetch("$QURANENC/translation/sura/${text.id}/$surah", raw, check = { answerOf(it.readText()).isNotEmpty() }, packed = true)
            all += answerOf(raw.readText())
            raw.delete()
            mutable.update { it.copy(percent = surah * 100 / 114) }
        }
        prefs.edit { putString("version_${text.id}", version) }
        return all
    }

    companion object {
        private const val TRANSLATION = "translation"
        private const val SCRIPT = "script"
        private const val VERSES = 6236
        private const val TANZIL = "https://tanzil.net/trans/?transID="
        internal const val QURANENC = "https://quranenc.com/api/v1"

        /** One state for ever, so that not a letter of the Quran can change unseen. */
        private const val INDOPAK = "https://cdn.jsdelivr.net/gh/fawazahmed0/quran-api@93e6f64925ae76273520d636fcaaf061129f2316/editions/ara-quranindopak.json"
        private const val INDOPAK_SHA256 = "488c7768fb775348705c07715a553928163548506d388c4fe56207b95f5eceeb"

        private val json = Json { ignoreUnknownKeys = true }

        @Serializable
        private data class Version(val key: String, val version: String? = null)

        @Serializable
        private data class Versions(val translations: List<Version>)

        @Serializable
        private data class EncVerse(val sura: String, val aya: String, val translation: String, val footnotes: String? = null)

        @Serializable
        private data class EncAnswer(val result: List<EncVerse>)

        @Serializable
        private data class ApiVerse(val chapter: Int, val verse: Int, val text: String)

        @Serializable
        private data class ApiAnswer(val quran: List<ApiVerse>)

        /** Empty when it is something else. */
        internal fun answerOf(text: String): Map<AyahRef, ReadVerse> = try {
            json.decodeFromString<EncAnswer>(text).result.associate { AyahRef(it.sura.toInt(), it.aya.toInt()) to ReadVerse(it.translation.trim(), it.footnotes.orEmpty().trim()) }
        } catch (_: IllegalArgumentException) {
            emptyMap()
        }

        /** "surah|ayah|text"; what stands behind a # belongs to the source. */
        internal fun fromTanzil(text: String): Map<AyahRef, ReadVerse> = text.lineSequence().mapNotNull { line ->
            val parts = line.split("|", limit = 3).takeIf { it.size == 3 && !line.startsWith("#") } ?: return@mapNotNull null
            AyahRef(parts[0].toIntOrNull() ?: return@mapNotNull null, parts[1].toIntOrNull() ?: return@mapNotNull null) to ReadVerse(parts[2].trim())
        }.toMap()

        internal fun fromQuranApi(text: String): Map<AyahRef, ReadVerse> = try {
            // The marks for the direction are for web pages; Android knows it by itself.
            json.decodeFromString<ApiAnswer>(text).quran.associate { AyahRef(it.chapter, it.verse) to ReadVerse(it.text.filter { sign -> sign != '\u200F' && sign != '\u200E' }.trim()) }
        } catch (_: IllegalArgumentException) {
            emptyMap()
        }

        /** Breaks of lines and the footnotes are put away in signs that no text uses. */
        internal fun write(verses: Map<AyahRef, ReadVerse>): String = verses.entries.joinToString("\n") { (ref, verse) ->
            "${ref.surah}|${ref.ayah}|" + (verse.text + if (verse.notes.isEmpty()) "" else "\u001F" + verse.notes).replace("\r", "").replace('\n', '\u001E')
        }

        internal fun parse(text: String): Map<AyahRef, ReadVerse> = text.lineSequence().filter(String::isNotEmpty).associate { line ->
            val (surah, ayah, rest) = line.split("|", limit = 3)
            val whole = rest.replace('\u001E', '\n')
            AyahRef(surah.toInt(), ayah.toInt()) to ReadVerse(whole.substringBefore('\u001F'), whole.substringAfter('\u001F', ""))
        }
    }
}
