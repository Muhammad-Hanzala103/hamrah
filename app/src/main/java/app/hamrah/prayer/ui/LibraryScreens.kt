// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import app.hamrah.prayer.ui.theme.HangingLines
import app.hamrah.prayer.data.isArabicScript
import app.hamrah.prayer.ui.theme.UrduFont
import app.hamrah.prayer.data.isUrdu
import app.hamrah.prayer.data.TextLanguage
import androidx.compose.ui.text.font.FontWeight
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.audio.Spoken
import app.hamrah.prayer.audio.Voice
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Ayah
import app.hamrah.prayer.data.AyahRef
import app.hamrah.prayer.data.Mushaf
import app.hamrah.prayer.data.Reading
import app.hamrah.prayer.data.Surahs
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/** Has every sign of pause of the Indo-Pak script and draws the ring around the number of a verse. */
internal val QuranFont = FontFamily(Font(R.font.quran))

internal val ArabicStyle = TextStyle(
    fontFamily = QuranFont, localeList = LocaleList("ar"),
    fontSize = 29.sp, lineHeight = 58.sp, textAlign = TextAlign.Right, textDirection = TextDirection.Rtl,
)
/** Sayings and duas. Verses of the Quran keep [ArabicStyle]: the Urdu font has not all of their signs. */
internal val SayingStyle = TextStyle(
    fontFamily = UrduFont, localeList = LocaleList("ar"),
    fontSize = 24.sp, lineHeight = 55.sp, lineHeightStyle = HangingLines, textAlign = TextAlign.Right, textDirection = TextDirection.Rtl,
)
/** Plain Arabic of an explanation, smaller than a quoted original. */
internal val ArabicTextStyle = TextStyle(fontFamily = UrduFont, localeList = LocaleList("ar"), fontSize = 20.sp, lineHeight = 42.sp, lineHeightStyle = HangingLines, textDirection = TextDirection.Rtl)
internal val UrduStyle = TextStyle(
    fontFamily = UrduFont, fontWeight = FontWeight.Normal, localeList = LocaleList("ur"),
    fontSize = 20.5.sp, lineHeight = 40.sp, lineHeightStyle = HangingLines, textAlign = TextAlign.Right, textDirection = TextDirection.Rtl,
)

/** The same place in a layout, but in the script of [language]: Urdu needs larger letters and more height. */
internal fun TextStyle.of(language: TextLanguage): TextStyle = when {
    !language.isRtl -> this
    // An app in this script has these sizes already.
    fontFamily == UrduFont -> copy(textAlign = TextAlign.Start, textDirection = TextDirection.Rtl)
    else -> copy(
        fontFamily = UrduFont, localeList = LocaleList(if (language == TextLanguage.URDU) "ur" else "ar"),
        fontSize = fontSize * 1.32f, lineHeight = fontSize * 2.35f, lineHeightStyle = HangingLines, textAlign = TextAlign.Start, textDirection = TextDirection.Rtl,
    )
}

/** For a text of which only the words are known, such as an answer or a result of the search. */
internal fun TextStyle.of(text: String) = if (isArabicScript(text)) of(if (isUrdu(text)) TextLanguage.URDU else TextLanguage.ARABIC) else this

@Composable
fun QuranScreen(target: String? = null) {
    val container = LocalContext.current.container
    val stored by container.settings.reading.collectAsStateWithLifecycle(null)
    // "surah:ayah" of the place being read, or "para:5"; null shows the list.
    var open by rememberSaveable { mutableStateOf(target) }
    // From the search, going back leads to the search.
    BackHandler(enabled = open != null && target == null) { open = null }
    // Drawn once the bookmark is known, so the list starts at its top.
    val reading: Reading = stored ?: return
    val texts by container.quranTexts.state.collectAsStateWithLifecycle()

    val quran by produceState<Map<Int, List<Ayah>>?>(null, texts.chosen) { value = container.library.quran() }
    var back by rememberSaveable { mutableStateOf(false) }
    val all = quran
    val para = open?.takeIf { it.startsWith("para:") }?.substringAfter(":")?.toIntOrNull()?.takeIf { it in 1..30 }
    if (para != null) {
        if (all == null) return
        // The part before is opened at its end, so that the pages go on backwards.
        ParaReader(
            para, all, reading.bookmarks, back,
            Turning(
                if (para > 1) Turn(stringResource(R.string.quran_para, para - 1)) { back = true; open = "para:${para - 1}" } else null,
                if (para < 30) Turn(stringResource(R.string.quran_para, para + 1)) { back = false; open = "para:${para + 1}" } else null,
            ),
        )
        return
    }
    val place = open?.let(AyahRef::parse)
    if (place != null) {
        if (all == null) return
        VerseReader(place, all.getValue(place.surah), null, reading.bookmarks, true, Turning(
            if (place.surah > 1) Turn(surahName(place.surah - 1)) { open = "${place.surah - 1}:${if (container.recitation.asBook) all.getValue(place.surah - 1).size else 1}" } else null,
            if (place.surah < 114) Turn(surahName(place.surah + 1)) { open = "${place.surah + 1}:1" } else null,
        ))
        return
    }
    var byPara by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = pagePadding(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        reading.lastRead?.let { last ->
            item {
                HamrahCard(onClick = { open = last.toString() }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Art(R.drawable.art_quran, 84.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.continue_reading, surahName(last.surah), last.ayah), style = MaterialTheme.typography.titleLarge)
                            quran?.let { Text(rukusPassed(last, null, it), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            }
        }
        if (reading.bookmarks.isNotEmpty()) {
            item { Text(stringResource(R.string.bookmarks), style = MaterialTheme.typography.titleSmall) }
            items(reading.bookmarks.sortedWith(compareBy({ it.surah }, { it.ayah })), key = { "b$it" }) { mark ->
                TextButton(onClick = { open = mark.toString() }) {
                    Text(ayahLabel(mark.surah, mark.ayah))
                }
            }
        }
        item(key = "texts") { ReadingTextsCard() }
        item(key = "signs") { SignsCard() }
        item(key = "parts") {
            Segments(listOf(false, true), byPara, { stringResource(if (it) R.string.quran_paras else R.string.quran_surahs) }) { byPara = it }
        }
        if (byPara) items(Mushaf.paras.size, key = { "p$it" }) { index ->
            val first = Mushaf.paras[index]
            HamrahCard(onClick = { open = "para:${index + 1}" }, padding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StarNumber("${index + 1}")
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.quran_para, index + 1), style = MaterialTheme.typography.titleMedium)
                        Text(ayahLabel(first.surah, first.ayah), style = MaterialTheme.typography.bodySmall)
                        quran?.let { all ->
                            val rukus = remember(index, all) { Mushaf.para(index + 1, all).count(Mushaf::endsRuku) }
                            Text(stringResource(R.string.rukus_count, rukus), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(quran?.let { Mushaf.paraName(index + 1, it) }.orEmpty(), color = MaterialTheme.colorScheme.secondary, style = ArabicStyle.copy(fontSize = 22.sp, lineHeight = 40.sp))
                }
            }
        } else items(Surahs.all, key = { it.number }) { surah ->
            HamrahCard(onClick = { open = "${surah.number}:1" }, padding = 12.dp) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StarNumber("${surah.number}")
                    val verses = quran?.get(surah.number)
                    val size = verses?.let { stringResource(R.string.surah_size, it.size, it.count(Mushaf::endsRuku)) }
                    Column(Modifier.weight(1f)) {
                        if (isRtl()) Text(surah.arabic, style = MaterialTheme.typography.titleLarge)
                        else Text(surah.latin, style = MaterialTheme.typography.titleMedium)
                        if (size != null) Text(size, style = MaterialTheme.typography.bodySmall)
                    }
                    if (!isRtl()) Text(surah.arabic, style = MaterialTheme.typography.titleLarge.of(TextLanguage.ARABIC))
                }
            }
        }
        item { Text(stringResource(R.string.quran_listen_note), style = MaterialTheme.typography.bodySmall) }
        item { Text(stringResource(R.string.quran_source) + "\n" + stringResource(R.string.quran_script), style = MaterialTheme.typography.bodySmall) }
    }
}

/** The rukus that are finished after verse [last]: of its surah, and of the para for whoever reads that. */
@Composable
internal fun rukusPassed(last: AyahRef, para: Int?, quran: Map<Int, List<Ayah>>): String {
    val (surah, part) = remember(last, para, quran) {
        Mushaf.rukusUntil(last, quran.getValue(last.surah)) to para?.let { Mushaf.rukusUntil(last, Mushaf.para(it, quran)) }
    }
    return listOfNotNull(
        part?.let { stringResource(R.string.rukus_para, para ?: 0, it.passed, it.all) },
        stringResource(R.string.rukus_surah, surahName(last.surah), surah.passed, surah.all),
    ).joinToString("\n")
}

/** Items above the first verse. */
private const val HEAD = 1

@Composable
internal fun SurahReader(place: AyahRef, bookmarks: Set<AyahRef>, rememberPlace: Boolean = true) {
    val container = LocalContext.current.container
    val texts by container.quranTexts.state.collectAsStateWithLifecycle()
    val ayahs by produceState<List<Ayah>?>(null, place.surah, texts.chosen) { value = container.library.surah(place.surah) }
    VerseReader(place, ayahs, null, bookmarks, rememberPlace, Turning())
}

/** One of the thirty parts, from its first verse to its last. */
@Composable
private fun ParaReader(para: Int, quran: Map<Int, List<Ayah>>, bookmarks: Set<AyahRef>, atEnd: Boolean, turning: Turning) {
    val container = LocalContext.current.container
    val verses = remember(para, quran) { Mushaf.para(para, quran) }
    val first = Mushaf.paras[para - 1]
    val end = verses.last().takeIf { atEnd && container.recitation.asBook }
    VerseReader(end?.let { AyahRef(it.surah, it.number) } ?: first, verses, para, bookmarks, true, turning)
}

@OptIn(FlowPreview::class)
@Composable
private fun VerseReader(place: AyahRef, loaded: List<Ayah>?, para: Int?, bookmarks: Set<AyahRef>, rememberPlace: Boolean, turning: Turning) {
    val container = LocalContext.current.container
    val open = LocalOpen.current
    val gate = rememberRecitationGate()
    var book by rememberSaveable { mutableStateOf(container.recitation.asBook) }
    if (loaded == null) {
        Text(stringResource(R.string.loading), Modifier.padding(24.dp))
        return
    }
    if (book) {
        BookReader(place, loaded, para, rememberPlace, turning) {
            book = false
            container.recitation.asBook = false
        }
        return
    }
    val quran by produceState<Map<Int, List<Ayah>>?>(null) { value = container.library.quran() }
    fun indexOf(ref: AyahRef) = loaded.indexOfFirst { it.surah == ref.surah && it.number == ref.ayah }
    val list = key(loaded.first().surah, para) { rememberReadyListState(indexOf(place).let { if (it <= 0) 0 else it + HEAD }) }
    LaunchedEffect(loaded) {
        if (!rememberPlace) return@LaunchedEffect
        snapshotFlow { list.firstVisibleItemIndex }.debounce(800).collect { index ->
            loaded[(index - HEAD).coerceIn(loaded.indices)].let { container.settings.setLastRead(AyahRef(it.surah, it.number)) }
        }
    }
    val playback by container.recitation.state.collectAsStateWithLifecycle()
    val heard = playback?.track?.takeIf { playback?.playing == true }?.let { indexOf(AyahRef(it.surah, it.ayah)) }?.takeIf { it >= 0 }
    // The text follows the recitation of the whole surah.
    LaunchedEffect(heard) { if (heard != null && playback?.whole == true) list.animateScrollToItem(heard + HEAD) }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        contentPadding = pagePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "recitation") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BookSwitch(false) {
                    book = true
                    container.recitation.asBook = true
                }
                TurnRow(turning)
                RecitationBar(place.surah, place.ayah, own = rememberPlace)
                OneLine(count = 2) { if (it == 0) ReadingTextsChip() else TafsirSwitch() }
            }
        }
        items(loaded, key = { "${it.surah}:${it.number}" }) { ayah ->
            val ref = AyahRef(ayah.surah, ayah.number)
            val marked = ref in bookmarks
            // Within a para the next surah begins under its name.
            if (para != null && ayah.number == 1) Text(
                "سُوۡرَةُ " + Surahs.of(ayah.surah).arabic, Modifier.fillMaxWidth().padding(top = 8.dp),
                color = MaterialTheme.colorScheme.primary, style = ArabicStyle.copy(textAlign = TextAlign.Center),
            )
            HamrahCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            ayahLabel(ayah.surah, ayah.number), Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        ReciteButton(ref, gate)
                        ListenTranslation(ayah)
                        IconButton(onClick = { open(Page.SHARE, "ayah:$ref") }) { Icon(Glyphs.Share, stringResource(R.string.share)) }
                        IconButton(onClick = {
                            container.scope.launch { container.settings.setBookmark(ref, !marked) }
                        }) {
                            Icon(
                                Glyphs.Bookmark, stringResource(if (marked) R.string.remove_bookmark else R.string.bookmark),
                                tint = if (marked) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                            )
                        }
                    }
                    VerseText(ayah, recitedWord(ayah))
                    TranslationText(ayah)
                    TafsirPart(ayah)
                    val all = quran
                    if (all != null && Mushaf.endsRuku(ayah)) {
                        HorizontalDivider()
                        Text(rukusPassed(ref, para, all), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        item(key = "turn") { TurnRow(turning) }
    }
}

