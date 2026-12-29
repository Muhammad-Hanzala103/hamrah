// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

import app.hamrah.prayer.data.Tafsir
import app.hamrah.prayer.data.Explained
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.PowerManager
import androidx.core.content.ContextCompat
import app.hamrah.prayer.data.AyahRef
import app.hamrah.prayer.data.Downloads
import app.hamrah.prayer.data.Parcel
import app.hamrah.prayer.data.Shelf
import app.hamrah.prayer.data.Surahs
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Folders of the source. Stored by name: never rename an entry. [source] is the number under which quran.com lists the
 * times of the words for exactly the recordings in [folder]. What an earlier version kept in [older] is still
 * played, but it is another cut: no words are marked in it.
 */
enum class Reciter(val folder: String, val label: String, val source: Int, val older: String? = null) {
    ALAFASY("Alafasy_128kbps", "Mishary Rashid Alafasy", 7),
    HUSARY("Husary_64kbps", "Mahmoud Khalil Al-Husary", 6, older = "Husary_128kbps"),
}

/** What is heard for each verse. Stored by name: never rename an entry. */
enum class Listening(val arabic: Boolean = false, val translation: Boolean = false, val tafsir: Boolean = false) {
    ARABIC(arabic = true),
    TAFSIR(tafsir = true),
    TRANSLATION(translation = true),
    BOTH(arabic = true, translation = true),
    ARABIC_TAFSIR(arabic = true, tafsir = true),
    ALL(arabic = true, translation = true, tafsir = true),
}

/**
 * One verse as a recording, or its translation or tafsir, which a voice reads. The Bismillah before a surah is
 * the first verse of Al-Fatiha.
 */
data class Track(val surah: Int, val ayah: Int, val isBismillah: Boolean = false, val isTranslation: Boolean = false, val isTafsir: Boolean = false) {
    val isSpoken get() = isTranslation || isTafsir
    val file get() = if (isBismillah) "001001.mp3" else "%03d%03d.mp3".format(java.util.Locale.ROOT, surah, ayah)
}

object Playlist {
    /** At-Tawbah has no Bismillah, and in Al-Fatiha it is already the first verse. */
    fun surah(number: Int, verses: Int, from: Int = 1, listening: Listening = Listening.ARABIC): List<Track> = buildList {
        if (from <= 1 && number != 1 && number != 9 && listening.arabic) add(Track(number, 1, isBismillah = true))
        for (ayah in from.coerceAtLeast(1)..verses) addAll(verse(AyahRef(number, ayah), listening))
    }

    fun verse(ref: AyahRef, listening: Listening): List<Track> = listOfNotNull(
        Track(ref.surah, ref.ayah).takeIf { listening.arabic },
        Track(ref.surah, ref.ayah, isTranslation = true).takeIf { listening.translation },
        Track(ref.surah, ref.ayah, isTafsir = true).takeIf { listening.tafsir },
    )
}

data class Playback(
    val track: Track,
    val whole: Boolean,
    val playing: Boolean,
    val loading: Boolean = false,
    val failed: Boolean = false,
    /** Where it was when it last started, stopped or was moved; the running place is [QuranPlayer.position]. */
    val positionMillis: Int = 0,
    val lengthMillis: Int = 0,
    /** The tafsir could not be fetched, so the reading goes on without it. */
    val withoutTafsir: Boolean = false,
)

/**
 * Plays recitations by people, verse by verse, from the phone if a surah was saved, otherwise from
 * the source. Everything runs on the main thread. The place is stored so it can go on after a restart.
 */
class QuranPlayer(
    private val context: Context,
    suffix: String,
    private val scope: CoroutineScope,
    private val speaker: Speaker,
    private val downloads: Downloads,
    private val translationOf: suspend (AyahRef) -> Spoken?,
    /** Null when it is not on the phone and cannot be fetched now. */
    private val tafsirOf: suspend (AyahRef) -> Explained?,
) {
    private val store = context.getSharedPreferences("quran_audio$suffix", Context.MODE_PRIVATE)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val folder = File(context.filesDir, "quran")
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener(::focusChanged).build()

    /** Set while a call or another app has interrupted, and only then: nothing starts by itself otherwise. */
    private var interrupted = false

    /** Headphones that are pulled out or lose their connection must not make the phone recite aloud. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = pause()
    }
    private var listensForPlugs = false
    private var player: MediaPlayer? = null
    private var tracks: List<Track> = emptyList()
    private var index = 0
    private var ticker: Job? = null

    private val current = MutableStateFlow(restored())
    val state: StateFlow<Playback?> = current.asStateFlow()

    private val begun = MutableStateFlow(false)

    /** Something was heard since the app was opened, and was neither finished nor put away. */
    val hasBegun: StateFlow<Boolean> = begun.asStateFlow()

    /** Falls silent and leaves the screen, but keeps the place. */
    fun rest() {
        pause()
        begun.value = false
    }

    private val running = MutableStateFlow(current.value?.positionMillis ?: 0)

    /** The place inside of the running verse, as the player itself reports it. */
    val position: StateFlow<Int> = running.asStateFlow()

    private val files = SurahFiles(folder)
    private val sizes by lazy { SurahFiles.sizes(context.assets.open("quran/sizes.txt").bufferedReader().use { it.readText() }) }

    /** The recording of a whole surah as something to keep. */
    fun parcel(reciter: Reciter, surah: Int): Parcel = object : Parcel {
        override val key = "surah-${reciter.name}-$surah"
        override val size get() = sizes.getValue(reciter.folder)[surah - 1]
        override fun shelf() = files.shelf(reciter, surah)
        override fun remove() = files.remove(reciter, surah)
        override suspend fun fetch(onProgress: (Shelf) -> Unit) {
            files.download(reciter, surah, onProgress)
            // With the times, the words are marked without a connection too. They may be missing.
            timesOf(reciter, surah)
            timesOf(reciter, 1)
        }
    }

    fun parcel(key: String): Parcel? {
        val (kind, name, surah) = key.split("-").takeIf { it.size == 3 } ?: return null
        val reciter = Reciter.entries.firstOrNull { it.name == name }
        return if (kind != "surah" || reciter == null) null else surah.toIntOrNull()?.takeIf { it in 1..114 }?.let { parcel(reciter, it) }
    }

    /** Whether the kept files are still what arrived; damaged ones are taken away, to be fetched again. */
    suspend fun check(reciter: Reciter, surah: Int): SurahCheck = downloads.change(parcel(reciter, surah).key) { files.check(reciter, surah) }

    /** Nothing is fetched from the source before the user has agreed to it once. */
    var isAllowed: Boolean
        get() = store.getBoolean("allowed", false)
        set(value) = store.edit().putBoolean("allowed", value).apply()

    var reciter: Reciter
        get() = Reciter.entries.firstOrNull { it.name == store.getString("reciter", null) } ?: Reciter.ALAFASY
        set(value) {
            stop()
            store.edit().putString("reciter", value.name).apply()
        }

    private val chosenSpeed = MutableStateFlow(ReadingSpeed.fit(store.getFloat("speed", 1f)))
    val speeds: StateFlow<Float> = chosenSpeed.asStateFlow()

    /** 1 is the speed of the Qari. */
    var speed: Float
        get() = chosenSpeed.value
        set(value) {
            chosenSpeed.value = ReadingSpeed.fit(value)
            store.edit().putFloat("speed", chosenSpeed.value).apply()
            // Setting it on a player that rests would make it start.
            player?.takeIf { current.value?.playing == true && current.value?.loading == false }?.let(::pace)
        }

    private fun pace(player: MediaPlayer) {
        if (speed != 1f || player.playbackParams.speed != 1f) player.playbackParams = player.playbackParams.setSpeed(speed)
    }

    /** Whether the Quran opens as pages of a book or verse by verse. */
    var asBook: Boolean
        get() = store.getBoolean("book", true)
        set(value) = store.edit().putBoolean("book", value).apply()

    /** Whether the pages of the book carry the translation below them. */
    var withTranslation: Boolean
        get() = store.getBoolean("book_translation", false)
        set(value) = store.edit().putBoolean("book_translation", value).apply()

    var listening: Listening
        get() = Listening.entries.firstOrNull { it.name == store.getString("listening", null) } ?: Listening.ARABIC
        set(value) {
            store.edit().putString("listening", value.name).apply()
            // The verse goes on in the new way.
            current.value?.let { place ->
                if (place.playing) {
                    if (place.whole) playSurah(place.track.surah, place.track.ayah) else playAyah(AyahRef(place.track.surah, place.track.ayah))
                }
            }
        }

    fun playSurah(surah: Int, from: Int = 1) = begin(surah, from, whole = true)

    fun playAyah(ref: AyahRef) = begin(ref.surah, ref.ayah, whole = false)

    private fun begin(surah: Int, ayah: Int, whole: Boolean) =
        start(if (whole) Playlist.surah(surah, Surahs.versesOf(surah), ayah, listening) else Playlist.verse(AyahRef(surah, ayah), listening), whole)

    /** All that belongs to [place], which itself stays in even after the way of listening was changed. */
    private fun around(place: Playback): List<Track> = with(place.track) {
        val list = if (place.whole) Playlist.surah(surah, Surahs.versesOf(surah), listening = listening) else Playlist.verse(AyahRef(surah, ayah), listening)
        if (this in list) list else listOf(this)
    }

    /** Goes on exactly where it stopped, also after the app was closed. */
    fun resume() {
        val place = current.value ?: return
        val ready = player
        if (ready != null && !place.loading && !place.failed) {
            if (!takeFocus()) return
            ready.start()
            pace(ready)
            current.value = place.copy(playing = true)
            listenForPlugs(true)
            QuranService.start(context)
            tick()
            return
        }
        val list = around(place)
        start(list, place.whole, list.indexOf(place.track).coerceAtLeast(0), place.positionMillis)
    }

    private fun focusChanged(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> if (interrupted) resume()
            AudioManager.AUDIOFOCUS_LOSS -> pause()
            // A call or a message: the place stays, and it goes on afterwards.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                val was = current.value?.playing == true
                pause()
                interrupted = was
            }
        }
    }

    private fun listenForPlugs(on: Boolean) {
        if (on == listensForPlugs) return
        listensForPlugs = on
        if (on) ContextCompat.registerReceiver(context, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        else context.unregisterReceiver(unplugged)
    }

    fun pause() {
        interrupted = false
        listenForPlugs(false)
        ticker?.cancel()
        val place = current.value ?: return
        // A long explanation goes on with the paragraph where it was stopped. Another text that is read is not ours to stop.
        val part = if (place.track.isSpoken && speaker.isBetween) speaker.reached else null
        turn++
        if (part != null) speaker.stop()
        player?.takeIf { place.playing && !place.loading }?.pause()
        if (place.loading) release()
        place(place.copy(playing = false, loading = false, positionMillis = part?.takeIf { place.playing } ?: heardAt() ?: place.positionMillis))
        save()
    }

    fun seekTo(millis: Int) {
        val place = current.value ?: return
        player?.takeIf { !place.loading && !place.failed }?.seekTo(millis.toLong(), MediaPlayer.SEEK_CLOSEST)
        place(place.copy(positionMillis = millis))
        save()
    }

    /** The running verse once more. */
    fun again() {
        seekTo(0)
        resume()
    }

    private fun place(place: Playback) {
        running.value = place.positionMillis
        current.value = place
    }

    private val marks = ConcurrentHashMap<String, Map<Int, List<IntArray>>>()

    /**
     * When each word of a verse is recited: word number, start and end in milliseconds. Fetched once for
     * a surah and kept; null when the source has nothing, when there is no connection, or when they
     * belong to another recording than the one that is played.
     */
    suspend fun wordsOf(track: Track): List<IntArray>? {
        if (track.isSpoken || !files.isTimed(reciter, track)) return null
        return timesOf(reciter, if (track.isBismillah) 1 else track.surah)?.get(if (track.isBismillah) 1 else track.ayah)
    }

    private suspend fun timesOf(reciter: Reciter, surah: Int): Map<Int, List<IntArray>>? {
        val name = "${reciter.folder}/words-$surah.txt"
        marks[name]?.let { return it }
        val file = File(folder, name)
        val found = withContext(Dispatchers.IO) {
            try {
                if (!file.exists()) {
                    if (!isAllowed) return@withContext null
                    val text = WordTimes.compact(fetch("$TIMES/${reciter.source}/by_chapter/$surah?fields=segments&per_page=300")) ?: return@withContext null
                    file.parentFile?.mkdirs()
                    file.writeText(text)
                }
                WordTimes.parse(file.readText())
            } catch (_: IOException) {
                null
            }
        } ?: return null
        marks[name] = found
        return found
    }

    private fun fetch(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 20_000
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("status ${connection.responseCode}")
            return connection.inputStream.use { it.readBytes().decodeToString() }
        } finally {
            connection.disconnect()
        }
    }

    fun next() = skip(1)
    fun previous() = skip(-1)

    fun stop() {
        interrupted = false
        listenForPlugs(false)
        ticker?.cancel()
        turn++
        release()
        if (speaker.isBetween) speaker.stop()
        audio.abandonAudioFocusRequest(focus)
        current.value = null
        store.edit().remove("place").apply()
    }

    private fun skip(step: Int) {
        val place = current.value ?: return
        val list = tracks.ifEmpty { around(place) }
        // From verse to verse, whatever is heard for each.
        val ayah = place.track.ayah + step
        val at = list.indexOfFirst { it.ayah == ayah && !it.isBismillah }
        if (at >= 0) start(list, place.whole, at)
    }

    private fun start(list: List<Track>, whole: Boolean, at: Int = 0, from: Int = 0) {
        tracks = list
        index = at
        if (!takeFocus()) return
        play(whole, from)
    }

    private fun takeFocus() = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    /** Counts the beginnings and ends; what an earlier one still has to say is no longer listened to. */
    private var turn = 0

    private fun play(whole: Boolean, from: Int) {
        // Whatever is still heard or being fetched ends here: never two voices at once.
        turn++
        ticker?.cancel()
        release()
        speaker.stop()
        val track = tracks[index]
        interrupted = false
        place(Playback(track, whole, playing = true, loading = true, positionMillis = from, withoutTafsir = current.value?.withoutTafsir == true && whole))
        listenForPlugs(true)
        QuranService.start(context)
        save()
        if (track.isTranslation) return readTranslation(track, whole)
        if (track.isTafsir) return readTafsir(track, whole, from)
        val saved = files.saved(reciter, track)
        if (saved == null && !isAllowed) return fail()
        player = MediaPlayer().apply {
            setAudioAttributes(attributes)
            setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
            setOnPreparedListener { ready ->
                if (from in 1 until ready.duration) ready.seekTo(from.toLong(), MediaPlayer.SEEK_CLOSEST)
                ready.start()
                pace(ready)
                current.value = current.value?.copy(loading = false, playing = true, lengthMillis = ready.duration)
                tick()
            }
            setOnCompletionListener { finished(whole) }
            setOnErrorListener { _, _, _ ->
                fail()
                // A damaged file is taken away, so that it can be fetched again.
                if (saved != null) scope.launch { check(reciter, track.surah) }
                true
            }
        }
        try {
            player?.setDataSource(saved?.path ?: sourceOf(track))
            player?.prepareAsync()
        } catch (_: IOException) {
            fail()
        }
    }

    /** The translation the reader chose, read by a voice of the phone between two verses. */
    private fun readTranslation(track: Track, whole: Boolean) {
        val mine = turn
        ticker = scope.launch(Dispatchers.Main) {
            val text = translationOf(AyahRef(track.surah, track.ayah))
            if (text == null) {
                // No translation is chosen: the reading goes on without it, unless nothing else was to be heard.
                current.value = current.value?.copy(loading = false)
                return@launch if (tracks.any { !it.isTranslation }) finished(whole) else fail()
            }
            current.value = current.value?.copy(loading = false)
            speaker.readBetween("${track.surah}:${track.ayah}", listOf(text)) { if (mine == turn) finished(whole) }
        }
    }

    /** Verses that are explained together get their explanation once, after the last of them. */
    private fun readTafsir(track: Track, whole: Boolean, from: Int) {
        val mine = turn
        ticker = scope.launch(Dispatchers.Main) {
            val part = tafsirOf(AyahRef(track.surah, track.ayah))
            current.value = current.value?.copy(loading = false, withoutTafsir = part == null)
            val text = part?.text.orEmpty()
            when {
                // Nothing else was to be heard, so there is nothing to go on with.
                part == null && tracks.none { !it.isTafsir } -> fail()
                text.isEmpty() || (whole && track.ayah != part?.last) -> finished(whole)
                else -> speaker.readBetween("${track.surah}:${track.ayah}", Tafsir.paragraphs(text).map { Spoken(it, Voice.ARABIC) }, from) { if (mine == turn) finished(whole) }
            }
        }
    }

    private fun finished(whole: Boolean) {
        if (current.value?.failed == true) return
        if (index < tracks.lastIndex) {
            index++
            play(whole, 0)
        } else {
            stop()
        }
    }

    private fun fail() {
        listenForPlugs(false)
        ticker?.cancel()
        release()
        current.value = current.value?.copy(playing = false, loading = false, failed = true, positionMillis = running.value)
    }

    private var session: QuranSession? = null

    /** For the notification, which then shows the same buttons as headphones have. */
    val sessionToken get() = session?.token

    init {
        speaker.makeRoom = { if (current.value?.let { it.playing || it.loading } == true) pause() }
        scope.launch(Dispatchers.Main) {
            current.collect { place ->
                if (place == null) begun.value = false else if (place.playing || place.loading) begun.value = true
                if (place == null) {
                    session?.release()
                    session = null
                } else if (place.playing || session != null) {
                    (session ?: QuranSession(context, this@QuranPlayer).also { session = it }).show(place, running.value, speed, reciter.label)
                }
            }
        }
    }

    private fun release() {
        player?.release()
        player = null
    }

    private fun heardAt() = player?.takeIf { current.value?.loading == false }?.currentPosition

    private fun tick() {
        ticker?.cancel()
        ticker = scope.launch(Dispatchers.Main) {
            var turn = 0
            while (isActive) {
                delay(50)
                heardAt()?.let { running.value = it }
                if (++turn % 60 == 0) save()
            }
        }
    }

    private fun save() {
        val place = current.value ?: return
        store.edit().putString("place", with(place) { "${track.surah}|${track.ayah}|${track.isBismillah}|$whole|${running.value}|${track.isTranslation}|${track.isTafsir}" }).apply()
    }

    private fun restored(): Playback? {
        val parts = store.getString("place", null)?.split("|")?.takeIf { it.size >= 5 } ?: return null
        val track = Track(parts[0].toIntOrNull() ?: return null, parts[1].toIntOrNull() ?: return null, parts[2].toBoolean(), parts.getOrNull(5).toBoolean(), parts.getOrNull(6).toBoolean())
        return Playback(track, parts[3].toBoolean(), playing = false, positionMillis = parts[4].toIntOrNull() ?: 0)
    }

    private fun sourceOf(track: Track) = "$SOURCE/${reciter.folder}/${track.file}"

    companion object {
        const val SOURCE = "https://everyayah.com/data"
        const val TIMES = "https://api.quran.com/api/v4/recitations"
    }
}