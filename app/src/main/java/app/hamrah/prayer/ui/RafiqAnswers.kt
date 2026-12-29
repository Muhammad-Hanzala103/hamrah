// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.content.res.Resources
import app.hamrah.prayer.AppContainer
import app.hamrah.prayer.BuildConfig
import app.hamrah.prayer.R
import app.hamrah.prayer.assistant.Answers
import app.hamrah.prayer.assistant.AssistantOptions
import app.hamrah.prayer.assistant.ChatLine
import app.hamrah.prayer.assistant.ChatProblem
import app.hamrah.prayer.assistant.ChatReply
import app.hamrah.prayer.assistant.Found
import app.hamrah.prayer.assistant.FoundKind
import app.hamrah.prayer.assistant.RafiqKnows
import app.hamrah.prayer.assistant.Question
import app.hamrah.prayer.assistant.Questions
import app.hamrah.prayer.assistant.Stop
import app.hamrah.prayer.assistant.Subject
import app.hamrah.prayer.assistant.Talk
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Birthdays
import app.hamrah.prayer.data.FastRules
import app.hamrah.prayer.data.Gender
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.TextLanguage
import java.time.Period
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Turns a question into an answer. Where something is and every number about the own records is worked
 * out here, on the phone. Only a general question may go online, together with texts of the app and
 * never with a record. It reads and never writes.
 */
internal class RafiqAnswers(
    private val container: AppContainer,
    private val owner: Person,
    private val state: TrackerState,
    private val settings: Settings,
    private val resources: Resources,
    private val language: TextLanguage,
    /** For "open the Qibla". */
    private val onOpen: (Page) -> Unit,
) : Answers {
    private val search = AppSearch(container, owner, settings, resources, language)

    override suspend fun inApp(text: String): ChatLine {
        val found = search.found(text)
        return if (found.isEmpty()) line(R.string.search_nothing) else line(R.string.found_count, found.size, text).copy(found = found.take(KEPT))
    }

    override fun notice(stop: Stop): String = resources.getString(
        when (stop) {
            Stop.CANCELLED -> R.string.rafiq_cancelled
            Stop.TIMEOUT -> R.string.assistant_busy
            Stop.FAILED -> R.string.assistant_failed
        },
    )

    override suspend fun byRafiq(text: String, before: List<ChatLine>): ChatLine {
        val records = flowOfRecords(container, owner).first()
        val question = Questions.parse(text, state.today, records.entries.minOfOrNull { it.date })
        if (question.subject == Subject.PRIVATE) return private(text)
        container.people.circle.value.persons().firstOrNull { Questions.mentions(text, setOf(container.nameOf(it).lowercase())) }?.let { person ->
            return line(R.string.rafiq_partner, container.nameOf(person)).copy(links = listOf("${Page.PERSON.name}|${person.id}"))
        }
        val named = search.pagesFor(text).firstOrNull { it != Page.PERIOD }
        if (question.opens && named != null) {
            withContext(Dispatchers.Main) { onOpen(named) }
            return line(R.string.assistant_opening).copy(links = listOf(named.name))
        }
        if (question.wantsPlace) (placeOf(question) ?: named?.name)?.let { return line(R.string.assistant_place).copy(links = listOf(it)) }
        if (question.counts) measured(question, records)?.let { return it }
        if (named != null && text.trim().split(" ").size <= 3) return line(R.string.assistant_place).copy(links = listOf(named.name))

        val passages = search.passages(text)
        val shown = passages.map { Found(it.kind, it.title, it.text, it.source, it.link) }
        val options = container.assistant.options.value
        if (options.approved.isEmpty()) return fromTexts(shown)
        if (!container.assistant.countQuestion(state.today)) return line(R.string.assistant_limit).copy(found = shown)
        val talk = if (options.remember) Talk.context(before) else emptyList()
        return when (val reply = container.rafiq.ask(text, about(options, records), aboutApp(), "${state.today}", options.approved, talk, passages, container.people.circle.value.people.map { it.name })) {
            is ChatReply.Text -> ChatLine(false, reply.text, online = true, found = reply.used.map(shown::get))
            is ChatReply.Problem -> ChatLine(
                false, problem(reply), found = shown, retry = text.takeIf { reply.problem in AGAIN },
                links = if (reply.problem == ChatProblem.SIGN_IN) listOf(Page.ACCOUNT.name) else emptyList(),
            )
        }
    }

    private fun line(text: Int, vararg values: Any) = ChatLine(false, resources.getString(text, *values))

    /** The owner as far as they allow it. Health, the private area, contacts, places, gifts and other people never stand here. */
    private fun about(options: AssistantOptions, records: Records): String = buildList {
        if (RafiqKnows.PROFILE in options.knows) {
            val profile = settings.profile
            if (profile.nickname.isNotBlank()) add("Likes to be called: ${profile.nickname.take(40)}")
            profile.gender?.let { add("Gender: " + it.name.lowercase()) }
            profile.birthDate?.let { add("Age: ${Birthdays.age(it, state.today)} years") }
        }
        if (RafiqKnows.PRAYERS in options.knows) {
            val week = totalsOf(records, state.today.minusDays(6)..state.today, state, container.schedule, settings)
            add("Farz prayers prayed on time in the last 7 days: ${week.onTime}")
            add("Days in a row with all prayers: ${state.stats.streakDays}")
            add("Missed prayers still to be made up: ${state.stats.qazaDue}")
        }
        if (RafiqKnows.FASTS in options.knows) {
            val kept = records.fasts.count { fast -> !fast.kind.isOwed && fast.date?.year == state.today.year }
            add("Fasts kept this year: $kept")
        }
    }.joinToString("\n")

    private fun aboutApp(): String = buildList {
        add("Hamrah ${BuildConfig.VERSION_NAME}; prayer times by the method ${settings.rules.method.name}, Asr with ${settings.rules.asr.name.lowercase()} shadow length(s)")
        add("Language of the app: " + when (language) {
            TextLanguage.ENGLISH -> "English"
            TextLanguage.URDU -> "Urdu"
            TextLanguage.ROMAN -> "Roman Urdu"
            TextLanguage.ARABIC -> "Arabic"
        })
        add("Islamic date today: " + HijriCalendar.of(state.today, settings.hijriOffsetDays).let { "${it.day}.${it.month}.${it.year}" })
        add("Pages: " + searchablePages(settings.profile).filter { it != Page.PERIOD }.joinToString(", ") { resources.getString(it.title) })
    }.joinToString("\n")

    private fun problem(reply: ChatReply.Problem): String = when (reply.problem) {
        ChatProblem.OFFLINE -> resources.getString(R.string.assistant_offline)
        ChatProblem.SIGN_IN -> resources.getString(R.string.rafiq_sign_in)
        ChatProblem.NOT_SET_UP -> resources.getString(R.string.rafiq_not_set_up)
        ChatProblem.NO_ROUTE -> resources.getString(R.string.rafiq_no_route)
        ChatProblem.QUOTA -> resources.getString(R.string.rafiq_quota) +
            reply.until?.let { " " + resources.getString(R.string.rafiq_quota_until, container.appContext.formatTime(it)) }.orEmpty()
        ChatProblem.BUSY -> resources.getString(R.string.assistant_busy)
        ChatProblem.FAILED -> resources.getString(R.string.assistant_failed)
    }

    /** The rulings in the app may be read; the own entries are neither read nor mentioned, and nothing is sent. */
    private suspend fun private(text: String): ChatLine {
        val rules = container.library.content().search(text, 4, hiddenSections(settings.profile)).map { hit ->
            Found(FoundKind.TOPIC, hit.topic.title(language), hit.point.text(language), hit.point.source.orEmpty(), "${pageOf(hit.section).name}|${topicTarget(hit)}")
        }
        return line(R.string.assistant_private).copy(found = rules, links = listOfNotNull(Page.PERIOD.name.takeIf { settings.isWoman }))
    }

    /** Without a service: the passages of the app that fit, with their sources, and nothing in between. */
    private fun fromTexts(shown: List<Found>): ChatLine =
        if (shown.isEmpty()) line(R.string.assistant_unknown) else line(R.string.rafiq_from_app).copy(found = shown)

    private fun placeOf(question: Question): String? = when (question.subject) {
        Subject.FASTS -> Page.FASTS.name
        Subject.PRAYERS, Subject.QAZA, Subject.STREAK -> "${Page.CALENDAR.name}|${if (question.from == question.to) "day:${question.from}" else "report"}"
        Subject.WATER, Subject.SLEEP, Subject.WALK, Subject.STEPS -> Page.HEALTH.name
        Subject.TIMES -> Page.PLACE.name
        Subject.PRIVATE, Subject.OTHER -> null
    }

    private fun days(question: Question): String {
        val pattern = DateTimeFormatter.ofPattern("d MMM yyyy", resources.configuration.dateLocale())
        return if (question.from == question.to) pattern.format(question.from) else pattern.format(question.from) + " – " + pattern.format(question.to)
    }

    private fun measured(question: Question, records: Records): ChatLine? {
        val range = question.from..question.to
        val health = records.health.filter { it.date in range }
        val length = java.time.temporal.ChronoUnit.DAYS.between(question.from, question.to).toInt() + 1
        fun body(name: Int, value: (HealthDay) -> Int, show: (Int) -> String): ChatLine {
            val known = health.map(value).filter { it > 0 }
            val label = resources.getString(name)
            return if (known.isEmpty()) line(R.string.assistant_no_value, days(question), label)
            else line(R.string.assistant_value, days(question), label, show(known.sum() / known.size), known.size, length)
        }
        val answer = when (question.subject) {
            Subject.PRAYERS -> totalsOf(records, range, state, container.schedule, settings).let {
                if (it.expected == 0) line(R.string.assistant_no_value, days(question), resources.getString(R.string.today_title))
                else line(R.string.assistant_prayers, days(question), it.onTime, it.expected, it.madeUp, it.due, it.open)
            }
            Subject.STREAK -> line(R.string.streak_days, state.stats.streakDays)
            Subject.QAZA -> line(R.string.assistant_qaza, state.stats.qazaDue, FastRules.due(records.fasts))
            Subject.FASTS -> records.fasts.filter { fast -> fast.date?.let { it in range } == true }.let { fasts ->
                line(R.string.assistant_fasts, days(question), fasts.count { !it.kind.isOwed }, fasts.count { it.kind.isOwed }, FastRules.due(records.fasts))
            }
            Subject.TIMES -> {
                val next = state.next
                val times = Prayer.farz.joinToString("\n") { prayer ->
                    container.appContext.prayerLabel(prayer, state.today) + ": " +
                        container.appContext.formatTime(state.todayRows.first { it.slot.prayer == prayer }.slot.window.start)
                }
                ChatLine(false, times + "\n" + resources.getString(R.string.next_prayer) + ": " + container.appContext.prayerLabel(next.prayer, next.date))
            }
            Subject.WATER -> body(R.string.water, { it.waterGlasses }) { "$it" }
            Subject.SLEEP -> body(R.string.sleep, { it.sleepMinutes }) { resources.getString(R.string.hours_value, hours(it)) }
            Subject.WALK -> body(R.string.walk, { it.walkMinutes }) { resources.getString(R.string.minutes_value, "$it") }
            Subject.STEPS -> body(R.string.steps, { it.steps }) { "$it" }
            Subject.PRIVATE, Subject.OTHER -> return null
        }
        return answer.copy(links = listOfNotNull(placeOf(question)))
    }

    private companion object {
        const val KEPT = 40
        val AGAIN = setOf(ChatProblem.OFFLINE, ChatProblem.BUSY, ChatProblem.FAILED, ChatProblem.QUOTA, ChatProblem.SIGN_IN)
    }
}