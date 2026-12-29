// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.diagnostics.CrashLog
import app.hamrah.prayer.diagnostics.shareReport

/** What the app noted when something went wrong. It leaves the phone only through the owner's own share button. */
@Composable
fun CheckPage() {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var report by remember { mutableStateOf(CrashLog.report(context)) }
    LaunchedEffect(Unit) { CrashLog.seen(context) }
    PageColumn {
        PageCard(R.drawable.art_care) {
            Text(stringResource(R.string.check_note))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { activity?.let(::shareReport) }) { Text(stringResource(R.string.rescue_share)) }
                TextButton(onClick = {
                    CrashLog.forget(context)
                    report = CrashLog.report(context)
                }) { Text(stringResource(R.string.check_clear)) }
            }
        }
        HamrahCard { SelectionContainer { Text(ltr(report), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) } }
    }
}