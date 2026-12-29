// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import app.hamrah.prayer.data.Surahs

/** The buttons of headphones, a car or a watch. There from the first verse until the recitation is ended, also while it rests. */
internal class QuranSession(context: Context, private val player: QuranPlayer) {
    private val session = MediaSession(context, "hamrah-quran").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() = player.resume()
            override fun onPause() = player.pause()
            override fun onStop() = player.pause()
            override fun onSkipToNext() = player.next()
            override fun onSkipToPrevious() = player.previous()
            override fun onSeekTo(pos: Long) = player.seekTo(pos.toInt())
        })
        isActive = true
    }
    val token: MediaSession.Token get() = session.sessionToken

    fun show(place: Playback, position: Int, speed: Float, reciter: String) {
        session.setMetadata(
            MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, titleOf(place.track))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, reciter)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, place.lengthMillis.toLong().takeIf { it > 0 } ?: -1).build(),
        )
        val state = when {
            place.failed -> PlaybackState.STATE_ERROR
            place.loading -> PlaybackState.STATE_BUFFERING
            place.playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        session.setPlaybackState(
            PlaybackState.Builder().setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO,
            ).setState(state, position.toLong(), if (state == PlaybackState.STATE_PLAYING) speed else 0f).build(),
        )
    }

    fun release() = session.release()

    companion object {
        fun titleOf(track: Track) = Surahs.of(track.surah).latin + " " + track.ayah
    }
}
