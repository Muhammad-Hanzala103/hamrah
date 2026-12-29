// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import app.hamrah.prayer.data.isAnswer
import android.content.res.Resources
import app.hamrah.prayer.AppContainer
import app.hamrah.prayer.R
import app.hamrah.prayer.assistant.Found
import app.hamrah.prayer.assistant.FoundKind
import app.hamrah.prayer.assistant.Passage
import app.hamrah.prayer.assistant.SaidDate
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.data.Ayah
import app.hamrah.prayer.data.ContentHit
import app.hamrah.prayer.data.HadithHit
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Section
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.Surahs
import app.hamrah.prayer.data.TextLanguage
import app.hamrah.prayer.data.TextSearch
import app.hamrah.prayer.sync.prayers
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withTimeoutOrNull

/** What a search found so far; [done] once all books were read. */
internal class SearchResults(
    val pages: List<Page> = emptyList(),
    val records: List<Found> = emptyList(),
    val topics: List<ContentHit> = emptyList(),
    val verses: List<Ayah> = emptyList(),
    val hadiths: List<HadithHit> = emptyList(),
    val done: Boolean = false,
    /** What was searched for instead, because nothing was found for the words as they were typed. */
    val instead: String? = null,
) {
    val isEmpty get() = pages.isEmpty() && records.isEmpty() && topics.isEmpty() && verses.isEmpty() && hadiths.isEmpty()
}

/**
 * The search over everything in the app, for the search page and the chat alike. It runs on the phone
 * only. The private area is not in it, a locked app finds nothing, and of the other person only what
 * they share at this moment.
 */
internal class AppSearch(
    private val container: AppContainer,
    private val owner: Person,
    private val settings: Settings,
    private val resources: Resources,
    private val language: TextLanguage,
) {
    private val context get() = container.appContext
    private val people get() = container.people.circle.value.persons()
    private val locale = resources.configuration.dateLocale()

    private fun today() = container.clock.instant().atZone(container.schedule.zone).toLocalDate()
    private fun nameOf(person: Person) = container.nameOf(person)
    private fun written(date: LocalDate) = java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM yyyy", locale).format(date)

    fun titleOf(page: Page) = resources.getString(page.title) + " " + resources.getString(page.shortTitle) + if (page == Page.GROUPS) people.joinToString("") { " " + nameOf(it) } else ""
    fun pagesFor(query: String) = ScreenMap.find(query, searchablePages(settings.profile), ::titleOf)

    /** Titles of pages, chapters and surahs that go on from what is typed. */
    suspend fun suggest(query: String): List<String> {
        val typed = TextSearch.normal(query)
        if (typed.length < 2 || container.lock.state.value.locked) return emptyList()
        val hidden = hiddenSections(settings.profile)
        val titles = searchablePages(settings.profile).map { resources.getString(it.title) } +
            people.map(::nameOf) +
            Section.entries.filter { it !in hidden }.flatMap { section -> container.library.topics(section).map { it.title(language) } } +
            Surahs.all.map { Surahs.name(it.number, language) }
        return titles.distinct().mapNotNull { title ->
            val plain = TextSearch.normal(title)
            when {
                plain == typed -> null
                plain.startsWith(typed) -> title to 0
                " $typed" in plain -> title to 1
                else -> null
            }
        }.sortedWith(compareBy({ it.second }, { it.first.length })).take(SUGGESTIONS).map { it.first }
    }

    /** Looks for the words as typed and, only when no book has them, for the nearest ones that exist. */
    fun search(query: String): Flow<SearchResults> = flow {
        var last = SearchResults()
        exactly(query).collect {
            last = it
            // "Nothing found" waits until the second try is over.
            if (!it.done || !it.isEmpty) emit(it)
        }
        if (!last.isEmpty) return@flow
        val nearest = if (container.lock.state.value.locked) null else container.library.content().corrected(query)
        if (nearest == null) return@flow emit(last)
        exactly(nearest).collect { emit(SearchResults(it.pages, it.records, it.topics, it.verses, it.hadiths, it.done, nearest)) }
    }.flowOn(Dispatchers.Default)

    fun exactly(query: String): Flow<SearchResults> = flow {
        if (container.lock.state.value.locked) return@flow emit(SearchResults(done = true))
        val words = TextSearch.words(query)
        val pages = pagesFor(query).take(6)
        val records = records(query, words)
        if (words.isEmpty() && Surahs.placeIn(query) == null) return@flow emit(SearchResults(pages, records, done = true))
        val topics = container.library.content().search(query, without = hiddenSections(settings.profile))
        emit(SearchResults(pages, records, topics))
        val verses = verses(query)
        emit(SearchResults(pages, records, topics, verses))
        var hadiths = emptyList<HadithHit>()
        container.hadiths.search(query, each = 5).collect {
            hadiths = it
            emit(SearchResults(pages, records, topics, verses, hadiths))
        }
        emit(SearchResults(pages, records, topics, verses, hadiths, done = true))
    }.flowOn(Dispatchers.Default)

    /** A named place in the Quran comes first, then the verses that hold the words. */
    private suspend fun verses(query: String): List<Ayah> {
        val place = Surahs.placeIn(query)?.let { ref -> container.library.surah(ref.surah).firstOrNull { it.number == ref.ayah } }
        return (listOfNotNull(place) + container.library.searchQuran(query)).distinct()
    }

    /** Own entries by day, name or note, and what others share right now. */
    private suspend fun records(query: String, words: List<String>): List<Found> {
        val found = mutableListOf<Found>()
        SaidDate.find(query, today())?.let { found += dayOf(it) }
        fun fits(vararg texts: String) = TextSearch.holdsAll(TextSearch.normal(texts.joinToString(" ")), words)
        val zone = container.schedule.zone
        container.modules.trips(owner.id).first().filter { fits(it.origin, it.destination) }.take(MOST).forEach {
            found += Found(FoundKind.RECORD, route(it.origin, it.destination), written(it.departedAt.atZone(zone).toLocalDate()), link = Page.TRAVEL.name)
        }
        // Of a gift that is still locked, the one it is for learns nothing here either.
        container.modules.gifts.first().filter { (it.fromId == owner.id || it.received) && !it.isAnswer && fits(it.title, it.message) }.take(MOST).forEach {
            found += Found(FoundKind.RECORD, it.title, written(it.unlockAt.atZone(zone).toLocalDate()), link = Page.GIFTS.name)
        }
        container.modules.symptoms(owner.id).first().filter { fits(resources.getString(ailmentLabel(it.kind)), it.kind.name, it.note) }.take(MOST).forEach {
            found += Found(FoundKind.RECORD, resources.getString(ailmentLabel(it.kind)), written(it.date) + it.note.ifBlank { null }?.let { note -> " · $note" }.orEmpty(), link = "${Page.HEALTH.name}|${it.date}")
        }
        container.modules.recitations.first().filter { (it.ownerId == owner.id || it.shared) && fits(it.title, it.surah?.let { s -> Surahs.of(s).latin + " " + Surahs.of(s).arabic }.orEmpty()) }
            .take(MOST).forEach { item ->
                val title = item.title.ifBlank { item.surah?.let { Surahs.of(it).latin }.orEmpty() }
                found += Found(FoundKind.RECORD, title, written(item.recordedAt.atZone(zone).toLocalDate()), link = Page.RECITATION.name)
            }
        return found
    }

    /** One day of both calendars with what was entered. An empty day says so and nothing else. */
    private suspend fun dayOf(date: LocalDate): List<Found> {
        val months = resources.getStringArray(R.array.hijri_months)
        val hijri = HijriCalendar.of(date, settings.hijriOffsetDays)
        val parts = mutableListOf(resources.getString(R.string.hijri_date, hijri.day, months[hijri.month - 1], hijri.year))
        if (date <= today()) {
            val prayed = container.prayers.observeDay(owner.id, date).first().count { it.prayer.isFarz && it.prayedAt != null }
            if (prayed > 0) parts += resources.getString(R.string.found_prayed, prayed)
            container.modules.fasts(owner.id).first().firstOrNull { it.date == date }?.let { parts += resources.getString(fastLabel(it.kind)) }
            container.modules.health(owner.id).first().firstOrNull { it.date == date }?.let {
                if (it.waterGlasses > 0) parts += resources.getString(R.string.water) + ": ${it.waterGlasses}"
                if (it.sleepMinutes > 0) parts += resources.getString(R.string.sleep) + ": " + resources.getString(R.string.hours_value, hours(it.sleepMinutes))
            }
        }
        val own = Found(FoundKind.RECORD, written(date), parts.joinToString(" · "), link = "${Page.CALENDAR.name}|day:$date")
        val family = container.family.parts.first()
        return listOf(own) + people.mapNotNull { person ->
            val prayed = family[person.id].orEmpty().prayers(person, container.clock.instant()).count { it.date == date && it.prayer.isFarz && it.prayedAt != null }
            if (prayed == 0) null
            else Found(FoundKind.RECORD, nameOf(person) + " · " + written(date), resources.getString(R.string.found_prayed, prayed), link = "${Page.PERSON.name}|${person.id}")
        }
    }

    /** The same results as they are kept in a conversation. What others share is not copied into it. */
    suspend fun found(query: String): List<Found> {
        val all = search(query).toList().last()
        return all.pages.map { page -> Found(FoundKind.PLACE, resources.getString(page.title), link = page.name) } +
            all.records.filter { it.link?.startsWith(Page.PERSON.name) != true } +
            all.topics.map(::topic) + all.verses.map(::verse) + all.hadiths.map { hadith(it) }
    }

    /** The texts that may answer [question]. Books of Hadith take time to read, so they get only a few seconds. */
    suspend fun passages(question: String): List<Passage> {
        val topics = container.library.content().search(question, 4, hiddenSections(settings.profile), whole = true).map(::topic)
        val verses = verses(question).take(2).map(::verse)
        // One of each book; what was found until the time is up counts too.
        var hits = emptyList<HadithHit>()
        withTimeoutOrNull(HADITH_MILLIS) { container.hadiths.search(question, each = 1).collect { hits = it } }
        val hadiths = hits.map { hadith(it) }
        return (topics + verses + hadiths).map { Passage(it.title, it.text, it.source, it.link, it.kind) }
    }

    private fun topic(hit: ContentHit) = Found(
        FoundKind.TOPIC, hit.topic.title(language), hit.point.text(language), hit.point.source.orEmpty(), "${pageOf(hit.section).name}|${topicTarget(hit)}",
    )

    private fun verse(ayah: Ayah) = Found(
        FoundKind.QURAN, "${Surahs.name(ayah.surah, language)} ${ayah.surah}:${ayah.number}",
        if (language == TextLanguage.ARABIC) ayah.arabic else ayah.meaning(language).ifEmpty { ayah.arabic },
        container.quranTexts.state.value.translation?.takeIf { language != TextLanguage.ARABIC }?.title ?: resources.getString(R.string.quran_title), "${Page.QURAN.name}|${ayah.surah}:${ayah.number}",
    )

    private suspend fun hadith(hit: HadithHit) = with(hit) { Found(
        FoundKind.HADITH, resources.getString(collectionLabel(collection)) + " " + hadith.n,
        when (language) {
            TextLanguage.ENGLISH -> hadith.en.ifEmpty { hadith.ar }
            TextLanguage.ARABIC -> hadith.ar.ifEmpty { hadith.en }
            TextLanguage.URDU -> hadith.ur.ifEmpty { hadith.ar }
            TextLanguage.ROMAN -> hadith.ur.takeIf(String::isNotEmpty)?.let { container.library.urduRoman().toRoman(it) } ?: hadith.ar
        },
        container.hadiths.nameOf(collection, book.id, language) ?: book.name, "${Page.HADITH.name}|$mark",
    ) }

    private companion object {
        const val MOST = 5
        const val SUGGESTIONS = 6
        const val HADITH_MILLIS = 5_000L
    }
}

/** The days of the calendar open there; every other topic opens in its chapter. */
internal fun topicTarget(hit: ContentHit) = if (hit.section == Section.DAYS) "event:${hit.topic.id}" else hit.topic.id
