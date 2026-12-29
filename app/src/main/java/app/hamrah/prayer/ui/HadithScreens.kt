// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.runtime.derivedStateOf
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.audio.Spoken
import app.hamrah.prayer.audio.Voice
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Hadith
import app.hamrah.prayer.data.HadithBook
import app.hamrah.prayer.data.HadithCollection
import app.hamrah.prayer.data.HadithCounts
import app.hamrah.prayer.data.HadithFilter
import app.hamrah.prayer.data.HadithHit
import app.hamrah.prayer.data.HadithIndex
import app.hamrah.prayer.data.HadithMark
import app.hamrah.prayer.data.HadithVerdict
import app.hamrah.prayer.data.TextLanguage
import app.hamrah.prayer.data.easternDigits
import java.time.LocalDate
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

internal fun collectionLabel(collection: HadithCollection) = when (collection) {
    HadithCollection.ENC -> R.string.hc_enc
    HadithCollection.BUKHARI -> R.string.hc_bukhari
    HadithCollection.MUSLIM -> R.string.hc_muslim
    HadithCollection.ABU_DAWUD -> R.string.hc_abudawud
    HadithCollection.TIRMIDHI -> R.string.hc_tirmidhi
    HadithCollection.NASAI -> R.string.hc_nasai
    HadithCollection.IBN_MAJAH -> R.string.hc_ibnmajah
}

@Composable
fun DailyHadithCard(date: LocalDate) {
    val container = LocalContext.current.container
    val hadith by produceState<HadithHit?>(null, date) {
        value = container.library.hadithOf(date).let { (book, text) -> container.hadiths.find(HadithMark(HadithCollection.ENC, book.id, text.n)) }
    }
    InfoCard(R.string.hadith_of_the_day, R.drawable.art_hadith) { HadithText(hadith ?: return@InfoCard) }
}

/** [target] is "bukhari:8:349": the collection, the section and the number. */
@Composable
fun HadithScreen(today: LocalDate, target: String? = null) {
    val container = LocalContext.current.container
    val first = remember(target) { target?.let(HadithMark::parse) }
    // The way to where one is: "muslim" shows its sections, "muslim:1" one of them, "muslim:1:201" a hadith in it.
    var way by rememberSaveable(target) { mutableStateOf(first?.toString().orEmpty()) }
    BackHandler(enabled = way.isNotEmpty() && way != first?.toString()) { way = way.substringBeforeLast(">", "") }
    val go: (String) -> Unit = { way = if (way.isEmpty()) it else "$way>$it" }
    val open = way.substringAfterLast(">")
    val parts = open.split(":")
    val collection = HadithCollection.of(parts.firstOrNull())
    val index by produceState<HadithIndex?>(null, collection) { value = collection?.let { container.hadiths.index(it) } }
    val book = index?.books?.firstOrNull { it.id == parts.getOrNull(1)?.toIntOrNull() }
    // What is chosen for the whole book holds in its sections as well.
    var verdict by rememberSaveable(collection) { mutableStateOf<HadithVerdict?>(null) }
    // Coming back finds the search, its results and the place in the list as they were.
    rememberSaveableStateHolder().SaveableStateProvider(way) {
        when {
            collection == null -> Shelves(today, go)
            index == null -> Text(stringResource(R.string.loading), Modifier.padding(24.dp))
            book != null -> HadithReader(collection, book, parts.getOrNull(2), verdict)
            else -> Sections(collection, index?.books.orEmpty(), verdict, { verdict = it }) { go("${collection.id}:$it") }
        }
    }
}

/** The search over all books, the place where one stopped, and the six books. */
@Composable
private fun Shelves(today: LocalDate, onOpen: (String) -> Unit) {
    val container = LocalContext.current.container
    val focus = LocalFocusManager.current
    val place by container.settings.hadithPlace.collectAsStateWithLifecycle(null)
    val marks by container.settings.hadithMarks.collectAsStateWithLifecycle(emptySet())
    var query by rememberSaveable { mutableStateOf("") }
    var within by rememberSaveable { mutableStateOf<HadithCollection?>(null) }
    var language by rememberSaveable { mutableStateOf<TextLanguage?>(null) }
    var grade by rememberSaveable { mutableStateOf<HadithVerdict?>(null) }
    // One choice stands for both that are accepted.
    val filter = HadithFilter(setOfNotNull(within), language, if (grade == HadithVerdict.SAHIH) setOf(HadithVerdict.SAHIH, HadithVerdict.HASAN) else setOfNotNull(grade))
    val found by produceState<List<HadithHit>?>(null, query, filter) {
        value = null
        if (query.isBlank()) return@produceState
        delay(350)
        container.hadiths.search(query, filter, 60).collect { value = it }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "search") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    query, { query = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
                    placeholder = { Text(stringResource(R.string.hd_search), maxLines = 1) }, leadingIcon = { Icon(Glyphs.Search, null) },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                )
                if (query.isNotBlank()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HadithCollection.entries.forEach { item ->
                            FilterChip(within == item, { within = item.takeIf { within != item } }, { Text(stringResource(collectionLabel(item))) })
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(TextLanguage.ARABIC to R.string.language_arabic, TextLanguage.URDU to R.string.language_urdu, TextLanguage.ENGLISH to R.string.language_english).forEach { (item, label) ->
                            FilterChip(language == item, { language = item.takeIf { language != item } }, { Text(stringResource(label)) })
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(HadithVerdict.SAHIH, HadithVerdict.WEAK, HadithVerdict.FABRICATED, HadithVerdict.DISPUTED).forEach { item ->
                            FilterChip(grade == item, { grade = item.takeIf { grade != item } }, {
                                Text(stringResource(if (item == HadithVerdict.SAHIH) R.string.hd_sound_only else verdictLabel(item)))
                            })
                        }
                    }
                }
            }
        }
        if (query.isNotBlank()) {
            val hits = found
            items(hits.orEmpty(), key = { "f${it.mark}" }) { hit -> HamrahCard(onClick = { onOpen(hit.mark.toString()) }) { HadithText(hit) } }
            item { Text(stringResource(if (hits == null) R.string.searching else if (hits.isEmpty()) R.string.hd_none else R.string.search_scholar), style = MaterialTheme.typography.bodySmall) }
            return@LazyColumn
        }
        place?.let { last ->
            item(key = "place") {
                HamrahCard(onClick = { onOpen(last.toString()) }, padding = 12.dp) {
                    Text(stringResource(R.string.hd_continue, stringResource(collectionLabel(last.collection)) + " " + ltr(last.n)), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        item(key = "daily") { DailyHadithCard(today) }
        if (marks.isNotEmpty()) {
            item { Text(stringResource(R.string.bookmarks), style = MaterialTheme.typography.titleSmall) }
            items(marks.sortedWith(compareBy({ it.collection }, { it.n.toDoubleOrNull() })), key = { "m$it" }) { mark ->
                TextButton(onClick = { onOpen(mark.toString()) }) { Text(stringResource(collectionLabel(mark.collection)) + " " + ltr(mark.n)) }
            }
        }
        items(HadithCollection.entries, key = { it.id }) { collection -> CollectionCard(collection) { onOpen(collection.id) } }
        item { Text(stringResource(R.string.hadith_source), style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun CollectionCard(collection: HadithCollection, onOpen: () -> Unit) {
    val hadiths = LocalContext.current.container.hadiths
    val counts by produceState<HadithCounts?>(null, collection) { value = hadiths.index(collection).counts }
    HamrahCard(onClick = onOpen, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StarNumber(if (collection == HadithCollection.ENC) "★" else "${collection.ordinal}")
            Text(stringResource(collectionLabel(collection)), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Text("${counts?.all ?: ""}", color = MaterialTheme.colorScheme.secondary)
        }
        counts?.let { Text(if (it.english + it.urdu == 0) stringResource(R.string.hd_arabic_only) else stringResource(R.string.hd_counts, it.arabic, it.english, it.urdu), style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun Sections(collection: HadithCollection, books: List<HadithBook>, verdict: HadithVerdict?, onVerdict: (HadithVerdict?) -> Unit, onOpen: (Int) -> Unit) {
    val counts = remember(books) { HadithVerdict.entries.map { one -> books.sumOf { it.grades.getOrElse(one.ordinal) { 0 } } } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text(stringResource(collectionLabel(collection)), style = MaterialTheme.typography.headlineSmall) }
        item(key = "grades") { if (hasGrades(collection)) VerdictLine(counts, verdict, onVerdict) else Text(stringResource(R.string.hd_book_sahih), style = MaterialTheme.typography.bodySmall) }
        // What belongs to no section stands at the end.
        items(books.filter { verdict == null || it.grades[verdict.ordinal] > 0 }.sortedBy { it.id == 0 && isRest(collection, it) }, key = { it.id }) { item ->
            HamrahCard(onClick = { onOpen(item.id) }, padding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StarNumber(if (isRest(collection, item)) "+" else if (collection == HadithCollection.ENC) "${books.indexOf(item) + 1}" else "${item.id}")
                    Text(bookName(collection, item), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text("${verdict?.let { item.grades[it.ordinal] } ?: item.count}", color = MaterialTheme.colorScheme.secondary)
                }
            }
        }
        item {
            Text(stringResource(if (collection == HadithCollection.ENC) R.string.hd_enc_source else R.string.hd_edition), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun HadithReader(collection: HadithCollection, book: HadithBook, number: String?, verdict: HadithVerdict?) {
    val container = LocalContext.current.container
    val all by produceState(emptyList<Hadith>(), collection, book.id) { value = container.hadiths.section(collection, book.id) }
    // Who comes for one hadith finds it, whatever was chosen before.
    var only by rememberSaveable { mutableStateOf(verdict.takeIf { number == null }) }
    val hadiths = remember(all, only) { only?.let { one -> all.filter { it.verdict == one } } ?: all }
    val list = rememberReadyListState()
    var shown by rememberSaveable { mutableStateOf(number == null) }
    LaunchedEffect(hadiths) {
        val index = hadiths.indexOfFirst { it.n == number }
        if (shown || index < 0) return@LaunchedEffect
        shown = true // Coming back keeps the place.
        list.scrollToItem(index + 1)
    }
    LaunchedEffect(hadiths) {
        if (hadiths.isEmpty()) return@LaunchedEffect
        snapshotFlow { list.firstVisibleItemIndex }.debounce(800).collect { index ->
            if (shown) container.settings.setHadithPlace(HadithMark(collection, book.id, hadiths[(index - 1).coerceIn(hadiths.indices)].n))
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = pagePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (hasGrades(collection)) VerdictLine(book.grades, only) {
                    only = it
                    shown = true
                }
                Text(stringResource(R.string.hd_parts), style = MaterialTheme.typography.bodySmall)
            }
        }
        items(hadiths, key = { it.n }) { hadith -> HamrahCard { HadithText(HadithHit(collection, book, hadith)) } }
    }
}

/** The source leaves out the space after the narrator's name. */
private val NARRATOR = Regex("^(Narrated[^:]{1,100}):(?=\\S)")

private val SENTENCE_END = Regex("[.؟!]+[»\"”)\\]﴾]*\\s+")

/** The Arabic cut at the full stops and question marks of its own edition; the space after them is left out. */
internal fun sentencesOf(text: String): List<IntRange> = buildList {
    var from = 0
    for (end in SENTENCE_END.findAll(text)) {
        val last = end.range.first + end.value.trimEnd().length - 1
        // A lone sign is no sentence.
        if (text.substring(from, last + 1).count(Char::isLetter) < 3) continue
        add(from..last)
        from = end.range.last + 1
    }
    if (from <= text.lastIndex) {
        val rest = text.substring(from).trimEnd()
        if (rest.any(Char::isLetter)) add(from..from + rest.lastIndex) else if (isNotEmpty()) add(removeAt(lastIndex).first..from + rest.lastIndex)
    }
}

/** The number 0 is an introduction in some books and the rest in others. */
private fun isRest(collection: HadithCollection, book: HadithBook) = book.id == 0 && (collection == HadithCollection.BUKHARI || book.name.isBlank())

@Composable
internal fun bookName(collection: HadithCollection, book: HadithBook): String {
    val language = textLanguage()
    return when {
        isRest(collection, book) -> stringResource(R.string.bukhari_other)
        language == TextLanguage.ENGLISH -> book.name
        collection == HadithCollection.BUKHARI -> stringArrayResource(R.array.bukhari_books).getOrElse(book.id - 1) { book.name }
        else -> LocalContext.current.container.hadiths.nameOf(collection, book.id, language) ?: book.name
    }
}

/** The Arabic with its number in a ring at the end, as at the end of a verse; quoted verses keep their own signs and numbers. */
@Composable
private fun ArabicHadith(hadith: Hadith) {
    val library = LocalContext.current.container.library
    val arabic by produceState(hadith.ar, hadith) { value = library.arabicOf(hadith) }
    val text = foundIn(arabic)
    val spot = spotIn(arabic)
    val color = MaterialTheme.colorScheme.primary
    val number = easternDigits(hadith.n)
    val parts = remember(arabic) { sentencesOf(arabic) }
    // Where each part begins in the text with the rings, as the voice only knows the one without them.
    val starts = remember(parts) { IntArray(parts.size) }
    val ringed = remember(text, number, parts) {
        buildAnnotatedString {
            if (parts.size < 2) append(text)
            else parts.forEachIndexed { index, part ->
                starts[index] = length
                append(text.subSequence(part.first, part.last + 1))
                // The last part ends with the number of the hadith.
                if (index == parts.lastIndex) return@forEachIndexed
                append("\u2009\u2060")
                appendInlineContent("part${index + 1}", easternDigits("${index + 1}"))
                append(" ")
            }
            append("\u2009\u2060")
            appendInlineContent("number", number)
        }
    }
    val said = remember(spot, parts) {
        derivedStateOf {
            val (from, to) = spot.value ?: return@derivedStateOf null
            if (parts.size < 2) return@derivedStateOf from to to
            fun placed(at: Int): Int = parts.indexOfLast { it.first <= at }.coerceAtLeast(0).let { starts[it] + (at - parts[it].first).coerceIn(0, parts[it].last - parts[it].first) }
            placed(from) to placed(to - 1) + 1
        }
    }
    val pen = rememberInkPen()
    fun circle(size: Float, draw: DrawScope.() -> Unit) =
        InlineTextContent(Placeholder(size.em, size.em, PlaceholderVerticalAlign.Center)) { Canvas(Modifier.fillMaxSize()) { draw() } }
    val content = buildMap {
        // The ring of the font holds three digits; these numbers have up to six. The ink itself is centred.
        put("number", circle(1.9f) {
            with(pen) {
                write("\u06DD", center, size.width, size.height, color)
                write(number, center, size.width * 0.56f, size.height * 0.26f, color)
            }
        })
        for (index in 1 until parts.size) put("part$index", circle(0.95f) {
            drawCircle(color.copy(alpha = 0.7f), size.minDimension * 0.46f, style = Stroke(size.minDimension * 0.05f))
            with(pen) { write(easternDigits("$index"), center, size.width * 0.5f, size.height * 0.4f, color) }
        })
    }
    QuranText(ringed, said, style = SayingStyle, inlineContent = content)
}

/** The two Sahih books carry no grades of single hadiths. */
private fun hasGrades(collection: HadithCollection) = collection != HadithCollection.BUKHARI && collection != HadithCollection.MUSLIM

private fun verdictLabel(verdict: HadithVerdict) = when (verdict) {
    HadithVerdict.SAHIH -> R.string.hd_sahih
    HadithVerdict.HASAN -> R.string.hd_hasan
    HadithVerdict.WEAK -> R.string.hd_weak
    HadithVerdict.FABRICATED -> R.string.hd_fabricated
    HadithVerdict.DISPUTED -> R.string.hd_disputed
    HadithVerdict.NONE -> R.string.hd_ungraded
}

private fun verdictNote(verdict: HadithVerdict) = when (verdict) {
    HadithVerdict.SAHIH -> R.string.hd_sahih_note
    HadithVerdict.HASAN -> R.string.hd_hasan_note
    HadithVerdict.WEAK -> R.string.hd_weak_note
    HadithVerdict.FABRICATED -> R.string.hd_fabricated_note
    HadithVerdict.DISPUTED -> R.string.hd_disputed_note
    HadithVerdict.NONE -> R.string.hd_ungraded_note
}

/** Which grades there are and how many of each; only those that occur. */
@Composable
private fun VerdictLine(counts: List<Int>, chosen: HadithVerdict?, onChoose: (HadithVerdict?) -> Unit) {
    val there = HadithVerdict.entries.filter { counts.getOrElse(it.ordinal) { 0 } > 0 }
    if (there.size < 2) return
    val choices = listOf(null) + there
    OneLine(choices.indexOf(chosen).coerceAtLeast(0), count = choices.size) { index ->
        val item = choices[index]
        FilterChip(chosen == item, { onChoose(item) }, {
            Text(
                stringResource(
                    R.string.hd_verdict_count, stringResource(item?.let(::verdictLabel) ?: R.string.hd_verdict_all), item?.let { counts[it.ordinal] } ?: counts.sum(),
                ),
                maxLines = 1,
            )
        })
    }
}

/** The grade at a glance, always in words and not only by colour; a tap tells who says what. */
@Composable
private fun VerdictBadge(hit: HadithHit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val verdict = hit.hadith.verdict
    val color = when (verdict) {
        HadithVerdict.SAHIH, HadithVerdict.HASAN -> MaterialTheme.colorScheme.primary
        HadithVerdict.WEAK, HadithVerdict.FABRICATED -> MaterialTheme.colorScheme.error
        HadithVerdict.DISPUTED -> MaterialTheme.colorScheme.secondary
        HadithVerdict.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface({ open = true }, shape = CircleShape, color = color.copy(alpha = 0.13f), contentColor = color, border = BorderStroke(1.dp, color.copy(alpha = 0.5f))) {
        Text(stringResource(verdictLabel(verdict)), Modifier.padding(horizontal = 14.dp, vertical = 5.dp), style = MaterialTheme.typography.titleSmall)
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.hd_verdict_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(verdictLabel(verdict)), style = MaterialTheme.typography.titleLarge, color = color)
                Text(stringResource(verdictNote(verdict)))
                if (verdict == HadithVerdict.SAHIH && !hasGrades(hit.collection)) Text(stringResource(R.string.hd_book_sahih))
                hit.hadith.grades.forEach { grade -> InfoRow(ltr(grade.substringAfter(" · ")), ltr(grade.substringBefore(" · "))) }
                Text(stringResource(R.string.hd_verdict_note), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton({ open = false }) { Text(stringResource(android.R.string.ok)) } },
    )
}

/** Where the hadith is found, what it means and what is learned from it, in the words of HadeethEnc; closed at first. */
@Composable
private fun Explained(hadith: Hadith, language: TextLanguage) {
    var open by rememberSaveable(hadith.n) { mutableStateOf(false) }
    val place = hadith.place(language)
    val roman = rememberUrduRoman()
    fun read(text: String) = roman?.toRoman(text) ?: text
    val about = hadith.about.getOrNull(place).orEmpty()
    val points = hadith.points.getOrNull(place).orEmpty()
    hadith.from.getOrNull(place)?.takeIf(String::isNotEmpty)?.let(::read)?.let { Text(it, style = MaterialTheme.typography.bodySmall.of(it)) }
    if (about.isEmpty() && points.isEmpty()) return
    TextButton({ open = !open }) { Text(stringResource(if (open) R.string.hd_explained_hide else R.string.hd_explained)) }
    if (!open) return
    val style = when (language) {
        TextLanguage.ENGLISH -> MaterialTheme.typography.bodyLarge
        TextLanguage.URDU -> UrduStyle
        TextLanguage.ROMAN -> if (roman == null) UrduStyle else MaterialTheme.typography.bodyLarge
        TextLanguage.ARABIC -> ArabicTextStyle
    }
    about.split("\n").filter(String::isNotBlank).forEach { HeardText(read(it), Modifier.fillMaxWidth(), style = style) }
    if (points.isNotEmpty()) {
        Text(stringResource(R.string.hd_learned), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        points.forEach { Text("• " + read(it), Modifier.fillMaxWidth(), style = style) }
    }
    Text(ltr("HadeethEnc.com"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun HadithText(hit: HadithHit) {
    val (collection, book, hadith) = hit
    val container = LocalContext.current.container
    val marks by container.settings.hadithMarks.collectAsStateWithLifecycle(emptySet())
    val language = textLanguage()
    val roman = rememberUrduRoman()
    val urdu = remember(hadith, roman) { roman?.toRoman(hadith.ur) ?: hadith.ur }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        VerdictBadge(hit)
        hadith.by?.let { by ->
            // A name that is known only in English keeps its own direction.
            Text(stringResource(R.string.hd_narrator, by.name(language).let { if (it == by.names[0]) ltr(it) else it }), style = MaterialTheme.typography.titleSmall)
        }
    }
    if (hadith.ar.isNotEmpty()) ArabicHadith(hadith)
    // A text that is missing is named as missing; what stands in for it is never passed off as it.
    val missing = when (language) {
        TextLanguage.ENGLISH -> R.string.no_english_text.takeIf { hadith.en.isEmpty() }
        TextLanguage.URDU -> R.string.no_urdu_text.takeIf { hadith.ur.isEmpty() }
        TextLanguage.ROMAN -> if (hadith.ur.isEmpty()) R.string.no_urdu_text else R.string.no_roman_text
        TextLanguage.ARABIC -> R.string.no_arabic_text.takeIf { hadith.ar.isEmpty() }
    }
    // The six books are there in Arabic only; that is said once above them and not at every hadith.
    missing?.takeIf { collection == HadithCollection.ENC || hadith.ar.isEmpty() }?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
    val shown = when (language) {
        TextLanguage.ENGLISH -> Spoken(hadith.en, Voice.ENGLISH)
        TextLanguage.URDU, TextLanguage.ROMAN -> Spoken(hadith.ur, Voice.URDU, urdu)
        TextLanguage.ARABIC -> Spoken(hadith.ar, Voice.ARABIC)
    }
    when {
        shown.text.isEmpty() || shown.voice == Voice.ARABIC -> Unit
        shown.voice == Voice.URDU -> HeardText(urdu, Modifier.fillMaxWidth(), style = if (roman == null) UrduStyle else MaterialTheme.typography.bodyLarge)
        else -> HeardText(hadith.en.replace(NARRATOR, "$1: "))
    }
    if (hadith.about.isNotEmpty() || hadith.points.isNotEmpty()) Explained(hadith, language)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(collectionLabel(collection)) + " " + ltr(hadith.n) + " · " + bookName(collection, book),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
            )
            hadith.ref?.let { Text(stringResource(R.string.hd_arabic_number, ltr(it)), style = MaterialTheme.typography.labelSmall) }
        }
        ListenButton("hadith-${hit.mark}") {
            listOf(
                when {
                    shown.text.isEmpty() -> Spoken(hadith.ar, Voice.ARABIC)
                    shown.voice == Voice.ENGLISH -> Spoken(hadith.en.replace(NARRATOR, "$1: "), Voice.ENGLISH)
                    else -> shown
                },
            )
        }
        val open = LocalOpen.current
        IconButton({ open(Page.SHARE, "hadith:${hit.mark}") }) { Icon(Glyphs.Share, stringResource(R.string.share), tint = MaterialTheme.colorScheme.outline) }
        val marked = hit.mark in marks
        IconButton({ container.scope.launch { container.settings.setHadithMark(hit.mark, !marked) } }) {
            Icon(
                Glyphs.Bookmark, stringResource(if (marked) R.string.remove_bookmark else R.string.bookmark),
                tint = if (marked) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
            )
        }
    }
}
