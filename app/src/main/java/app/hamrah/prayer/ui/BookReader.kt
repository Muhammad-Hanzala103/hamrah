// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.graphicsLayer
import app.hamrah.prayer.audio.Track
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.audio.WordTimes
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Ayah
import app.hamrah.prayer.data.AyahRef
import app.hamrah.prayer.data.Mushaf
import app.hamrah.prayer.data.SameWords
import app.hamrah.prayer.data.Surahs
import app.hamrah.prayer.data.easternDigits
import app.hamrah.prayer.ui.theme.LocalDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What comes before or after a surah or a para: its name, and the way there. */
internal class Turn(val label: String, val go: () -> Unit)

/** The way to the neighbours, so that the Quran can be read on without going back to the list. */
internal class Turning(val previous: Turn? = null, val next: Turn? = null)

/** The names of the neighbours to tap on, the one before at the start of the line. */
@Composable
internal fun TurnRow(turning: Turning) {
    if (turning.previous == null && turning.next == null) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        turning.previous?.let { TextButton(onClick = it.go) { Text("‹ " + it.label, maxLines = 1) } }
        Spacer(Modifier.weight(1f))
        turning.next?.let { TextButton(onClick = it.go) { Text(it.label + " ›", maxLines = 1) } }
    }
}

/** Verse by verse or as pages. */
@Composable
internal fun BookSwitch(book: Boolean, modifier: Modifier = Modifier, onChange: () -> Unit) = Segments(
    modifier, listOf(true, false), book, { stringResource(if (it) R.string.quran_book else R.string.quran_verses) },
) { if (it != book) onChange() }

/**
 * What of [ayah] is being recited, as a range in its text: the word, if the source has published its time
 * for this very recording, otherwise all that the recording holds.
 */
@Composable
internal fun recitedWord(ayah: Ayah): Pair<Int, Int>? {
    val player = LocalContext.current.container.recitation
    val state by player.state.collectAsStateWithLifecycle()
    val playback = state?.takeIf { it.playing && !it.loading && !it.track.isSpoken && it.track.surah == ayah.surah && it.track.ayah == ayah.number }
    val track = playback?.track
    val position = player.position.collectAsStateWithLifecycle()
    val times by produceState<List<IntArray>?>(null, track) { value = track?.let { player.wordsOf(it) } }
    if (playback == null || track == null) return null
    val head = ayah.number == 1 && ayah.surah != 1 && ayah.surah != 9
    // The place moves twenty times a second; only a new word draws the text again.
    val word by remember(ayah, track, times, playback.lengthMillis) {
        derivedStateOf {
            WordTimes.wordAt(ayah.shown, times, position.value, playback.lengthMillis, head, track.isBismillah)
                ?: WordTimes.wholeOf(ayah.shown, head, track.isBismillah)
        }
    }
    return word
}

/** The pages of [book] for one width and height of a line. */
private class BookPages(val book: Book, val blocks: List<TextBlock>, val pages: List<PageLines>, val form: PageForm) {
    fun lineOf(place: Int): Int = blocks.last { it.from <= place }.lineOf(place)
    fun pageOf(place: Int): Int = pages.indexOfLast { it.text.first <= place }.coerceAtLeast(0)
}

/** Everything of the book that is the same on the page within the app and on the whole screen. */
private class Book(val verses: List<Ayah>, val para: Int?, val running: RunningText, val quran: Map<Int, List<Ayah>>?, val paper: Paper, val pen: InkPen, val measurer: TextMeasurer) {
    val pauses = pausesIn(running.text, running.ends, pen.signs)
}

/**
 * [verses], a surah or a para, as pages of fifteen lines like a printed copy, turned from left to right.
 * [place] is where to open it; beyond the last page [turning] goes on.
 */
@Composable
internal fun BookReader(place: AyahRef, verses: List<Ayah>, para: Int?, rememberPlace: Boolean, turning: Turning, onVerses: () -> Unit) {
    val container = LocalContext.current.container
    val player = container.recitation
    val running = remember(verses) { runningText(verses) }
    val quran by produceState<Map<Int, List<Ayah>>?>(null) { value = container.library.quran() }
    val dark = LocalDark.current
    var whole by rememberSaveable { mutableStateOf(false) }
    var translated by rememberSaveable { mutableStateOf(player.withTranslation) }
    // Where the shown page begins, as a place in the text: both sizes of the page find it again.
    var here by rememberSaveable(verses.first().surah, verses.first().number, para) { mutableIntStateOf(running.startOf(verses.indexOfFirst { it.surah == place.surah && it.number == place.ayah }.coerceAtLeast(0))) }
    val pen = rememberInkPen()
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val book = remember(running, quran, dark) { Book(verses, para, running, quran, Paper.of(dark), pen, measurer) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Fifteen lines fill the page; a line is never so low that the vowel signs touch.
        val line = ((maxHeight - LocalBottomSpace.current - 74.dp - PageForm.AROUND) / LINES).coerceIn(34.dp, 60.dp)
        val pages = rememberPages(book, maxWidth - 12.dp, line)
        if (pages == null) {
            Text(stringResource(R.string.loading), Modifier.padding(24.dp))
            return@BoxWithConstraints
        }
        BookPager(book, pages, here, Modifier.fillMaxSize(), following = !whole, turning, { page ->
            here = page.text.first
            if (rememberPlace) verses[running.firstOn(page.text)].let { container.settings.setLastRead(AyahRef(it.surah, it.number)) }
        }) { page, spot, turn ->
            val notes = pageNotes(book, pages, page)
            val shown = verses[running.firstOn(page.text)]
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PageArrows(turn, MaterialTheme.colorScheme.secondary) { BookSwitch(true, Modifier.weight(1f), onVerses) }
                BookPage(book, pages, page, notes.first, spot)
                PageArrows(turn, MaterialTheme.colorScheme.secondary) {
                    Text(stringResource(R.string.quran_page_of, pages.pages.indexOf(page) + 1, pages.pages.size), Modifier.weight(1f), textAlign = TextAlign.Center)
                }
                TurnRow(turning)
                rukusOn(book, page)?.let { Text(it, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center) }
                OneLine(count = 4) { index ->
                    when (index) {
                        0 -> FilterChip(false, { whole = true }, { Text(stringResource(R.string.quran_full)) })
                        1 -> FilterChip(translated, {
                            translated = !translated
                            player.withTranslation = translated
                        }, { Text(stringResource(R.string.show_translation)) })
                        2 -> ReadingTextsChip()
                        else -> TafsirSwitch()
                    }
                }
                RecitationBar(shown.surah, shown.number, own = rememberPlace)
                if (notes.second.isNotEmpty()) SameWordsCard(book, notes.second)
                val explained by container.tafsir.everywhere.collectAsStateWithLifecycle()
                // What is read aloud can be followed, also when the page carries nothing else below it.
                val said = saidBetween()
                val all = translated || explained
                if (all || said != null) {
                    for (index in running.verseAt(page.text.first)..running.verseAt(page.text.last)) {
                        val ayah = verses[index]
                        val isSaid = said?.surah == ayah.surah && said.ayah == ayah.number
                        if (!all && !isSaid) continue
                        val saysMeaning = isSaid && said.isTranslation
                        HamrahCard(padding = 12.dp) {
                            Text(ayahLabel(ayah.surah, ayah.number), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                            if (translated || saysMeaning) TranslationText(ayah)
                            if (all || said?.isTafsir == true) TafsirPart(ayah)
                        }
                    }
                }
                HamrahCard(padding = 12.dp) { ColourLegend(book.paper) }
                SignsCard()
                Text(
                    stringResource(R.string.quran_book_note), Modifier.padding(bottom = 16.dp + LocalBottomSpace.current + LocalBarSpace.current),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    if (whole) WholePage(book, here, dark, turning, { here = it }) { whole = false }
}

/** Only the page, on the whole screen. */
@Composable
private fun WholePage(book: Book, here: Int, dark: Boolean, turning: Turning, onPlace: (Int) -> Unit, onClose: () -> Unit) =
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        LaunchedEffect(dark) {
            // The clock of the phone stays readable on a light page.
            (view.parent as? DialogWindowProvider)?.window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !dark }
        }
        BoxWithConstraints(Modifier.fillMaxSize().background(book.paper.sheet).windowInsetsPadding(WindowInsets.safeDrawing)) {
            val line = ((maxHeight - 48.dp - PageForm.AROUND) / LINES).coerceIn(34.dp, 62.dp)
            val pages = rememberPages(book, maxWidth - 4.dp, line) ?: return@BoxWithConstraints
            BookPager(book, pages, here, Modifier.fillMaxSize(), following = true, turning, { onPlace(it.text.first) }) { page, spot, turn ->
                val notes = pageNotes(book, pages, page)
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    BookPage(book, pages, page, notes.first, spot)
                    saidBetween()?.let { said ->
                        verses(book, page).firstOrNull { it.surah == said.surah && it.number == said.ayah }?.let { ayah ->
                            HamrahCard(Modifier.padding(horizontal = 8.dp), padding = 12.dp) { if (said.isTafsir) TafsirPart(ayah) else TranslationText(ayah) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClose) { Icon(Glyphs.Close, stringResource(R.string.back), tint = book.paper.note) }
                        // How far the reader is, then the notes of the margin: number, surah, ruku.
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            rukusOn(book, page)?.let { Text(it, color = book.paper.ring, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                            notes.second.forEachIndexed { index, same ->
                                Text("${index + 1}  " + same.elsewhere.map { placeLabel(book, it) }.joinToString(" · "), color = book.paper.note, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                        }
                        PageArrows(turn, book.paper.title, Modifier) {}
                    }
                }
            }
        }
    }

private fun verses(book: Book, page: PageLines) = book.verses.subList(book.running.verseAt(page.text.first), book.running.verseAt(page.text.last) + 1)

/** The translation or the tafsir that is read between two recitations right now. */
@Composable
private fun saidBetween(): Track? {
    val state by LocalContext.current.container.recitation.state.collectAsStateWithLifecycle()
    return state?.takeIf { it.playing }?.track?.takeIf { it.isSpoken }
}

@Composable
private fun rememberPages(book: Book, width: Dp, line: Dp): BookPages? {
    val density = LocalDensity.current
    val pages by produceState<BookPages?>(null, book.running, book.paper, width, line, density) {
        value = withContext(Dispatchers.Default) {
            // The page is fitted to the screen; large text of the phone would make the lines higher than their rules.
            with(Density(density.density, fontScale = 1f)) {
                // Whole pixels, so that the rules and the lines of the text never drift apart.
                val high = line.roundToPx()
                val form = PageForm(this, width.toPx(), high.toFloat())
                val style = ArabicStyle.copy(
                    lineHeight = high.toFloat().toSp(), fontSize = (high * 0.56f).toSp(), textAlign = TextAlign.Right,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                )
                val text = book.running.coloured(book.paper, book.pauses)
                val rooms = roomAfter(book.running.text, book.pauses)
                val size = style.fontSize.toPx()
                var lines = 0
                val room = Constraints.fixedWidth(form.textWidth.toInt())
                val blocks = book.running.parts().flatMap { (part, centred) ->
                    val words = text.subSequence(part.first, part.last + 1)
                    if (centred) {
                        listOf(TextBlock(part.first, lines, book.measurer.measure(words, style.copy(textAlign = TextAlign.Center), constraints = room, density = this)))
                    } else {
                        // Android fills a line when it draws, but gives places as if it had not, and the circles would
                        // stand on the words. So each line is filled here and laid out by itself.
                        val loose = book.measurer.measure(words, style, constraints = room, density = this)
                        (0 until loose.lineCount).map { line ->
                            val from = loose.getLineStart(line)
                            val end = loose.getLineEnd(line, visibleEnd = true)
                            // A sign at the end of a line gets its room there, as far as the line has some to give.
                            val last = book.pauses.firstOrNull { it.to == part.first + end }?.let { (it.width - 0.2f) * size } ?: 0f
                            val gap = if (line == loose.lineCount - 1) 0f else loose.gapToFill(line, last)
                            val filled = words.subSequence(from, loose.getLineEnd(line)).spaced(this, end - from, gap) { at -> (rooms[part.first + from + at] ?: 0f) * size }
                            TextBlock(part.first + from, lines + line, book.measurer.measure(filled, style, constraints = room, density = this))
                        }
                    }.also { lines = it.last().endLine }
                }
                fun blockOf(line: Int) = blocks.last { it.firstLine <= line }
                val pages = pagesOf(lines, book.running.headings.map { heading -> blocks.first { it.from == heading.from }.firstLine }) { first, end ->
                    val opens = blockOf(first)
                    val closes = blockOf(end - 1)
                    opens.from + opens.layout.getLineStart(first - opens.firstLine) until closes.from + closes.layout.getLineEnd(end - 1 - closes.firstLine)
                }
                BookPages(book, blocks, pages, form)
            }
        }
    }
    // While another surah is laid out, the pages of the one before do not fit its text.
    return pages?.takeIf { it.book.running === book.running }
}

/** What every space of [line] has to grow by to fill it up to [last], a pixel less so that nothing moves to the next line. */
private fun TextLayoutResult.gapToFill(line: Int, last: Float): Float {
    val spaces = (getLineStart(line) until getLineEnd(line, visibleEnd = true)).count { layoutInput.text[it] == ' ' }
    val free = size.width - (getLineRight(line) - getLineLeft(line)) - 1 - last
    return if (spaces == 0 || free <= 0) 0f else free / spaces
}

/** With spaces wider by [gap] up to [end]; [room] is what a space already has more than others, for the last width given to it counts alone. */
private fun AnnotatedString.spaced(density: Density, end: Int, gap: Float, room: (Int) -> Float): AnnotatedString = if (gap <= 0) this else buildAnnotatedString {
    append(this@spaced)
    for (at in 0 until end) if (this@spaced[at] == ' ') addStyle(SpanStyle(letterSpacing = with(density) { (gap + room(at)).toSp() }), at, at + 1)
}

/** Turns the pages, by hand and with the word that is heard. */
@OptIn(FlowPreview::class)
@Composable
private fun BookPager(
    book: Book, pages: BookPages, here: Int, modifier: Modifier, following: Boolean, turning: Turning, onPage: suspend (PageLines) -> Unit,
    content: @Composable (PageLines, Pair<Int, Int>?, (Int) -> Unit) -> Unit,
) {
    // Before the first and after the last page lies one more, which leads to the neighbour.
    val lead = if (turning.previous != null) 1 else 0
    val count = pages.pages.size + lead + if (turning.next != null) 1 else 0
    val scope = rememberCoroutineScope()
    val player = LocalContext.current.container.recitation
    val pager = key(pages) { rememberPagerState(pages.pageOf(here) + lead) { count } }
    // The other size of the page may have been turned meanwhile.
    LaunchedEffect(following, pages) { if (following) pager.scrollToPage(pages.pageOf(here) + lead) }
    val playback by player.state.collectAsStateWithLifecycle()
    val track = playback?.takeIf { it.playing }?.track
    val heard = track?.let { said -> book.verses.indexOfFirst { it.surah == said.surah && it.number == said.ayah } }?.takeIf { it >= 0 }
    val said = heard?.takeIf { !track.isSpoken }?.let { recitedWord(book.verses[it]) }
    val spot = heard?.let { index -> said?.let { word -> book.running.startOf(index).let { it + word.first to it + word.second } } }
    val heardPage = heard?.let { pages.pageOf(spot?.first ?: book.running.startOf(it)) + lead }
    LaunchedEffect(heardPage, pages) { if (heardPage != null && heardPage != pager.currentPage) pager.animateScrollToPage(heardPage) }
    LaunchedEffect(following, pages) {
        if (following) snapshotFlow { pager.settledPage }.debounce(300).collect { settled ->
            when (val number = settled - lead) {
                -1 -> turning.previous?.go?.invoke()
                pages.pages.size -> turning.next?.go?.invoke()
                else -> onPage(pages.pages[number.coerceIn(pages.pages.indices)])
            }
        }
    }
    HorizontalPager(
        pager, modifier, verticalAlignment = Alignment.Top,
        // In a book in Arabic the next page is on the left.
        reverseLayout = LocalLayoutDirection.current == LayoutDirection.Ltr,
    ) { place ->
        val page = pages.pages.getOrNull(place - lead)
        if (page == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text((if (place < lead) turning.previous else turning.next)?.label.orEmpty(), color = book.paper.title, style = MaterialTheme.typography.headlineSmall)
            }
        } else {
            content(page, spot?.takeIf { it.first <= page.text.last && it.second > page.text.first }) { by ->
                val to = pager.currentPage + by
                if (to in 0 until count) scope.launch { pager.animateScrollToPage(to) }
            }
        }
    }
}

/** The next page lies to the left, as in every book in Arabic; so the left arrow leads to it, in every language. */
@Composable
private fun PageArrows(turn: (Int) -> Unit, color: Color, modifier: Modifier = Modifier.fillMaxWidth(), middle: @Composable RowScope.() -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            IconButton({ turn(1) }) { Icon(Glyphs.Back, stringResource(R.string.quran_next_page), tint = color) }
            middle()
            IconButton({ turn(-1) }) { Icon(Glyphs.Forward, stringResource(R.string.quran_previous_page), tint = color) }
        }
    }

@Composable
private fun BookPage(book: Book, pages: BookPages, page: PageLines, notes: PageNotes, spot: Pair<Int, Int>?) {
    val density = LocalDensity.current
    val words = remember(book, page) { book.running.text.substring(page.text.first, page.text.last + 1) }
    val said by rememberUpdatedState(spot)
    // With every recited word only the sheet with its mark is drawn again.
    Box(with(density) { Modifier.size(pages.form.width.toDp(), pages.form.height(page.end - page.first).toDp()) }.clipToBounds().semantics { text = AnnotatedString(words) }) {
        Canvas(Modifier.matchParentSize().graphicsLayer()) { drawGround(book.paper, pages.form, book.pen, page, notes) }
        Canvas(Modifier.matchParentSize().graphicsLayer()) { said?.let { drawSpot(book.paper, pages.form, pages.blocks, page, it) } }
        Canvas(Modifier.matchParentSize().graphicsLayer()) { drawWriting(book.paper, pages.form, book.pen, pages.blocks, page, book.running, book.pauses, notes) }
    }
}

/** How many rukus are finished with the last verse that ends on [page]. */
@Composable
private fun rukusOn(book: Book, page: PageLines): String? {
    val quran = book.quran ?: return null
    val end = book.running.ends.lastOrNull { it.ring in page.text }?.ring ?: page.text.first
    val ayah = book.verses[book.running.verseAt(end)]
    val done = end in page.text && end > page.text.first
    // A verse longer than the page is not finished yet.
    return rukusPassed(AyahRef(ayah.surah, if (done) ayah.number else ayah.number - 1), book.para, quran)
}

/** What stands around a page, and the phrases of its margin. */
@Composable
private fun pageNotes(book: Book, pages: BookPages, page: PageLines): Pair<PageNotes, List<SameWords>> {
    val library = LocalContext.current.container.library
    val running = book.running
    val first = running.verseAt(page.text.first)
    val last = running.verseAt(page.text.last)
    val same by produceState(emptyList<SameWords>(), book.running, page) {
        val from = book.verses[first]
        val to = book.verses[last]
        value = library.sameWords(AyahRef(from.surah, from.number), AyahRef(to.surah, to.number))
            .filter { wordPlace(book, it) in page.text }.take(4).sortedBy { wordPlace(book, it) }
    }
    val notes = remember(book, pages, page, same) {
        fun lineOf(place: Int) = pages.lineOf(place) - page.first
        val top = book.verses[running.firstOn(page.text)]
        val para = book.para ?: Mushaf.paraOf(AyahRef(top.surah, top.number))
        val paraName = book.quran?.let { Mushaf.paraName(para, it) }.orEmpty()
        PageNotes(
            para = titleOf(paraName, para), page = easternDigits("${pages.pages.indexOf(page) + 1}"),
            surah = titleOf(Surahs.of(top.surah).arabic, top.surah), manzil = titleOf("منزل", Mushaf.manzilOf(top.surah)),
            rukus = running.ends.filter { it.ring in page.text }.mapNotNull { end ->
                val ayah = book.verses[running.verseAt(end.ring)].takeIf(Mushaf::endsRuku) ?: return@mapNotNull null
                val surah = book.quran?.get(ayah.surah) ?: return@mapNotNull null
                Margin(lineOf(end.ring), "ع", easternDigits("${Mushaf.rukuOf(ayah.number, surah)}"))
            },
            same = same.mapIndexed { index, it -> Margin(lineOf(wordPlace(book, it)), easternDigits("${index + 1}")) }.distinctBy { it.line },
            headings = running.headings.filter { it.from in page.text }.map { heading ->
                val surah = book.quran?.get(heading.surah).orEmpty()
                Triple(lineOf(heading.from), titleOf("آيات", surah.size), titleOf("رکوع", surah.count(Mushaf::endsRuku)))
            },
        )
    }
    return notes to same
}

/** Where the phrase begins in the running text. */
private fun wordPlace(book: Book, same: SameWords): Int {
    val index = book.verses.indexOfFirst { it.surah == same.place.surah && it.number == same.place.ayah }
    if (index < 0) return -1
    val shown = book.verses[index].shown
    var place = shown.indexOf('\n') + 1
    repeat(same.from) { place = shown.indexOf(' ', place) + 1 }
    return book.running.startOf(index) + place
}

@Composable
private fun placeLabel(book: Book, place: AyahRef): String = stringResource(
    R.string.same_words_place, surahName(place.surah), book.quran?.get(place.surah)?.let { Mushaf.rukuOf(place.ayah, it) } ?: 1,
)

/** The notes of the margin in full; a tap shows the other verse. */
@Composable
private fun SameWordsCard(book: Book, phrases: List<SameWords>) = HamrahCard(padding = 12.dp) {
    var shown by remember(phrases) { mutableStateOf<AyahRef?>(null) }
    Text(stringResource(R.string.same_words), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    phrases.forEachIndexed { index, same ->
        val words = book.verses.first { it.surah == same.place.surah && it.number == same.place.ayah }.shown.substringAfter('\n').split(" ")
        QuranText(
            AnnotatedString(easternDigits("${index + 1}") + "  " + words.subList(same.from, same.to + 1).joinToString(" ")), UNREAD,
            style = ArabicStyle.copy(fontSize = 21.sp, lineHeight = 40.sp),
        )
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            same.elsewhere.forEach { place ->
                FilterChip(shown == place, { shown = place.takeIf { shown != place } }, { Text(placeLabel(book, place) + " · " + ltr("$place")) })
            }
        }
        shown?.takeIf { it in same.elsewhere }?.let { place ->
            book.quran?.get(place.surah)?.getOrNull(place.ayah - 1)?.let { ayah ->
                VerseText(ayah)
                TranslationText(ayah)
            }
        }
    }
}
