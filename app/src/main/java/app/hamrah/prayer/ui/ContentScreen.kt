// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Point
import app.hamrah.prayer.data.Section
import app.hamrah.prayer.data.TextLanguage
import app.hamrah.prayer.data.Topic
import app.hamrah.prayer.data.quranPlaces
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.launch

/** Reading matter in the chosen language, in the script and size it needs. */
@Composable
internal fun BodyText(text: String, modifier: Modifier = Modifier, center: Boolean = false) = HeardText(
    text, modifier, textAlign = if (center) TextAlign.Center else TextAlign.Start,
    style = when (textLanguage()) {
        TextLanguage.URDU -> UrduStyle.copy(textAlign = TextAlign.Start)
        TextLanguage.ARABIC -> ArabicTextStyle
        TextLanguage.ENGLISH, TextLanguage.ROMAN -> MaterialTheme.typography.bodyLarge
    },
)

/** The Arabic of a point, verses taken from the Quran text of the app. */
@Composable
internal fun ArabicOf(point: Point, center: Boolean = false) {
    val library = LocalContext.current.container.library
    val arabic by produceState(point.arabic?.takeIf { quranPlaces(it) == null }, point) { value = library.arabicOf(point) }
    arabic?.let {
        QuranText(
            foundIn(it), spotIn(it), Modifier.padding(vertical = 4.dp),
            style = (if (quranPlaces(point.arabic.orEmpty()) == null) SayingStyle else ArabicStyle).let { style -> if (center) style.copy(textAlign = TextAlign.Center) else style },
        )
    }
}

/** What a verse or a saying is taken from. */
@Composable
internal fun sourceOf(point: Point): String? {
    val place = point.arabic?.let(::quranPlaces)
    val verse = place?.let { places ->
        ayahLabel(places.first().surah, places.first().ayah) + if (places.size > 1) ltr("–${places.last().ayah}") else ""
    }
    return listOfNotNull(verse, point.source).joinToString(" · ").ifEmpty { null }
}

/**
 * One chapter of the reading matter. Topics open under their title; [target] is the topic to show
 * at once, for instance from the search. Chapters of a single topic are lists of names.
 */
@Composable
fun ContentScreen(section: Section, target: String? = null, header: LazyListScope.() -> Unit = {}) = Chapter(section, target, header)

@Composable
private fun Chapter(section: Section, target: String?, header: LazyListScope.() -> Unit) {
    val container = LocalContext.current.container
    val topics by produceState(emptyList<Topic>(), section) {
        value = container.library.topics(section) +
            // The two creeds are learnt together with the Kalimas.
            if (section == Section.KALIMAS) container.library.topics(Section.BASICS).filter { it.id in CREEDS }.map(::creedAlone) else emptyList()
    }
    var open by rememberSaveable(section) { mutableStateOf(target) }
    val list = rememberReadyListState()
    val single = topics.singleOrNull()

    var shown by rememberSaveable { mutableStateOf(target == null) }
    LaunchedEffect(topics.isNotEmpty()) {
        val index = topics.indexOfFirst { it.id == target }
        if (shown || index < 0) return@LaunchedEffect
        shown = true // Coming back keeps the place.
        list.scrollToItem(index + if (section == Section.ZAKAT) 1 else 0)
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        contentPadding = pagePadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (single != null) {
            item { NamesHead(section, single) }
            itemsIndexed(single.entries) { index, point -> NameRow("${section.file}-$index", index + 1, point) }
        } else {
            header()
            itemsIndexed(topics, key = { _, topic -> topic.id }) { index, topic ->
                TopicCard(section, index + 1, topic, section == Section.KALIMAS || open == topic.id) {
                    open = topic.id.takeIf { it != open }
                }
            }
        }
        item {
            Text(
                stringResource(if (section == Section.KALIMAS) R.string.kalimas_source else R.string.learn_note),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private val CREEDS = listOf("beliefs", "mujmal")

/** Only the words of the creed under its own name; what they mean one by one stands in the basics. */
internal fun creedAlone(topic: Topic) = topic.copy(title = topic.title.map { it.substringAfter('(').substringBefore(')') }, points = topic.points.take(1), video = null, videoEn = null)

@Composable
private fun TopicCard(section: Section, number: Int, topic: Topic, open: Boolean, onClick: () -> Unit) {
    val language = textLanguage()
    HamrahCard(Modifier.animateContentSize(), onClick = onClick.takeIf { section != Section.KALIMAS }, padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StarNumber("$number")
            HeardText(topic.title(language), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium.of(language))
            if (open) {
                ListenButton("${section.file}-${topic.id}") {
                    listOf(spoken(topic.title, language)) + topic.entries.flatMap { it.spoken(language) }
                }
            }
        }
        if (open) TopicPoints(topic, section)
    }
}

/** All points of a topic and its video. */
@Composable
internal fun TopicPoints(topic: Topic, section: Section? = null) {
    val language = textLanguage()
    val points = topic.entries
    points.forEachIndexed { index, point ->
        Row(Modifier.padding(start = 6.dp, top = 6.dp, end = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (points.size > 1) {
                Text(
                    "${index + 1}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary,
                )
            }
            Column(Modifier.weight(1f)) {
                ArabicOf(point)
                BodyText(point.text(language), Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(sourceOf(point).orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    if (section == Section.DUAS && point.arabic != null) {
                        val go = LocalOpen.current
                        IconButton({ go(Page.SHARE, "topic:${section.name}:${topic.id}:$index") }) {
                            Icon(Glyphs.Share, stringResource(R.string.share), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        }
    }
    VideoLink(topic)
}

/** The checked video of a topic, if there is one, and a search on YouTube and on the web for every topic. */
@Composable
private fun VideoLink(topic: Topic) {
    val language = textLanguage()
    val context = LocalContext.current
    topic.video(language)?.let { CheckedVideo(topic, it) }
    // Only the title of the topic goes into the search.
    val subject = when (language) {
        TextLanguage.ENGLISH -> " Islam Hanafi"
        TextLanguage.URDU, TextLanguage.ROMAN -> " ahle sunnat"
        TextLanguage.ARABIC -> " الفقه الحنفي"
    }
    val words = Uri.encode(topic.title(language) + subject)
    FlowRow {
        TextButton(onClick = { context.tryStart(Intent(Intent.ACTION_VIEW, "https://www.youtube.com/results?search_query=$words".toUri())) }) {
            Icon(Glyphs.Video, null, Modifier.size(18.dp))
            Text(stringResource(R.string.search_youtube), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium)
        }
        TextButton(onClick = { context.tryStart(Intent(Intent.ACTION_VIEW, "https://www.google.com/search?q=$words".toUri())) }) {
            Icon(Glyphs.Globe, null, Modifier.size(18.dp))
            Text(stringResource(R.string.search_web), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Opens one video in YouTube or the browser. */
@Composable
private fun CheckedVideo(topic: Topic, id: String) {
    val language = textLanguage()
    val minutes = topic.videoMinutes?.takeIf { language != TextLanguage.ENGLISH }
    val context = LocalContext.current
    TextButton(onClick = { context.tryStart(Intent(Intent.ACTION_VIEW, "https://www.youtube.com/watch?v=$id".toUri())) }) {
        Icon(Glyphs.Video, null, Modifier.size(18.dp))
        val length = minutes?.let { " · " + stringResource(R.string.minutes_value, "$it") }.orEmpty()
        Text(stringResource(R.string.watch_video) + length, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun NamesHead(section: Section, topic: Topic) {
    val language = textLanguage()
    HamrahCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Art(if (section == Section.NAMES_ALLAH) R.drawable.art_allah else R.drawable.art_madinah, 86.dp)
            Text(topic.title(language), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge.of(language))
            ListenButton("${section.file}-all") { topic.entries.flatMap { it.spoken(language) } }
        }
        VideoLink(topic)
    }
}

@Composable
private fun NameRow(key: String, number: Int, point: Point) {
    val language = textLanguage()
    HamrahCard(padding = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StarNumber("$number")
            Column(Modifier.weight(1f)) {
                BodyText(point.text(language))
                point.source?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            HeardText(point.arabic.orEmpty(), color = MaterialTheme.colorScheme.secondary, style = SayingStyle, saying = true)
            ListenButton(key) { point.spoken(language) }
        }
    }
}
