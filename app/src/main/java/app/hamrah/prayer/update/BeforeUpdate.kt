// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.update

import android.content.Context
import androidx.core.content.edit
import app.hamrah.prayer.BuildConfig
import app.hamrah.prayer.backup.AutoBackup
import app.hamrah.prayer.backup.BackupManager
import app.hamrah.prayer.backup.Kept
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

enum class FolderOutcome { SAVED, NOT_CONNECTED, WAITS_FOR_WIFI, FAILED }

/** [snapshot] and [folder] stay null until they were tried. */
data class Safety(val running: Boolean = false, val snapshot: Boolean? = null, val folder: FolderOutcome? = null) {
    val isDone: Boolean get() = !running && snapshot != null
}

/** Counts of records right before the last update and what is here now. */
data class AfterUpdate(val before: Int, val now: Int)

/** Copies made before a new version touches anything. What did not work is said, never hidden behind an older copy. */
class BeforeUpdate(
    private val context: Context, suffix: String, private val auto: AutoBackup, private val manager: BackupManager, private val isMetered: () -> Boolean,
) {
    private val store = context.getSharedPreferences("before_update$suffix", Context.MODE_PRIVATE)
    private val mutableState = MutableStateFlow(Safety())
    val state: StateFlow<Safety> = mutableState.asStateFlow()

    suspend fun prepare() {
        if (state.value.running) return
        mutableState.value = Safety(running = true)
        try {
            val snapshot = auto.remember(Kept.UPDATE)
            if (snapshot) manager.summary()?.let { store.edit { putInt(CODE, BuildConfig.VERSION_CODE).putInt(RECORDS, it.records) } }
            mutableState.value = Safety(running = true, snapshot = snapshot)
            mutableState.value = Safety(snapshot = snapshot, folder = toFolder())
        } finally {
            // Also when it was cut short: a missing answer counts as not saved.
            mutableState.value = state.value.let { it.copy(running = false, snapshot = it.snapshot ?: false, folder = it.folder ?: FolderOutcome.FAILED) }
        }
    }

    private suspend fun toFolder(): FolderOutcome {
        if (auto.state.value.folder.name == null) return FolderOutcome.NOT_CONNECTED
        if (!auto.run()) return FolderOutcome.FAILED
        if (auto.state.value.wifiOnly && isMetered()) return FolderOutcome.WAITS_FOR_WIFI
        withTimeoutOrNull(TIME_LIMIT) { auto.send() }
        val folder = auto.state.value.folder
        return if (!folder.isWaiting && folder.failure == null) FolderOutcome.SAVED else FolderOutcome.FAILED
    }

    /** Null unless a newer version is running than the one that made the copy. */
    suspend fun compare(): AfterUpdate? {
        val code = store.getInt(CODE, 0)
        if (code == 0 || code >= BuildConfig.VERSION_CODE) return null
        return manager.summary()?.let { AfterUpdate(store.getInt(RECORDS, 0), it.records) }
    }

    private companion object {
        const val CODE = "code"
        const val RECORDS = "records"
        const val TIME_LIMIT = 120_000L
    }
}
