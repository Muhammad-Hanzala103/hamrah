// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.hamrah.prayer.R
import app.hamrah.prayer.ui.theme.LocalDark

private val PARTS = listOf(
    R.string.signs_vowels_title to R.string.signs_vowels,
    R.string.signs_waqf_title to R.string.signs_waqf,
    R.string.signs_page_title to R.string.signs_page,
)

/** Opens the list of all signs with their meaning. */
@Composable
internal fun SignsCard() {
    var open by rememberSaveable { mutableStateOf(false) }
    HamrahCard(padding = 12.dp, onClick = { open = true }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("بَ ۘ ۩", color = MaterialTheme.colorScheme.secondary, style = ArabicStyle.copy(fontSize = 24.sp, lineHeight = 40.sp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.signs_title), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.signs_note), style = MaterialTheme.typography.bodySmall)
            }
            Icon(Glyphs.Forward, null)
        }
    }
    if (open) Dialog({ open = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { SignsGuide { open = false } }
}

@Composable
private fun SignsGuide(onClose: () -> Unit) = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    val parts = PARTS.map { (title, text) -> title to stringResource(text).split("\n").map { it.split("|") } }
    LazyColumn(Modifier.windowInsetsPadding(WindowInsets.safeDrawing), contentPadding = pagePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Glyphs.Back, stringResource(R.string.back)) }
                Text(stringResource(R.string.signs_title), style = MaterialTheme.typography.titleLarge)
            }
        }
        for ((title, rows) in parts) {
            item { SectionTitle(stringResource(title)) }
            items(rows) { (sign, name, meaning) ->
                HamrahCard(padding = 10.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.width(76.dp), contentAlignment = Alignment.Center) {
                            val style = ArabicStyle.copy(textAlign = TextAlign.Center, lineHeight = 48.sp)
                            // The circle is shown as it stands in the text.
                            if (sign == "○") QuranText(AnnotatedString("\u06DD\u06F7"), UNREAD, style = style)
                            // A small sign needs something to stand on.
                            else Text(if (sign.length == 1 && sign[0] in '\u06D6'..'\u06ED' && sign[0] != '\u06E9') "\u00A0$sign" else sign, color = MaterialTheme.colorScheme.secondary, style = style)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(name, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                            Text(meaning, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.signs_colors_title)) }
        item { HamrahCard(padding = 12.dp) { ColourLegend(Paper.of(LocalDark.current)) } }
        item { Text(stringResource(R.string.signs_teacher), style = MaterialTheme.typography.bodySmall) }
    }
}

/** What the coloured letters of the page mean. */
@Composable
internal fun ColourLegend(paper: Paper) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    @Composable
    fun row(color: Color, text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(12.dp).background(color, CircleShape))
        Text(text, Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.bodySmall)
    }
    row(paper.ghunna, stringResource(R.string.tajweed_ghunna))
    row(paper.qalqala, stringResource(R.string.tajweed_qalqala))
}
