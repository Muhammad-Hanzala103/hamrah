// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Ayah
import app.hamrah.prayer.data.AyahRef
import app.hamrah.prayer.data.DailyVerse
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.HadithCollection
import app.hamrah.prayer.data.HadithHit
import app.hamrah.prayer.data.HadithMark
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Point
import app.hamrah.prayer.data.Reports
import app.hamrah.prayer.data.Section
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.Span
import app.hamrah.prayer.data.TextLanguage
import app.hamrah.prayer.data.quranPlaces
import app.hamrah.prayer.share.Faces
import app.hamrah.prayer.share.ShareCard
import app.hamrah.prayer.share.ShareContent
import app.hamrah.prayer.sync.prayers
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Subject { AYAH, HADITH, TOPIC, STREAK, REPORT }

/** What may go into a report. Only the first ones are on until the person chooses more. */
private enum class Field { PRAYERS, BY_PRAYER, FASTS, NAFL, STREAK, NAME, HEALTH }

/**
 * Builds a card and shows exactly what will leave the phone before Android's share sheet opens.
 * [target] is "ayah:2:255", "hadith:bukhari:8:349", "topic:DUAS:id:0", "streak" or "report:SPAN:date".
 */
@Composable
fun ShareScreen(owner: Person, state: TrackerState, settings: Settings, target: String?) {
    val context = LocalContext.current
    val container = context.container
    val parts = target.orEmpty().split(":")
    var subject by rememberSaveable {
        mutableStateOf(
            when (parts[0]) {
                "hadith" -> Subject.HADITH
                "topic" -> Subject.TOPIC
                "streak" -> Subject.STREAK
                "report" -> Subject.REPORT
                else -> Subject.AYAH
            },
        )
    }
    var span by rememberSaveable { mutableStateOf(Span.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: Span.WEEK) }
    var day by rememberSaveable { mutableStateOf(parts.getOrNull(2)?.takeIf { parts[0] == "report" } ?: state.today.toString()) }
    var fields by rememberSaveable { mutableStateOf(listOf(Field.PRAYERS, Field.BY_PRAYER)) }
    var together by rememberSaveable { mutableStateOf(false) }
    var pdf by rememberSaveable { mutableStateOf(false) }
    val ref = if (parts[0] == "ayah") AyahRef.parse(parts.drop(1).joinToString(":")) else null

    val content = when (subject) {
        Subject.AYAH -> ayahContent(ref ?: remember(state.today) { DailyVerse.of(state.today) })
        Subject.HADITH -> hadithContent(if (parts[0] == "hadith") HadithMark.parse(parts.drop(1).joinToString(":")) else null, state.today)
        Subject.TOPIC -> topicContent(parts)
        Subject.STREAK -> streakContent(owner, state, settings, together)
        Subject.REPORT -> reportContent(owner, state, settings, span, LocalDate.parse(day), fields)
    }
    PageColumn {
        Segments(Subject.entries.filter { it != Subject.TOPIC || parts[0] == "topic" }, subject, {
            stringResource(
                when (it) {
                    Subject.AYAH -> R.string.share_ayah
                    Subject.HADITH -> R.string.share_hadith
                    Subject.TOPIC -> R.string.share_topic
                    Subject.STREAK -> R.string.share_streak
                    Subject.REPORT -> R.string.report_title
                },
            )
        }) { subject = it }
        if (subject == Subject.STREAK) SwitchRow(R.string.share_together, together, R.string.share_together_note) { together = it }
        if (subject == Subject.REPORT) HamrahCard {
            Segments(Span.entries, span, { stringResource(spanLabel(it)) }) { span = it }
            if (span != Span.ALL) DateButton(R.string.day, LocalDate.parse(day)) { if (it <= state.today) day = it.toString() }
            Text(stringResource(R.string.share_fields), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field.entries.forEach { field ->
                    FilterChip(
                        field in fields, { fields = if (field in fields) fields - field else fields + field },
                        { Text(stringResource(fieldLabel(field))) },
                    )
                }
            }
            Text(stringResource(R.string.share_private_note), style = MaterialTheme.typography.bodySmall)
        }
        Segments(listOf(false, true), pdf, { stringResource(if (it) R.string.share_pdf else R.string.share_image) }) { pdf = it }
        if (content == null) {
            Text(stringResource(R.string.loading))
        } else {
            val preview by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, content) {
                value = withContext(Dispatchers.Default) { ShareCard(content, Faces.of(context)).toBitmap().asImageBitmap() }
            }
            preview?.let {
                Image(
                    it, stringResource(R.string.share_preview), Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium),
                    contentScale = ContentScale.FillWidth,
                )
            }
            Text(stringResource(R.string.share_preview_note), style = MaterialTheme.typography.bodySmall)
            GoldButton(stringResource(R.string.share), {
                container.scope.launch {
                    val file = ShareCard.write(context, content, pdf)
                    withContext(Dispatchers.Main) { ShareCard.send(context, file) }
                }
            }, Modifier.fillMaxWidth())
        }
    }
}

private fun fieldLabel(field: Field) = when (field) {
    Field.PRAYERS -> R.string.field_prayers
    Field.BY_PRAYER -> R.string.field_by_prayer
    Field.FASTS -> R.string.fasts_title
    Field.NAFL -> R.string.nafl_prayers
    Field.STREAK -> R.string.share_streak
    Field.NAME -> R.string.field_name
    Field.HEALTH -> R.string.health_title
}

@Composable
private fun card(title: String, subtitle: String = "") = ShareContent(
    title, subtitle, footer = stringResource(R.string.app_name), rtl = isRtl(), locale = LocalConfiguration.current.locales[0],
)

@Composable
private fun ayahContent(ref: AyahRef): ShareContent? {
    val library = LocalContext.current.container.library
    val ayah by produceState<Ayah?>(null, ref) { value = library.surah(ref.surah).firstOrNull { it.number == ref.ayah } }
    val found = ayah ?: return null
    val source = LocalContext.current.container.quranTexts.state.value.translation
    val language = textLanguage()
    return card(ayahLabel(ref.surah, ref.ayah), source?.let { it.localTitle() + " · " + ltr(it.holder) }.orEmpty())
        .copy(arabic = found.withNumber, verse = true, translation = found.meaning(language), translationRtl = found.language.isRtl && language != TextLanguage.ROMAN)
}

/** The Hadith of the day unless one was chosen; its number and book always stand with it. */
@Composable
private fun hadithContent(mark: HadithMark?, today: LocalDate): ShareContent? {
    val container = LocalContext.current.container
    val hit by produceState<Pair<HadithHit, String>?>(null, mark, today) {
        val found = mark?.let { container.hadiths.find(it) }
            ?: container.library.hadithOf(today).let { (book, text) -> HadithHit(HadithCollection.ENC, book, text) }
        // Verses that the Hadith quotes come from the Quran text of the app.
        value = found to container.library.arabicOf(found.hadith)
    }
    val (found, arabic) = hit ?: return null
    val (collection, book, hadith) = found
    val language = textLanguage()
    val roman = rememberUrduRoman()
    val texts = when {
        language == TextLanguage.ARABIC -> ""
        roman != null && hadith.ur.isNotEmpty() -> roman.toRoman(hadith.ur)
        language.readsUrdu -> hadith.ur.ifEmpty { hadith.en }
        else -> hadith.en
    }
    return card(stringResource(collectionLabel(collection)) + " " + ltr(hadith.n), bookName(collection, book))
        .copy(arabic = arabic, translation = texts, translationRtl = language.readsUrdu && roman == null && hadith.ur.isNotEmpty())
}

/** One dua or point of a chapter with its source. */
@Composable
private fun topicContent(parts: List<String>): ShareContent? {
    val library = LocalContext.current.container.library
    val language = textLanguage()
    val section = Section.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: return null
    val found by produceState<Triple<String, Point, String>?>(null, parts) {
        val topic = library.topics(section).firstOrNull { it.id == parts.getOrNull(2) } ?: return@produceState
        val point = topic.entries.getOrNull(parts.getOrNull(3)?.toIntOrNull() ?: 0) ?: return@produceState
        value = Triple(topic.title(language), point, library.arabicOf(point).orEmpty())
    }
    val (title, point, arabic) = found ?: return null
    return card(title, sourceOf(point).orEmpty()).copy(
        arabic = arabic, verse = quranPlaces(point.arabic.orEmpty()) != null,
        translation = point.text(language), translationRtl = language.isRtl,
    )
}

@Composable
private fun streakContent(owner: Person, state: TrackerState, settings: Settings, together: Boolean): ShareContent? {
    val container = LocalContext.current.container
    val family by container.family.parts.collectAsStateWithLifecycle(emptyMap())
    val mine by remember(owner) { container.prayers.observeAll(owner.id) }.collectAsStateWithLifecycle(null)
    val now = container.clock.instant()
    // With everybody who shares their prayers.
    val others = rememberCircle().persons().mapNotNull { person -> family[person.id].orEmpty().prayers(person, now).ifEmpty { null } }
    val days = if (together) Reports.jointStreak(listOf(mine ?: return null) + others.ifEmpty { return null }, state.today) else state.stats.streakDays
    val treat = settings.reward.treat.takeIf { !together && it.isNotBlank() }
    return card(stringResource(if (together) R.string.share_together else R.string.share_streak), LocalContext.current.formatDate(state.today)).copy(
        figure = "$days", figureLabel = pluralStringResource(R.plurals.streak_label, days),
        rows = listOfNotNull(treat?.let { stringResource(R.string.reward_treat) to it }),
    )
}

/**
 * Only what was entered. Open days, percentages and fasts that were not kept stay out, because they
 * could tell something that the person did not mean to say.
 */
@Composable
private fun reportContent(owner: Person, state: TrackerState, settings: Settings, span: Span, day: LocalDate, fields: List<Field>): ShareContent? {
    val context = LocalContext.current
    val records = recordsOf(owner) ?: return null
    val days = Reports.range(span, day, state.today, records.entries.minOfOrNull { it.date })
    val totals = remember(records, days) { Reports.totals(records.entries, days, { _, _ -> false }) }
    val fasts = records.fasts.filter { fast -> fast.date?.let { it in days } == true }
    val health = records.health.filter { it.date in days }
    fun average(value: (app.hamrah.prayer.data.HealthDay) -> Int) = health.map(value).filter { it > 0 }.takeIf { it.isNotEmpty() }?.average()?.toInt()
    val rows = buildList {
        if (Field.PRAYERS in fields) {
            add(stringResource(R.string.on_time) to "${totals.onTime}")
            if (totals.madeUp > 0) add(stringResource(R.string.qaza_done) to "${totals.madeUp}")
        }
        if (Field.BY_PRAYER in fields) Prayer.farz.forEach { prayer ->
            // Friday's prayer counts with Zuhr here.
            add(context.prayerLabel(prayer, LocalDate.of(2026, 1, 1)) to "${totals.byPrayer[prayer] ?: 0}")
        }
        if (Field.NAFL in fields) {
            add(stringResource(R.string.prayer_witr) to "${totals.witr}")
            add(stringResource(R.string.nafl_prayers) to "${totals.nafl}")
        }
        if (Field.FASTS in fields) listOf(FastKind.RAMADAN, FastKind.QAZA, FastKind.NAFL).forEach { kind ->
            fasts.count { it.kind == kind }.takeIf { it > 0 }?.let { add(stringResource(fastLabel(kind)) to "$it") }
        }
        if (Field.STREAK in fields) add(stringResource(R.string.share_streak) to stringResource(R.string.days_value, state.stats.streakDays))
        if (Field.HEALTH in fields) {
            average { it.waterGlasses }?.let { add(stringResource(R.string.water) to "$it") }
            average { it.sleepMinutes }?.let { add(stringResource(R.string.sleep) to stringResource(R.string.hours_value, hours(it))) }
            average { it.walkMinutes }?.let { add(stringResource(R.string.walk) to stringResource(R.string.minutes_value, "$it")) }
        }
    }
    val name = if (Field.NAME in fields) callName(settings.profile) + " · " else ""
    return card(stringResource(R.string.report_title), name + rangeLabel(span, days)).copy(rows = rows)
}