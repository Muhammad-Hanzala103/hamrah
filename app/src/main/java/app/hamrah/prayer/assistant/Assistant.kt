// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.assistant

import android.content.Context
import androidx.core.content.edit
import app.hamrah.prayer.secure.DeviceKey
import java.io.File
import java.time.LocalDate
import java.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** What a search found, as it was at that time. Stored by name: never rename an entry. */
enum class FoundKind { PLACE, RECORD, TOPIC, QURAN, HADITH }

/** [link] is "PAGE" or "PAGE|place in it". */
@Serializable
data class Found(val kind: FoundKind, val title: String, val text: String = "", val source: String = "", val link: String)

@Serializable
data class ChatLine(
    val mine: Boolean,
    val text: String,
    /** "PAGE" or "PAGE|place in it". */
    val links: List<String> = emptyList(),
    val online: Boolean = false,
    val id: Long = 0,
    /** Results of a search in the app, or the texts an answer rests on. */
    val found: List<Found> = emptyList(),
    /** The question to ask again after an answer that did not come. */
    val retry: String? = null,
)

/** The names of the four main screens, as they are stored. Never rename one. */
val MAIN_SCREENS = setOf("HOME", "PRAYERS", "EXPLORE", "ME")

/** What Rafiq may be told about the owner with an online question. Stored by name: never rename an entry. */
enum class RafiqKnows { PROFILE, PRAYERS, FASTS }

@Serializable
data class AssistantOptions(
    /**
     * The services general questions may go to. The owners asked for both from the start; the page of Rafiq
     * names them and what they are told, and one switch turns them off.
     */
    val approved: Set<String> = setOf("gemini", "openrouter"),
    /** What goes along about the owner: at the start name, age, birthday and gender. */
    val knows: Set<RafiqKnows> = setOf(RafiqKnows.PROFILE),
    /** The conversation stays on this phone, encrypted, until it is erased. */
    val history: Boolean = true,
    /** Earlier online questions and answers go along with the next one. */
    val remember: Boolean = true,
    /** Rafiq as a small bubble on the main screens; never over a page one reads or sets something on. */
    val bubble: Boolean = true,
    /** The main screens that show it, by name. */
    val bubbleOn: Set<String> = MAIN_SCREENS,
)

/** Where a conversation is kept. */
interface History {
    fun recall(): List<ChatLine>
    fun remember(talk: List<ChatLine>)
    fun forget()
}

/** Settings and history of the assistant. All of it is encrypted with a key of this phone and in no backup. */
class AssistantStore(context: Context, suffix: String, private val key: DeviceKey) : History {
    private val prefs = context.getSharedPreferences("assistant$suffix", Context.MODE_PRIVATE)

    init {
        // Up to build 12 a key could be typed in here. Keys now live on the server only.
        val old = prefs.all.keys.filter { it.startsWith("key_") }
        if (old.isNotEmpty()) prefs.edit { old.forEach(::remove) }
    }

    private val memory = File(context.filesDir, "assistant$suffix")
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private val lines = ListSerializer(ChatLine.serializer())

    private val state = MutableStateFlow(
        open("options")?.let { decode { json.decodeFromString(AssistantOptions.serializer(), it) } } ?: AssistantOptions(),
    )
    val options: StateFlow<AssistantOptions> = state.asStateFlow()

    fun update(edit: (AssistantOptions) -> AssistantOptions) {
        val changed = edit(state.value)
        if (state.value.history && !changed.history) memory.delete()
        state.value = changed
        seal("options", json.encodeToString(AssistantOptions.serializer(), changed))
    }

    /** Where the bubble was left: a share of the free width and height. */
    var bubblePlace: Pair<Float, Float>
        get() = prefs.getFloat("bubble_x", 1f) to prefs.getFloat("bubble_y", 0.99f)
        set(value) = prefs.edit {
            putFloat("bubble_x", value.first)
            putFloat("bubble_y", value.second)
        }

    /** The last searches, encrypted like everything here; the newest first. */
    var searches: List<String>
        get() = open("searches")?.split("\n")?.filter(String::isNotBlank).orEmpty()
        set(value) = seal("searches", value.take(SEARCHES).joinToString("\n"))

    /** False when today's share of online questions is used up. */
    fun countQuestion(today: LocalDate): Boolean {
        val used = if (prefs.getString("day", null) == "$today") prefs.getInt("used", 0) else 0
        if (used >= DAILY_LIMIT) return false
        prefs.edit {
            putString("day", "$today")
            putInt("used", used + 1)
        }
        return true
    }

    override fun recall(): List<ChatLine> {
        if (!options.value.history || !memory.exists()) return emptyList()
        return key.open(memory.readBytes())?.let { bytes -> decode { json.decodeFromString(lines, bytes.decodeToString()) } }.orEmpty()
    }

    override fun remember(talk: List<ChatLine>) {
        if (options.value.history) memory.writeBytes(key.seal(json.encodeToString(lines, talk.takeLast(MEMORY)).toByteArray()))
    }

    override fun forget() {
        memory.delete()
    }

    private fun seal(name: String, value: String) = prefs.edit {
        if (value.isEmpty()) remove(name) else putString(name, Base64.getEncoder().encodeToString(key.seal(value.toByteArray())))
    }

    private fun open(name: String): String? = prefs.getString(name, null)?.let { key.open(Base64.getDecoder().decode(it))?.decodeToString() }

    private fun <T> decode(read: () -> T): T? = try {
        read()
    } catch (_: SerializationException) {
        null
    }

    private companion object {
        const val DAILY_LIMIT = 50
        const val MEMORY = 200
        const val SEARCHES = 8
    }
}