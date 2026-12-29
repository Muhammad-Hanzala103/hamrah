// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import app.hamrah.prayer.data.ModuleRepository
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Length in milliseconds, or null when the file is not playable audio. */
fun audioDuration(file: File): Long? {
    if (!file.exists()) return null
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(file.path)
        val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?.takeIf { hasAudio && it > 0 }
    } catch (_: RuntimeException) {
        null // How the platform reports a file it cannot read.
    } finally {
        retriever.release()
    }
}

/**
 * The one recording or picked file that is not saved yet. It is a file rather than screen state,
 * so a recording survives a phone call, a closed app or an empty battery right after it.
 */
class AudioDraft(private val context: Context, private val name: String = "recitation") {
    val file = File(context.filesDir, "${name}_draft")

    /** Where a recording grows until it is finished. */
    internal val recording = File(context.filesDir, "${name}_recording")

    suspend fun duration(): Long? = withContext(Dispatchers.IO) { audioDuration(file) }

    /** Takes over [finished] if it can be played. */
    fun accept(finished: File): Boolean {
        val good = audioDuration(finished) != null && finished.renameTo(file)
        if (!good) finished.delete()
        return good
    }

    suspend fun import(source: Uri): Boolean = withContext(Dispatchers.IO) {
        val copy = File(context.filesDir, "${name}_import")
        try {
            val input = context.contentResolver.openInputStream(source) ?: return@withContext false
            input.use { from -> copy.outputStream().use(from::copyTo) }
            copy.length() <= ModuleRepository.MAX_FILE_BYTES && accept(copy)
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        } finally {
            copy.delete()
        }
    }

    fun discard() {
        file.delete()
    }
}

/**
 * Records only between [start] and [stop]. Call both from the main thread; the screen stops it
 * whenever the app is no longer visible.
 */
class RecitationRecorder(private val context: Context, private val draft: AudioDraft) {
    private val target = draft.recording
    private var recorder: MediaRecorder? = null
    private var recordedBefore = 0L
    private var runningSince: Long? = null

    val isPaused: Boolean get() = recorder != null && runningSince == null

    fun elapsedMillis(): Long = recordedBefore + (runningSince?.let { SystemClock.elapsedRealtime() - it } ?: 0)

    /** False when the microphone is not available. [onFull] is called when the size limit is reached. */
    fun start(onFull: () -> Unit): Boolean {
        target.delete()
        val new = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        try {
            new.setAudioSource(MediaRecorder.AudioSource.MIC)
            new.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            new.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            new.setAudioChannels(1)
            new.setAudioSamplingRate(44_100)
            new.setAudioEncodingBitRate(96_000)
            new.setMaxFileSize(ModuleRepository.MAX_FILE_BYTES - 1024 * 1024)
            new.setOutputFile(target.path)
            new.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) onFull()
            }
            new.prepare()
            new.start()
        } catch (_: IOException) {
            new.release()
            return false
        } catch (_: RuntimeException) {
            new.release() // Another app is using the microphone, or the phone refuses the format.
            return false
        }
        recorder = new
        recordedBefore = 0
        runningSince = SystemClock.elapsedRealtime()
        return true
    }

    fun togglePause() {
        val current = recorder ?: return
        val since = runningSince
        if (since == null) {
            current.resume()
            runningSince = SystemClock.elapsedRealtime()
        } else {
            current.pause()
            recordedBefore += SystemClock.elapsedRealtime() - since
            runningSince = null
        }
    }

    /** True when there is now a usable draft; false when nothing was recording or nothing was heard. */
    fun stop(): Boolean {
        val current = recorder ?: return false
        recorder = null
        runningSince = null
        try {
            current.stop()
        } catch (_: RuntimeException) {
            // Thrown when stopped at once or already full; whether the file is usable is checked below.
        } finally {
            current.release()
        }
        return draft.accept(target)
    }
}

data class PlayerState(
    val id: String? = null,
    val playing: Boolean = false,
    val positionMillis: Int = 0,
    val durationMillis: Int = 0,
)

/** Plays one file at a time. Main thread only. */
class AudioPlayer(private val context: Context) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { change -> if (change < 0) pause() }
        .build()
    private var player: MediaPlayer? = null
    private val mutableState = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = mutableState.asStateFlow()

    fun toggle(id: String, file: File) {
        when {
            mutableState.value.id != id -> open(id, file)
            mutableState.value.playing -> pause()
            else -> resume()
        }
    }

    fun seekTo(millis: Int) {
        player?.seekTo(millis)
        mutableState.update { it.copy(positionMillis = millis) }
    }

    fun updatePosition() {
        val current = player ?: return
        mutableState.update { it.copy(positionMillis = current.currentPosition) }
    }

    fun stop() {
        player?.release()
        player = null
        manager.abandonAudioFocusRequest(focus)
        mutableState.value = PlayerState()
    }

    private fun open(id: String, file: File) {
        stop()
        val new = MediaPlayer()
        try {
            new.setAudioAttributes(attributes)
            new.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
            new.setDataSource(file.path)
            new.prepare() // A local file, so this takes milliseconds.
        } catch (_: IOException) {
            new.release()
            return
        }
        new.setOnCompletionListener {
            manager.abandonAudioFocusRequest(focus)
            mutableState.update { state -> state.copy(playing = false, positionMillis = 0) }
        }
        player = new
        mutableState.value = PlayerState(id, durationMillis = new.duration)
        resume()
    }

    private fun resume() {
        val current = player ?: return
        if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        current.start()
        mutableState.update { it.copy(playing = true) }
    }

    private fun pause() {
        player?.takeIf { it.isPlaying }?.pause()
        mutableState.update { it.copy(playing = false) }
    }
}
