// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

import app.hamrah.prayer.data.FetchException
import app.hamrah.prayer.data.FetchProblem
import app.hamrah.prayer.data.Fetcher
import app.hamrah.prayer.data.Shelf
import app.hamrah.prayer.data.Surahs
import app.hamrah.prayer.data.fingerprint
import java.io.File

/** What a look at the files of a surah found. [unlisted] differ from the list of the source, but arrived twice alike. */
data class SurahCheck(val good: Int, val removed: Int, val unlisted: Int)

/**
 * The recordings of whole surahs. The source publishes a fingerprint of each file; what arrives is
 * compared with it and noted, so that later it can be told whether a file is still the same.
 */
class SurahFiles(private val folder: File, private val fetcher: Fetcher = Fetcher(), private val source: String = QuranPlayer.SOURCE) {
    private data class Known(val print: String, val listed: Boolean)

    private fun notes(reciter: Reciter) = File(folder, "${reciter.folder}/files.txt")
    private fun names(surah: Int) = Playlist.surah(surah, Surahs.versesOf(surah)).map { it.file }.distinct()

    private fun find(reciter: Reciter, name: String): File? =
        listOfNotNull(reciter.folder, reciter.older).map { File(folder, "$it/$name") }.firstOrNull { it.exists() }

    /** A recording that can be played without a connection. */
    fun saved(reciter: Reciter, track: Track): File? = find(reciter, track.file)

    /** Whether the published times of the words belong to what is played for [track]. */
    fun isTimed(reciter: Reciter, track: Track): Boolean = saved(reciter, track)?.let { it.parentFile?.name == reciter.folder } ?: true

    /** The shared Bismillah is counted, but does not belong to the surah alone. */
    fun shelf(reciter: Reciter, surah: Int): Shelf {
        var done = 0
        var bytes = 0L
        var own = 0L
        val all = names(surah)
        for (name in all) {
            val whole = find(reciter, name)
            val size = (whole ?: File(folder, "${reciter.folder}/$name.part")).length()
            if (whole != null) done++
            bytes += size
            if (name != BISMILLAH) own += size
        }
        return Shelf(done, all.size, bytes, own)
    }

    /** Goes on where it stopped. */
    suspend fun download(reciter: Reciter, surah: Int, onProgress: (Shelf) -> Unit = {}) {
        val list = published(reciter)
        var there = shelf(reciter, surah)
        onProgress(there)
        for (name in names(surah)) {
            if (find(reciter, name) != null) continue
            val before = there.copy(bytes = there.bytes - File(folder, "${reciter.folder}/$name.part").length())
            val target = bring(reciter, name) { arrived -> onProgress(before.copy(bytes = before.bytes + arrived)) }
            var print = fingerprint(target, MD5)
            if (list != null && print != list[name]) {
                // Damaged on the way, or replaced at the source without a new list. A second copy tells which.
                target.delete()
                val again = fingerprint(bring(reciter, name) {}, MD5)
                if (again != print && again != list[name]) {
                    target.delete()
                    throw FetchException(FetchProblem.DAMAGED)
                }
                print = again
            }
            note(reciter) { it + (name to Known("${target.length()}-$print", list != null && print == list[name])) }
            there = before.copy(done = before.done + 1, bytes = before.bytes + target.length(), own = there.own + target.length())
            onProgress(there)
        }
    }

    private suspend fun bring(reciter: Reciter, name: String, onBytes: (Long) -> Unit): File =
        File(folder, "${reciter.folder}/$name").also { fetcher.fetch("$source/${reciter.folder}/$name", it, ::isRecording, onBytes = onBytes) }

    /** The fingerprints as the source lists them: "92cd…8351 *001001.mp3". Fetched once and kept; null when it has no list any more. */
    private suspend fun published(reciter: Reciter): Map<String, String>? {
        val file = File(folder, "${reciter.folder}/published.md5")
        fun read(from: File) = from.useLines { lines ->
            lines.mapNotNull { PRINT.matchEntire(it.trim())?.destructured?.let { (print, name) -> name to print.lowercase() } }.toMap()
        }
        try {
            fetcher.fetch("$source/${reciter.folder}/000_checksum.md5", file, { read(it).size >= VERSES })
        } catch (missing: FetchException) {
            if (missing.problem == FetchProblem.SERVER || missing.problem == FetchProblem.DAMAGED) return null
            throw missing
        }
        return read(file)
    }

    /** Compares every file with what was noted when it arrived. Damaged ones are removed, to be fetched again. */
    fun check(reciter: Reciter, surah: Int): SurahCheck {
        val known = known(reciter)
        var removed = 0
        var good = 0
        var unlisted = 0
        for (name in names(surah)) {
            val file = find(reciter, name) ?: continue
            val note = known[name]
            // Files from before there were notes can only be told to be recordings.
            val right = if (note == null) isRecording(file) else note.print == "${file.length()}-${fingerprint(file, MD5)}"
            if (!right) {
                file.delete()
                removed++
            } else {
                good++
                if (note?.listed != true) unlisted++
            }
        }
        return SurahCheck(good, removed, unlisted)
    }

    /** The Bismillah is shared with the other surahs and stays as long as one of them is there. */
    fun remove(reciter: Reciter, surah: Int) {
        val shared = Surahs.all.any { it.number != surah && shelf(reciter, it.number).isComplete }
        val names = names(surah).filter { it != BISMILLAH || !shared }
        for (name in names) {
            listOfNotNull(reciter.folder, reciter.older).forEach { File(folder, "$it/$name").delete() }
            File(folder, "${reciter.folder}/$name.part").delete()
        }
        note(reciter) { it - names.toSet() }
    }

    private fun known(reciter: Reciter): Map<String, Known> = notes(reciter).takeIf { it.exists() }?.readLines().orEmpty()
        .map { it.split(" ") }.filter { it.size == 3 }.associate { it[0] to Known(it[1], it[2] == "listed") }

    @Synchronized
    private fun note(reciter: Reciter, change: (Map<String, Known>) -> Map<String, Known>) {
        val target = notes(reciter).also { it.parentFile?.mkdirs() }
        val fresh = File(target.path + ".new")
        fresh.writeText(change(known(reciter)).entries.joinToString("\n") { (name, known) -> "$name ${known.print} ${if (known.listed) "listed" else "alike"}" })
        if (!fresh.renameTo(target)) {
            target.delete()
            fresh.renameTo(target)
        }
    }

    companion object {
        private const val MD5 = "MD5"
        private const val BISMILLAH = "001001.mp3"
        private const val VERSES = 6236
        private val PRINT = Regex("([0-9a-fA-F]{32})\\s+\\*?(?:.*[\\\\/])?(\\d{6}\\.mp3)")

        /** An MP3 begins with a tag or a frame; the sign-in page of a wireless network does not. */
        private fun isRecording(file: File): Boolean = file.inputStream().use { from ->
            val head = ByteArray(3)
            from.read(head) == 3 && (head.decodeToString() == "ID3" || (head[0] == 0xFF.toByte() && (head[1].toInt() and 0xE0) == 0xE0))
        }

        /** The bytes of each surah as measured at the source: "folder|n1,n2,…,n114". */
        fun sizes(text: String): Map<String, List<Long>> = text.lines().filter { "|" in it }
            .associate { line -> line.substringBefore("|") to line.substringAfter("|").split(",").map { it.trim().toLong() } }
    }
}
