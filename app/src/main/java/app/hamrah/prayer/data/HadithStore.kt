// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The chosen hadiths of HadeethEnc.com with translation and explanation, and the six books in Arabic; all of them in
 * the app. [id] is used in links, bookmarks and folders: never change it.
 */
enum class HadithCollection(val id: String) {
    ENC("enc"), BUKHARI("bukhari"), MUSLIM("muslim"), ABU_DAWUD("abudawud"), TIRMIDHI("tirmidhi"), NASAI("nasai"), IBN_MAJAH("ibnmajah");

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

/** What the scholars named by the source say together. The order is kept in the index files: never change it. */
enum class HadithVerdict {
    SAHIH, HASAN, WEAK, FABRICATED, DISPUTED, NONE;

    companion object {
        /** All accept it or all reject it: then the more careful word counts. Otherwise they differ. */
        fun of(collection: HadithCollection, book: Int, grades: List<String>): HadithVerdict {
            if (collection == HadithCollection.BUKHARI) return SAHIH
            // The introduction of Muslim is not held to the condition of the book.
            if (collection == HadithCollection.MUSLIM) return if (book == 0) NONE else SAHIH
            val all = grades.mapNotNull(::of)
            return when {
                all.isEmpty() -> NONE
                all.any { it.isAccepted } && all.any { !it.isAccepted } -> DISPUTED
                else -> all.max()
            }
        }

        /** The word of one scholar, "Sahih Lighairihi · Al-Albani"; null when it says nothing about soundness. */
        fun of(grade: String): HadithVerdict? {
            val word = grade.substringBefore(" · ").lowercase()
            return when {
                FALSE.any { it in word } -> FABRICATED
                POOR.any { it in word } -> WEAK
                "sahih" in word -> SAHIH
                "hasan" in word -> HASAN
                else -> null
            }
        }

        private val FALSE = listOf("maudu", "mawdu", "batil", "fabricat")
        private val POOR = listOf("daif", "da'if", "munkar", "shadh", "malool", "weak")
    }

    val isAccepted get() = this == SAHIH || this == HASAN
}

/** A name in English, Urdu and Arabic; of the less known only the first. */
data class Narrator(val names: List<String>) {
    fun name(language: TextLanguage): String = when (language) {
        TextLanguage.ENGLISH, TextLanguage.ROMAN -> null
        TextLanguage.URDU -> names.getOrNull(1)
        TextLanguage.ARABIC -> names.getOrNull(2)
    } ?: names[0]
}

/** Who each hadith is told from: for a collection and a section one place in [names] for each hadith, or -1. */
@Serializable
private data class NarratorIndex(val names: List<List<String>>, val of: Map<String, Map<Int, List<Int>>>)

/** One hadith and where it stands. */
data class HadithHit(val collection: HadithCollection, val book: HadithBook, val hadith: Hadith) {
    val mark get() = HadithMark(collection, book.id, hadith.n)
}

/** "muslim:1:201", as it stands in links, bookmarks and copies. */
data class HadithMark(val collection: HadithCollection, val book: Int, val n: String) {
    override fun toString() = "${collection.id}:$book:$n"

    companion object {
        fun parse(text: String): HadithMark? {
            val parts = text.split(":").takeIf { it.size == 3 && it[2].isNotEmpty() } ?: return null
            return HadithMark(HadithCollection.of(parts[0]) ?: return null, parts[1].toIntOrNull() ?: return null, parts[2])
        }
    }
}

/** What to search in. Empty [collections] stand for all. */
data class HadithFilter(
    val collections: Set<HadithCollection> = emptySet(),
    /** Only where this language has a text. */
    val language: TextLanguage? = null,
    /** Only what the scholars judge so. Empty stands for all. */
    val verdicts: Set<HadithVerdict> = emptySet(),
) {
    fun fits(hadith: Hadith): Boolean {
        val there = when (language) {
            null -> true
            TextLanguage.ENGLISH -> hadith.en.isNotEmpty()
            TextLanguage.URDU -> hadith.ur.isNotEmpty()
            TextLanguage.ARABIC -> hadith.ar.isNotEmpty()
            TextLanguage.ROMAN -> false
        }
        return there && (verdicts.isEmpty() || hadith.verdict in verdicts)
    }
}

/** The hadith collections as they come with the app: read section by section, never as a whole. */
class HadithStore(private val open: (path: String) -> InputStream, private val folder: File) {
    private val indexes = ConcurrentHashMap<HadithCollection, HadithIndex>()
    private val names by lazy { Json.decodeFromString<Map<String, Map<Int, List<String>>>>(text("hadith/names.json")) }

    private val narrators by lazy { Json.decodeFromString<NarratorIndex>(text("hadith/narrators.json")) }
    private val people by lazy { narrators.names.map(::Narrator) }

    private fun text(path: String) = open(path).bufferedReader().use { it.readText() }
    private fun home(collection: HadithCollection) = "hadith/${collection.id}"

    suspend fun index(collection: HadithCollection): HadithIndex = indexes[collection] ?: withContext(Dispatchers.IO) {
        Json.decodeFromString<HadithIndex>(text("${home(collection)}/index.json"))
    }.also { indexes[collection] = it }

    suspend fun section(collection: HadithCollection, book: Int): List<Hadith> = withContext(Dispatchers.IO) {
        val by = narrators.of[collection.id]?.get(book).orEmpty()
        Json.decodeFromString<List<Hadith>>(text("${home(collection)}/$book.json")).mapIndexed { index, hadith ->
            hadith.copy(by = by.getOrNull(index)?.let(people::getOrNull), verdict = HadithVerdict.of(collection, book, hadith.grades))
        }
    }

    /** The name of a section in [language]; null when the app has only the one of the source. */
    fun nameOf(collection: HadithCollection, book: Int, language: TextLanguage): String? = when (language) {
        TextLanguage.ENGLISH -> null
        TextLanguage.URDU -> 0
        TextLanguage.ROMAN -> 1
        TextLanguage.ARABIC -> 2
    }?.let { names[collection.id]?.get(book)?.getOrNull(it) }

    suspend fun find(mark: HadithMark): HadithHit? {
        val book = index(mark.collection).books.firstOrNull { it.id == mark.book } ?: return null
        return section(mark.collection, book.id).firstOrNull { it.n == mark.n }?.let { HadithHit(mark.collection, book, it) }
    }

    /**
     * Grows while the sections are read one after the other. Every collection gives up to [each] hadiths, so a
     * common word does not end in the first book. The last list is said even when it is empty.
     */
    fun search(query: String, filter: HadithFilter = HadithFilter(), each: Int = 25): Flow<List<HadithHit>> = flow {
        val words = TextSearch.words(query)
        val found = mutableListOf<HadithHit>()
        if (words.isNotEmpty()) {
            for (collection in HadithCollection.entries.filter { filter.collections.isEmpty() || it in filter.collections }) {
                var left = each
                for (book in index(collection).books) {
                    if (left <= 0) break
                    currentCoroutineContext().ensureActive()
                    // The plain words are read first; the texts only where something was found.
                    val lines = TextSearch.holding(plain(collection, book).readBytes(), words)
                    if (lines.isEmpty()) continue
                    val hits = section(collection, book.id).filterIndexed { line, hadith -> line in lines && filter.fits(hadith) }.take(left)
                    if (hits.isEmpty()) continue
                    left -= hits.size
                    found += hits.map { HadithHit(collection, book, it) }
                    emit(found.toList())
                }
            }
        }
        emit(found.toList())
    }.flowOn(Dispatchers.IO)

    /** Writes down the plain words of all books, so that the first search need not wait for it. */
    suspend fun prepare() = withContext(Dispatchers.IO) {
        for (collection in HadithCollection.entries) for (book in index(collection).books) {
            currentCoroutineContext().ensureActive()
            plain(collection, book)
        }
    }

    /** The words of a section without signs and spellings: "number, tab, words". Made once. */
    private suspend fun plain(collection: HadithCollection, book: HadithBook): File {
        val file = File(folder, "${collection.id}.words/${book.id}.txt")
        if (!file.exists()) {
            val hadiths = section(collection, book.id)
            file.parentFile?.mkdirs()
            // A name of its own, because the search and [prepare] may want the same section at the same time.
            val fresh = File("${file.path}.${System.nanoTime()}")
            fresh.bufferedWriter().use { to -> hadiths.forEach { to.words(it) } }
            if (!fresh.renameTo(file)) {
                fresh.delete()
                if (!file.exists()) throw IOException("rename")
            }
        }
        return file
    }

    private fun Appendable.words(hadith: Hadith) {
        append(hadith.n).append('\t').append(TextSearch.normal("${hadith.en} ${hadith.ur} ${hadith.ar} ${hadith.ref.orEmpty()}")).append('\n')
    }
}
