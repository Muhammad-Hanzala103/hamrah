// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

import kotlin.math.roundToInt
import app.hamrah.prayer.data.isUrdu
import app.hamrah.prayer.data.arabicIn
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import android.os.SystemClock
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice as PhoneVoice
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class Voice(val locale: Locale) {
    ENGLISH(Locale.US),
    URDU(Locale.forLanguageTag("ur-PK")),
    ARABIC(Locale.forLanguageTag("ar")),
}

/** [shown] is what stands on the screen; it differs for Roman Urdu, whose Urdu text is read. */
data class Spoken(val text: String, val voice: Voice, val shown: String = text)

enum class SpeakerProblem { NO_ENGINE, NO_VOICE }

/** The word being read right now, as a range in a text on the screen. */
data class Spot(val shown: String, val start: Int, val end: Int)

/**
 * Reads texts aloud with the phone's own voices, each part in the voice of its language. The word being read is
 * marked when the voice reports it. A voice that reports nothing is followed by its pace, which is measured with
 * every sentence and starts anew with the next one, so that it can never run far ahead or behind.
 */
class Speaker(private val context: Context, private val scope: CoroutineScope) {
    private var engine: TextToSpeech? = null
    private var ready = false
    private val choices = context.getSharedPreferences("voices", Context.MODE_PRIVATE)
    private var waiting: Pair<String, List<Piece>>? = null
    private var onDone: (() -> Unit)? = null
    private val pieces = ConcurrentHashMap<String, Piece>()

    /** What is being read, in the order of the engine, and where in it the voice is. */
    @Volatile private var queue: List<Piece> = emptyList()
    @Volatile private var at = 0

    /** Counts how often the engine got a new queue; what it still says of an earlier one is not listened to. */
    private var turn = 0

    /** Milliseconds for a letter at the usual speed, as measured for each voice. */
    private val pace = ConcurrentHashMap<Voice, Float>()
    @Volatile private var follower: Job? = null
    @Volatile private var begun = 0L

    /** How many parts have been begun in this reading; from there it can go on later. */
    @Volatile var reached = 0
        private set

    private val mutableSpeaking = MutableStateFlow<String?>(null)

    /** The key of what is being read. */
    val speaking: StateFlow<String?> = mutableSpeaking.asStateFlow()

    private val mutablePaused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = mutablePaused.asStateFlow()

    private val mutableProgress = MutableStateFlow(0 to 0)

    /** Which sentence is read, counted from one, and how many there are; zeros before the first. */
    val progress: StateFlow<Pair<Int, Int>> = mutableProgress.asStateFlow()

    private val mutableSpeed = MutableStateFlow(ReadingSpeed.fit(choices.getFloat("speed", 1f)))

    /** How fast all texts are read, for every voice; 1 is the usual pace. */
    val speed: StateFlow<Float> = mutableSpeed.asStateFlow()

    private val mutableSpot = MutableStateFlow<Spot?>(null)
    val spot: StateFlow<Spot?> = mutableSpot.asStateFlow()

    private val mutableProblem = MutableStateFlow<SpeakerProblem?>(null)
    val problem: StateFlow<SpeakerProblem?> = mutableProblem.asStateFlow()

    /** Called before a text is read, so that a recitation falls silent first: only one voice is ever heard. */
    var makeRoom: () -> Unit = {}

    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setOnAudioFocusChangeListener(::focusChanged).build()

    /** Set while a call or the Azan has interrupted, and only then: nothing starts by itself otherwise. */
    private var interrupted = false

    /** The meaning of a verse is being read for the player of the Quran, which also looks after everything else that sounds. */
    val isBetween get() = mutableSpeaking.value?.startsWith(BETWEEN) == true

    /** Starts reading [parts], or stops when [key] is already being read. */
    fun toggle(key: String, parts: List<Spoken>) {
        val wasSpeaking = mutableSpeaking.value == key
        makeRoom()
        stop()
        if (!wasSpeaking && takeFocus()) start(key, parts)
    }

    private fun takeFocus() = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    private fun focusChanged(change: Int) {
        if (isBetween) return
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> if (interrupted) resume()
            AudioManager.AUDIOFOCUS_LOSS -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                val was = mutableSpeaking.value != null && !mutablePaused.value
                pause()
                interrupted = was
            }
        }
    }

    /**
     * Reads the meaning of a verse between two recitations, from part [from] on; [then] comes after the last word,
     * not after [stop].
     */
    fun readBetween(key: String, parts: List<Spoken>, from: Int = 0, then: () -> Unit) {
        stop()
        onDone = then
        first = from.coerceIn(0, (parts.size - 1).coerceAtLeast(0))
        start(BETWEEN + key, parts.drop(first))
    }

    private var first = 0

    /** The sentence that is being read begins again at the new speed; the engine cannot change it halfway. */
    fun setSpeed(value: Float) {
        val fitting = ReadingSpeed.fit(value)
        if (fitting == mutableSpeed.value) return
        choices.edit().putFloat("speed", fitting).apply()
        mutableSpeed.value = fitting
        if (mutableSpeaking.value != null && !mutablePaused.value && queue.isNotEmpty()) readFrom(at)
    }

    /** Rests before the present sentence, which is read from its beginning afterwards. */
    fun pause() {
        interrupted = false
        if (mutableSpeaking.value == null || queue.isEmpty()) return
        mutablePaused.value = true
        quieten()
    }

    fun resume() {
        if (!mutablePaused.value) return
        if (!isBetween) {
            makeRoom()
            if (!takeFocus()) return
        }
        interrupted = false
        mutablePaused.value = false
        readFrom(at)
    }

    /** One sentence back or on; while it rests, only the mark moves. */
    fun step(by: Int) {
        val to = at + by
        if (mutableSpeaking.value == null || to !in queue.indices) return
        if (mutablePaused.value) arriveAt(to) else readFrom(to)
    }

    private fun quieten() {
        turn++
        pieces.clear()
        follower?.cancel()
        engine?.stop()
    }

    /** Leaving a page ends the reading of a text, but not a recitation that is going on. */
    fun leave() {
        if (!isBetween) stop()
    }

    private fun start(key: String, parts: List<Spoken>) {
        mutableProblem.value = null
        mutableSpeaking.value = key
        reached = first
        withPhone(key, parts.flatMapIndexed { index, part -> piecesOf(part).onEach { it.part = first + index } })
    }

    private fun withPhone(key: String, list: List<Piece>) {
        if (mutableSpeaking.value != key) return
        if (ready) return speak(list)
        waiting = key to list
        if (engine == null) engine = TextToSpeech(context, ::onReady)
    }

    fun stop() {
        waiting = null
        onDone = null
        first = 0
        quieten()
        clear()
    }

    private fun clear() {
        interrupted = false
        // While a verse is explained, the player of the Quran holds it and goes on with it.
        audio.abandonAudioFocusRequest(focus)
        queue = emptyList()
        at = 0
        mutablePaused.value = false
        mutableProgress.value = 0 to 0
        mutableSpeaking.value = null
        mutableSpot.value = null
    }

    private fun onReady(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            engine = null
            mutableProblem.value = SpeakerProblem.NO_ENGINE
            finished()
            return
        }
        ready = true
        engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {
                val piece = pieces[id] ?: return
                begun = SystemClock.elapsedRealtime()
                arriveAt(id.substringAfter('-').toInt())
                follow(piece)
            }
            override fun onDone(id: String) {
                pieces[id]?.let(::measure)
                over(id)
            }

            override fun onRangeStart(id: String, start: Int, end: Int, frame: Int) {
                follower?.cancel()
                pieces[id]?.spotAt(start)?.let { mutableSpot.value = it }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String) = over(id)
            override fun onError(id: String, errorCode: Int) = over(id)
        })
        waiting?.let { (key, parts) -> if (mutableSpeaking.value == key) speak(parts) }
        waiting = null
    }

    /** Until the voice says itself where it is. */
    private fun follow(piece: Piece) {
        follower?.cancel()
        val words = piece.words
        if (words.size < 2) return
        follower = scope.launch(Dispatchers.Default) {
            delay(PATIENCE)
            val each = (pace[piece.voice] ?: USUAL_PACE) / mutableSpeed.value
            val from = begun
            for (word in words) {
                val left = from + (word.before * each).toLong() - SystemClock.elapsedRealtime()
                if (left > 0) delay(left)
                ensureActive()
                piece.spotAt(word.start)?.let { mutableSpot.value = it }
            }
        }
    }

    private fun measure(piece: Piece) {
        if (piece.weight < 20) return
        val each = (SystemClock.elapsedRealtime() - begun) * mutableSpeed.value / piece.weight
        if (each in 20f..300f) pace.merge(piece.voice, each) { before, now -> (before + 2 * now) / 3 }
    }

    private fun arriveAt(index: Int) {
        val piece = queue.getOrNull(index) ?: return
        at = index
        reached = piece.part
        mutableProgress.value = index + 1 to queue.size
        mutableSpot.value = piece.whole
    }

    /** One piece has been said. Those of an earlier queue are no longer known here. */
    private fun over(id: String) {
        if (pieces.remove(id) == null) return
        follower?.cancel()
        if (id.substringAfter('-').toInt() == queue.lastIndex) finished()
    }

    private fun finished() {
        clear()
        onDone?.let { then ->
            onDone = null
            scope.launch(Dispatchers.Main) { then() }
        }
    }

    private fun speak(list: List<Piece>) {
        val available = list.flatMap { listOf(it.voice, it.main) }.distinct().filter(::canSpeak)
        // A few words of another language are still read by the voice around them, when their own is missing.
        val audible = list.mapNotNull { piece -> if (piece.voice in available) piece else if (piece.main in available) piece.inMain() else null }
        if (audible.size < list.size) mutableProblem.value = SpeakerProblem.NO_VOICE
        if (audible.isEmpty()) return finished()
        queue = audible
        readFrom(0)
    }

    private fun readFrom(start: Int) {
        val engine = engine ?: return
        quieten()
        arriveAt(start)
        engine.setSpeechRate(USUAL_RATE * mutableSpeed.value)
        for (index in start..queue.lastIndex) {
            val piece = queue[index]
            val id = "$turn-$index"
            pieces[id] = piece
            engine.setLanguage(piece.voice.locale)
            // The engine's own choice for a language can be a poor voice, or one that needs the internet.
            voicesFor(piece.voice).firstOrNull()?.let { engine.voice = it }
            engine.speak(piece.text, TextToSpeech.QUEUE_ADD, null, id)
        }
    }

    private fun canSpeak(voice: Voice) = voicesFor(voice).isNotEmpty() || engine.let { it != null && it.isLanguageAvailable(voice.locale) >= TextToSpeech.LANG_AVAILABLE }

    /** Voices on this phone that really belong to the language: the chosen one first, then the best. */
    private fun voicesFor(voice: Voice): List<PhoneVoice> {
        val all = try { engine?.voices.orEmpty().filterNotNull() } catch (_: RuntimeException) { emptyList() } // Some engines fail here.
        val chosen = choices.getString(voice.name, null)
        return all.filter { it.locale.language == voice.locale.language && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            .sortedWith(
                compareByDescending<PhoneVoice> { it.name == chosen }.thenByDescending { it.locale.country == voice.locale.country || voice.locale.country.isEmpty() }
                    .thenBy { it.isNetworkConnectionRequired }.thenByDescending { it.quality }.thenBy { it.name },
            )
    }

    /** The names of the voices to choose from, the one in use first; empty until the engine has started. */
    suspend fun voiceNames(voice: Voice): List<String> {
        if (engine == null) engine = TextToSpeech(context, ::onReady)
        withTimeoutOrNull(5_000) { while (!ready) delay(100) }
        return withContext(Dispatchers.Default) { voicesFor(voice).map { it.name } }
    }

    fun choose(voice: Voice, name: String) = choices.edit().putString(voice.name, name).apply()

    private companion object {
        const val BETWEEN = "recite-"

        /** Slightly slower than what the engines call normal, which is hard to follow in Urdu. */
        const val USUAL_RATE = 0.92f

        /** A voice that reports its words has done so by then. */
        const val PATIENCE = 450L

        /** Before the first sentence has been measured. */
        const val USUAL_PACE = 82f
    }
}

/** The speeds to choose from, for the voices of the phone and for the Qari. */
object ReadingSpeed {
    const val SLOWEST = 0.5f
    const val FASTEST = 2f
    const val STEP = 0.05f
    val USUAL = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

    /** The nearest step inside of the limits; anything that is no number becomes 1. */
    fun fit(value: Float): Float = if (value.isNaN()) 1f else ((value.coerceIn(SLOWEST, FASTEST) / STEP).roundToInt() * 5) / 100f

    /** "1", "1.25" or "0.5". */
    fun text(value: Float): String = fit(value).let { if (it % 1f == 0f) "${it.toInt()}" else "$it" }
}

/**
 * What an engine gets at once: one sentence. [places] leads from each of its letters back to the text
 * on the screen, and is null where that is written in another script; [whole] is the sentence there.
 */
internal class Piece(val text: String, val voice: Voice, val whole: Spot, private val places: IntArray, /** The voice of the text around it. */ val main: Voice = voice) {
    /** Which part of the reading it belongs to. */
    var part = 0

    class Word(val start: Int, /** What was said before it, in letters. */ val before: Int)

    /** The words, and how much there is to say before each. Vowel signs take no time of their own, a pause does. */
    val words: List<Word>
    val weight: Int

    init {
        val found = mutableListOf<Word>()
        var said = 0
        text.forEachIndexed { index, char ->
            if (!char.isWhitespace() && (index == 0 || text[index - 1].isWhitespace())) found += Word(index, said)
            said += when {
                char.isLetter() -> 1
                char.isDigit() -> 4
                char in "،,;:؛" -> 4
                char in ".۔!?؟" -> 6
                else -> 0
            }
        }
        words = found
        weight = said
    }

    fun inMain() = Piece(text, main, whole, places).also { it.part = part }

    fun spotAt(letter: Int): Spot? {
        if (places.isEmpty()) return null
        val word = wordAt(whole.shown, places[letter.coerceIn(places.indices)]) ?: return null
        return Spot(whole.shown, word.first, word.last + 1)
    }
}

/** The word around or after [index]; null when nothing follows. */
internal fun wordAt(text: String, index: Int): IntRange? {
    var start = index.coerceIn(0, text.length)
    while (start < text.length && text[start].isWhitespace()) start++
    if (start == text.length) return null
    while (start > 0 && !text[start - 1].isWhitespace()) start--
    var end = start
    while (end < text.length && !text[end].isWhitespace()) end++
    return start until end
}

internal fun piecesOf(part: Spoken): List<Piece> {
    val (voiced, places) = voiced(part)
    // In another script every word leads to its own word there.
    val shown = if (part.shown == part.text) places else {
        val words = alignedWords(voiced, part.shown)
        IntArray(voiced.length) { words[it] }
    }
    val quotes = othersIn(voiced, part.voice)
    return sentences(voiced).flatMap { sentence -> split(sentence, quotes) }.mapNotNull { (range, other) ->
        if (voiced.substring(range).none(Char::isLetterOrDigit)) return@mapNotNull null
        val voice = other ?: part.voice
        val first = shown.slice(range).min()
        val last = shown.slice(range).max()
        val whole = Spot(part.shown, first, (wordAt(part.shown, last)?.last ?: last) + 1)
        val spoken = voiced.substring(range)
        // Arabic with Urdu letters, as in our printed copies, would be misread by an Arabic voice.
        val text = if (voice == Voice.ARABIC && part.voice != Voice.ARABIC) spoken.map(::arabicLetter).joinToString("") else spoken
        Piece(text, voice, whole, shown.copyOfRange(range.first, range.last + 1), part.voice)
    }
}

/** What stands in [text] in another language than that of [voice], and the voice for it. */
private fun othersIn(text: String, voice: Voice): List<Pair<IntRange, Voice>> = when (voice) {
    Voice.ARABIC -> emptyList()
    Voice.URDU -> arabicIn(text).map { it to Voice.ARABIC }
    Voice.ENGLISH -> OTHER_SCRIPT.findAll(text).map { it.range to if (isUrdu(it.value)) Voice.URDU else Voice.ARABIC }.toList()
}

private val OTHER_SCRIPT = Regex("[\\u0600-\\u06FF]{2,}(?:[\\s،]+[\\u0600-\\u06FF]+)*")

/** [sentence] cut where the voice changes, without the spaces around the parts. */
private fun split(sentence: IntRange, others: List<Pair<IntRange, Voice>>): List<Pair<IntRange, Voice?>> {
    val inside = others.filter { it.first.first <= sentence.last && it.first.last >= sentence.first }
    if (inside.isEmpty()) return listOf(sentence to null)
    val result = mutableListOf<Pair<IntRange, Voice?>>()
    var at = sentence.first
    for ((range, voice) in inside) {
        val from = maxOf(range.first, sentence.first)
        val to = minOf(range.last, sentence.last)
        if (from > at) result += at until from to null
        result += from..to to voice
        at = to + 1
    }
    if (at <= sentence.last) result += at..sentence.last to null
    return result
}

/** Where each sentence of [text] lies, without the spaces around it. A very long one is cut by [chunks]. */
internal fun sentences(text: String): List<IntRange> {
    val result = mutableListOf<IntRange>()
    var from = 0
    fun close(until: Int) {
        var at = from
        for (chunk in chunks(text.substring(from, until))) {
            val start = text.indexOf(chunk, at)
            result += start until start + chunk.length
            at = start + chunk.length
        }
        from = until
    }
    for (index in text.indices) {
        val ends = text[index] == '\n' || (text[index] in ".۔!?؟۝" && text.getOrElse(index + 1) { ' ' }.isWhitespace())
        // "2. " or "a. " is not the end of anything.
        if (ends && (text[index] == '\n' || index - from > 3)) close(index + 1)
    }
    close(text.length)
    return result
}

/** Long texts are cut at the ends of sentences, because an engine takes only a few thousand letters at once. */
internal fun chunks(text: String, limit: Int = 700): List<String> {
    val result = mutableListOf<String>()
    var rest = text.trim()
    while (rest.length > limit) {
        val end = rest.take(limit).indexOfLast { it in ".۔!?؟\n" }.takeIf { it > 0 }
            ?: rest.take(limit).lastIndexOf(' ').takeIf { it > 0 } ?: (limit - 1)
        result += rest.take(end + 1).trim()
        rest = rest.drop(end + 1).trim()
    }
    if (rest.isNotEmpty()) result += rest
    return result
}

private fun arabicLetter(char: Char): Char = when (char) {
    'ی' -> 'ي'
    'ک' -> 'ك'
    'ہ', 'ھ' -> 'ه'
    'ۃ' -> 'ة'
    '۔', '۝' -> '.'
    else -> char
}

/** Arabic typed with Urdu letters would be misread by an Arabic voice. */
internal fun forVoice(part: Spoken): String = voiced(part).first

/** The text for the voice, and for each of its letters the place in the text on the screen. */
private fun voiced(part: Spoken): Pair<String, IntArray> {
    val places = mutableListOf<Int>()
    val text = buildString {
        part.text.forEachIndexed { index, char ->
            val said = when (part.voice) {
                Voice.ARABIC -> if (char == 'ﷺ') " صلى الله عليه وسلم " else arabicLetter(char).toString()
                Voice.URDU -> " صلی اللہ علیہ وسلم ".takeIf { char == 'ﷺ' }
                Voice.ENGLISH -> ", peace be upon him,".takeIf { char == 'ﷺ' }
            }
            if (said == null) append(char) else append(said)
            repeat(said?.length ?: 1) { places += index }
        }
    }
    return text to places.toIntArray()
}
