// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.assistant.Found
import app.hamrah.prayer.audio.Spoken
import app.hamrah.prayer.audio.Voice
import app.hamrah.prayer.container
import app.hamrah.prayer.data.ContentHit
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Section
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.TextSearch
import kotlinx.coroutines.delay

private const val FEW = 4

/** Where a chapter of the reading matter is shown. */
internal fun pageOf(section: Section): Page = when (section) {
    Section.KALIMAS -> Page.KALIMAS
    Section.BASICS -> Page.LEARN
    Section.NAMAZ -> Page.NAMAZ
    Section.DUAS -> Page.DUAS
    Section.ROZA -> Page.ROZA
    Section.ZAKAT -> Page.ZAKAT
    Section.HAJJ -> Page.HAJJ
    Section.NAMES_ALLAH -> Page.NAMES_ALLAH
    Section.NAMES_PROPHET -> Page.NAMES_PROPHET
    Section.HISTORY -> Page.HISTORY
    Section.MASAIL_WOMEN -> Page.MASAIL_WOMEN
    Section.MASAIL_MEN -> Page.MASAIL_MEN
    Section.NIKAH -> Page.NIKAH
    Section.CLEAN -> Page.CLEAN
    Section.HUQUQ -> Page.HUQUQ
    Section.NEWBORN -> Page.NEWBORN
    Section.DAYS -> Page.CALENDAR
}

/** A field that looks like a search but opens the page. */
@Composable
fun SearchPill(modifier: Modifier = Modifier, onClick: () -> Unit) = Row(
    modifier.pressable(CircleShape, onClick = onClick).glass(CircleShape).padding(horizontal = 18.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Icon(Glyphs.Search, null, tint = MaterialTheme.colorScheme.secondary)
    Text(stringResource(R.string.search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
}

/** The groups of the results, for the chips above them. */
private enum class Kind(@StringRes val label: Int, val count: (SearchResults) -> Int) {
    PAGES(R.string.found_places, { it.pages.size }), RECORDS(R.string.found_records, { it.records.size }), TOPICS(R.string.search_topics, { it.topics.size }),
    QURAN(R.string.quran_title, { it.verses.size }), HADITH(R.string.hadith_title, { it.hadiths.size }),
}

/**
 * One text, two ways: through the app, which happens on the phone while typing, or to Rafiq, which
 * takes a tap of its own. [first] is a text brought along from the chat.
 */
@Composable
internal fun SearchScreen(owner: Person, settings: Settings, first: String?, onOpen: (Page, String?) -> Unit) {
    val container = LocalContext.current.container
    val resources = LocalResources.current
    val language = textLanguage()
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf(first.orEmpty()) }
    var kind by rememberSaveable { mutableStateOf<Kind?>(null) }
    val search = remember(owner, settings, resources, language) { AppSearch(container, owner, settings, resources, language) }
    // A search key does not wait for a pause in typing.
    var now by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf<SearchResults?>(null) }
    var recent by remember { mutableStateOf(container.assistant.searches) }
    val suggestions by produceState(emptyList<String>(), query, search) { value = search.suggest(query) }
    fun type(text: String) {
        query = text.take(800)
        kind = null
    }
    /** Only what was really used is worth finding again. */
    fun keep() {
        val text = query.trim().replace("\n", " ")
        if (text.length < 2) return
        container.assistant.searches = listOf(text) + container.assistant.searches.filter { !it.equals(text, ignoreCase = true) }
        recent = container.assistant.searches
    }

    LaunchedEffect(query, now, search) {
        if (query.isBlank()) {
            shown = null
            return@LaunchedEffect
        }
        if (now == 0) delay(300)
        now = 0
        search.search(query).collect { shown = it }
    }

    // Whoever opens the search wants to type; whoever comes back to results wants to read them.
    LaunchedEffect(Unit) { if (query.isEmpty()) field.requestFocus() }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    query, ::type, Modifier.weight(1f).focusRequester(field), singleLine = true, shape = CircleShape,
                    placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1) },
                    leadingIcon = { Icon(Glyphs.Search, null) },
                    trailingIcon = if (query.isEmpty()) null else {
                        { IconButton({ type(""); field.requestFocus() }) { Icon(Glyphs.Close, stringResource(R.string.search_clear), Modifier.size(20.dp)) } }
                    },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { now++; keep(); focus.clearFocus() }),
                )
                VoiceButton { type(it) }
            }
            if (query.isNotBlank()) {
                if (suggestions.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    suggestions.forEach { SuggestionChip({ type(it) }, { Text(it, maxLines = 1) }) }
                }
                val results = shown
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AssistChip({ keep(); onOpen(Page.ASSISTANT, query.replace("|", " ").trim()) }, { Text(stringResource(R.string.ask_hani)) }, leadingIcon = { Art(R.drawable.rafiq, 20.dp) })
                    if (results != null && !results.isEmpty) {
                        FilterChip(kind == null, { kind = null }, { Text(stringResource(R.string.search_all)) })
                        Kind.entries.filter { it.count(results) > 0 }.forEach { item ->
                            FilterChip(kind == item, { kind = item.takeIf { it != kind } }, { Text(stringResource(item.label) + " " + item.count(results)) })
                        }
                    }
                }
                if (results?.done == false) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        val open: (Page, String?) -> Unit = { page, target -> keep(); onOpen(page, target) }
        if (query.isBlank()) SearchStart(recent, ::type) {
            container.assistant.searches = emptyList()
            recent = emptyList()
        } else shown?.let { results ->
            val sought = remember(query, results.instead) { TextSearch.words(results.instead ?: query) }
            CompositionLocalProvider(LocalSought provides sought) { Results(results, kind.takeIf { it != null && it.count(results) > 0 }, open) }
        }
    }
}

/** Before anything is typed: what was searched for lately, and what can be asked. */
@Composable
private fun SearchStart(recent: List<String>, onPick: (String) -> Unit, onForget: () -> Unit) =
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (recent.isNotEmpty()) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.search_recent), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton(onForget) { Text(stringResource(R.string.search_forget)) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { recent.forEach { SuggestionChip({ onPick(it) }, { Text(it, maxLines = 1) }) } }
        }
        item {
            Text(stringResource(R.string.search_try), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                stringArrayResource(R.array.search_examples).forEach { example -> SuggestionChip({ onPick(example) }, { Text(example) }) }
            }
        }
        item { Text(stringResource(R.string.search_note), style = MaterialTheme.typography.bodySmall) }
    }

/** All groups with the best of each, or everything of [only] one. */
@Composable
private fun Results(results: SearchResults, only: Kind?, onOpen: (Page, String?) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        results.instead?.let { item { Text(stringResource(R.string.search_instead, it), color = MaterialTheme.colorScheme.secondary) } }
        group(Kind.PAGES, only, results.pages) { page ->
            HamrahCard(onClick = { onOpen(page, null) }, padding = 10.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Art(page.art, 44.dp)
                    HeardText(stringResource(page.title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        group(Kind.RECORDS, only, results.records) { record -> FoundRow(record, onOpen) }
        group(Kind.TOPICS, only, results.topics) { hit -> TopicHit(hit) { onOpen(pageOf(hit.section), topicTarget(hit)) } }
        group(Kind.QURAN, only, results.verses) { ayah ->
            HamrahCard(onClick = { onOpen(Page.QURAN, "${ayah.surah}:${ayah.number}") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(ayahLabel(ayah.surah, ayah.number), Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                    ListenTranslation(ayah)
                }
                VerseText(ayah)
                TranslationText(ayah)
            }
        }
        group(Kind.HADITH, only, results.hadiths) { hit ->
            HamrahCard(onClick = { onOpen(Page.HADITH, "${hit.mark}") }) { HadithText(hit) }
        }
        item {
            Text(
                stringResource(if (!results.done) R.string.searching else if (results.isEmpty) R.string.search_nothing else R.string.search_scholar),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** One result in a line or two; the same on the search page and in the chat. */
@Composable
internal fun FoundRow(found: Found, onOpen: (Page, String?) -> Unit) {
    val page = Page.entries.firstOrNull { it.name == found.link.substringBefore("|") } ?: return
    val shape = MaterialTheme.shapes.medium
    Row(
        Modifier.fillMaxWidth().pressable(shape) { onOpen(page, found.link.substringAfter("|", "").ifEmpty { null }) }.glass(shape).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Art(page.art, 34.dp)
        Column(Modifier.weight(1f)) {
            HeardText(found.title, style = MaterialTheme.typography.titleSmall.of(found.title))
            if (found.text.isNotEmpty()) HeardText(found.text, style = MaterialTheme.typography.bodySmall.of(found.text), maxLines = 3)
            if (found.source.isNotEmpty()) {
                Text(found.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Glyphs.Forward, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The best few, and all of them on request; all at once when only this group is wanted. */
private fun <T> LazyListScope.group(kind: Kind, only: Kind?, hits: List<T>, card: @Composable (T) -> Unit) {
    if (hits.isEmpty() || (only != null && only != kind)) return
    if (only == kind) return items(hits.size) { card(hits[it]) }
    item(key = kind) {
        var all by rememberSaveable(hits.size) { mutableStateOf(false) }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(stringResource(kind.label))
            (if (all) hits else hits.take(FEW)).forEach { card(it) }
            if (!all && hits.size > FEW) {
                TextButton(onClick = { all = true }) { Text(stringResource(R.string.show_all, hits.size)) }
            }
        }
    }
}

@Composable
private fun TopicHit(hit: ContentHit, onClick: () -> Unit) {
    val language = textLanguage()
    HamrahCard(onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Art(pageOf(hit.section).art, 40.dp)
            HeardText(
                hit.topic.title(language), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall.of(language),
                color = MaterialTheme.colorScheme.secondary,
            )
            ListenButton("hit-${hit.topic.id}-${hit.point.hashCode()}") { hit.point.spoken(language) }
        }
        ArabicOf(hit.point)
        BodyText(hit.point.text(language), Modifier.fillMaxWidth())
        sourceOf(hit.point)?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}