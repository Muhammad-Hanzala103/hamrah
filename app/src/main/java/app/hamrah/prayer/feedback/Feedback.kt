// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.feedback

import java.io.File
import java.io.IOException
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Stored by name: never rename an entry. */
@Serializable
enum class FeedbackKind { PROBLEM, IDEA, PRAISE, QUESTION }

/** One message about the app. Pictures and voice are files beside the list, named here. */
@Serializable
data class Feedback(
    val id: String,
    /** When it was written, in milliseconds. */
    val at: Long,
    val kind: FeedbackKind = FeedbackKind.PROBLEM,
    /** One to five, or 0 when no stars were given. */
    val stars: Int = 0,
    /** The page it is about, by name. */
    val page: String? = null,
    val text: String = "",
    val pictures: List<String> = emptyList(),
    val voice: String? = null,
    /** Version, phone model and what the app noted about errors go along. */
    val technical: Boolean = true,
    /** When the share sheet was last opened with it. Whether it arrived, the app cannot know. */
    val handedOverAt: Long = 0,
    /** Set by hand once the matter is settled. */
    val settled: Boolean = false,
) {
    val isEmpty get() = text.isBlank() && pictures.isEmpty() && voice == null && stars == 0
    val files get() = pictures + listOfNotNull(voice)
}

@Serializable
data class FeedbackList(val draft: Feedback, val kept: List<Feedback> = emptyList())

/**
 * Feedback stays in [folder] on this phone until its writer hands it to an app of their choice. What
 * is being written survives a closed app. An update leaves the folder alone.
 */
class FeedbackStore(private val folder: File, private val clock: Clock) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private val list = File(folder, "list.json")
    private val mutableState = MutableStateFlow(read() ?: FeedbackList(blank()))
    val state: StateFlow<FeedbackList> = mutableState.asStateFlow()

    fun fileOf(name: String) = File(folder, name)

    fun newFile(ending: String): File {
        folder.mkdirs()
        return fileOf("${UUID.randomUUID()}.$ending")
    }

    @Synchronized
    fun edit(change: (Feedback) -> Feedback) {
        val before = state.value.draft
        val after = change(before)
        write(state.value.copy(draft = after))
        (before.files - after.files.toSet()).forEach { fileOf(it).delete() }
    }

    /** Moves what is written into the list and starts a fresh page. Null when there is nothing in it. */
    @Synchronized
    fun keep(): Feedback? {
        val ready = state.value.draft.takeIf { !it.isEmpty }?.let { it.copy(at = clock.millis(), text = it.text.trim()) } ?: return null
        write(FeedbackList(blank().copy(technical = ready.technical), listOf(ready) + state.value.kept))
        return ready
    }

    @Synchronized
    fun update(id: String, change: (Feedback) -> Feedback) =
        write(state.value.copy(kept = state.value.kept.map { if (it.id == id) change(it) else it }))

    @Synchronized
    fun remove(id: String) {
        val gone = state.value.kept.firstOrNull { it.id == id } ?: return
        write(state.value.copy(kept = state.value.kept - gone))
        gone.files.forEach { fileOf(it).delete() }
    }

    private fun blank() = Feedback(UUID.randomUUID().toString(), clock.millis())

    private fun read(): FeedbackList? = try {
        if (list.exists()) json.decodeFromString(FeedbackList.serializer(), list.readText()) else null
    } catch (_: SerializationException) {
        list.renameTo(File(folder, "list.damaged")) // Set aside, not thrown away.
        null
    } catch (_: IOException) {
        null
    }

    /** The list is replaced as a whole, so that a full phone or an empty battery never leaves half of it. */
    private fun write(new: FeedbackList) {
        folder.mkdirs()
        val fresh = File(folder, "list.new")
        try {
            fresh.writeText(json.encodeToString(FeedbackList.serializer(), new))
            if (!fresh.renameTo(list)) {
                list.delete()
                fresh.renameTo(list)
            }
        } catch (_: IOException) {
            fresh.delete()
        }
        mutableState.value = new
    }

    companion object {
        const val MOST_PICTURES = 6
    }
}
