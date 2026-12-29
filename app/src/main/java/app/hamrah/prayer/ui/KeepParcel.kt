// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.audio.Reciter
import app.hamrah.prayer.audio.SurahCheck
import app.hamrah.prayer.container
import app.hamrah.prayer.data.FetchProblem
import app.hamrah.prayer.data.Parcel
import app.hamrah.prayer.data.Stage
import kotlinx.coroutines.launch

internal fun textOf(problem: FetchProblem) = when (problem) {
    FetchProblem.OFFLINE -> R.string.sv_offline
    FetchProblem.SERVER -> R.string.sv_server
    FetchProblem.DAMAGED -> R.string.sv_broken
    FetchProblem.FULL -> R.string.sv_full
}

/**
 * Keeping something on the phone: size, progress, pause, end and removal. [onFirst] is asked before the
 * very first byte; going on with what was begun needs no second question. [more] stands beside the removal.
 */
@Composable
internal fun KeepParcel(parcel: Parcel, @StringRes removeAsk: Int, onFirst: () -> Unit, more: @Composable () -> Unit = {}) {
    val downloads = LocalContext.current.container.downloads
    val kept by remember(parcel.key) { downloads.watch(parcel) }.collectAsStateWithLifecycle(null)
    var asks by remember(parcel.key) { mutableStateOf(false) }
    val now = kept ?: return
    if (asks) {
        AlertDialog(
            onDismissRequest = { asks = false },
            text = { Text(stringResource(removeAsk)) },
            confirmButton = { Button({ asks = false; downloads.remove(parcel) }) { Text(stringResource(R.string.recite_remove)) } },
            dismissButton = { TextButton({ asks = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val here = sizeText(now.shelf.bytes)
        val whole = sizeText(maxOf(parcel.size, now.shelf.bytes))
        val line = when {
            now.stage == Stage.NONE -> null
            now.stage == Stage.WAITING -> stringResource(R.string.sv_waiting, here, whole)
            now.stage == Stage.DONE -> stringResource(R.string.sv_done, now.shelf.all, here)
            now.stage == Stage.RUNNING && now.shelf.sorting -> stringResource(R.string.sv_sorting)
            now.stage == Stage.RUNNING -> stringResource(R.string.sv_running, here, whole, now.shelf.done, now.shelf.all)
            else -> stringResource(R.string.sv_paused, here, whole)
        }
        line?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (now.stage == Stage.RUNNING && now.shelf.sorting) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else if (now.stage == Stage.RUNNING || now.stage == Stage.WAITING || now.stage == Stage.PAUSED) {
            LinearProgressIndicator({ (now.shelf.bytes.toFloat() / parcel.size.coerceAtLeast(1)).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
        }
        now.problem?.takeIf { now.stage != Stage.DONE }?.let {
            Text(stringResource(textOf(it)), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        FlowRow {
            when (now.stage) {
                Stage.NONE -> TextButton(onFirst) { Text(stringResource(R.string.sv_save, sizeText(parcel.size))) }
                Stage.WAITING, Stage.RUNNING -> TextButton({ downloads.pause(parcel) }) { Text(stringResource(R.string.pause)) }
                Stage.PAUSED -> TextButton({ downloads.start(parcel) }) { Text(stringResource(R.string.sv_go_on)) }
                Stage.FAILED -> TextButton({ downloads.start(parcel) }) { Text(stringResource(R.string.sv_retry)) }
                Stage.DONE -> {
                    more()
                    TextButton({ asks = true }) { Text(stringResource(R.string.recite_remove)) }
                }
            }
            if (now.stage != Stage.NONE && now.stage != Stage.DONE) TextButton({ downloads.remove(parcel) }) { Text(stringResource(R.string.sv_cancel)) }
        }
    }
}

/** A whole surah of one Qari, with a look at whether its files are still what arrived. */
@Composable
internal fun SurahDownload(reciter: Reciter, surah: Int, gate: (() -> Unit) -> Unit) {
    val container = LocalContext.current.container
    val player = container.recitation
    val scope = rememberCoroutineScope()
    val parcel = remember(reciter, surah) { player.parcel(reciter, surah) }
    var checked by remember(reciter, surah) { mutableStateOf<SurahCheck?>(null) }
    KeepParcel(parcel, R.string.sv_remove_ask, { gate { container.downloads.start(parcel) } }) {
        TextButton({ scope.launch { checked = player.check(reciter, surah) } }) { Text(stringResource(R.string.sv_check)) }
    }
    checked?.let { found ->
        Text(
            listOfNotNull(
                stringResource(R.string.sv_good, found.good),
                if (found.unlisted > 0) stringResource(R.string.sv_unlisted, found.unlisted) else null,
                if (found.removed > 0) stringResource(R.string.sv_removed, found.removed) else null,
            ).joinToString(" "),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
