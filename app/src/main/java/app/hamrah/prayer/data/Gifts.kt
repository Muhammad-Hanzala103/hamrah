// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.IslamicDay
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Stored by name, as are the two below: never rename an entry. */
enum class Occasion { BIRTHDAY, EID, RAMADAN, JUMUAH, SUCCESS, THANKS, COURAGE, GET_WELL, JUST_SO }

enum class GiftWrap { GREEN, BLUE, ROSE, PLUM, NIGHT, SAND }

enum class GiftEffect { STARS, CONFETTI, LIGHT }

val Gift.occasionOrNull: Occasion? get() = Occasion.entries.firstOrNull { it.name == occasion }
val Gift.wrapping: GiftWrap get() = GiftWrap.entries.firstOrNull { it.name == wrap } ?: GiftWrap.GREEN
val Gift.opening: GiftEffect get() = GiftEffect.entries.firstOrNull { it.name == effect } ?: GiftEffect.STARS
val Gift.isAnswer: Boolean get() = replyTo.isNotEmpty()

/** Whether the one it is for may know of it. */
fun Gift.isAnnounced(now: Instant): Boolean = !secret || isOpened || unlockAt <= now

/** What the signs of an answer are; the words go into the message. */
val ANSWER_SIGNS = listOf("🤲", "😊", "🎉", "🌸", "⭐", "👏")

/** The answer to [gift], from the one who got it. */
fun answerTo(gift: Gift, id: String, sign: String, words: String, now: Instant) =
    Gift(id, fromId = gift.toId, toId = gift.fromId, title = sign, message = words.trim(), link = "", unlockAt = now, updatedAt = now, replyTo = gift.id)

/** A coming day that a gift fits to. */
data class GiftDay(val occasion: Occasion, val date: LocalDate, val day: IslamicDay? = null, /** Whose birthday it is. */ val person: Person? = null)

/** The next of each: birthdays as far as they were shared, Ramadan and both Eids, the nearest first. */
fun giftDays(birthdays: Map<Person, LocalDate>, today: LocalDate, offsetDays: Int): List<GiftDay> = buildList {
    birthdays.forEach { (person, born) -> add(GiftDay(Occasion.BIRTHDAY, Birthdays.next(born, today), person = person)) }
    for ((day, occasion) in listOf(IslamicDay.RAMADAN_BEGINS to Occasion.RAMADAN, IslamicDay.EID_UL_FITR to Occasion.EID, IslamicDay.EID_UL_ADHA to Occasion.EID)) {
        // Ramadan lasts a month, but the day for it is the first.
        val start = HijriCalendar.next(day, today, offsetDays).start.takeIf { it >= today } ?: HijriCalendar.inYear(day, HijriCalendar.of(today, offsetDays).year + 1, offsetDays).start
        add(GiftDay(occasion, start, day))
    }
}.sortedBy { it.date }

fun nextFriday(today: LocalDate): LocalDate = today.with(TemporalAdjusters.next(DayOfWeek.FRIDAY))

/** What this phone does about gifts; kept on this phone only. */
data class GiftChoices(
    val tellOpening: Boolean = true,
    /** Days before a day of [giftDays]; 0 for never. */
    val prepareDays: Int = 7,
    /** When new gifts open, in minutes after midnight. */
    val opensAt: Int = 0,
    val wrap: GiftWrap = GiftWrap.GREEN,
    val effect: GiftEffect = GiftEffect.STARS,
)

/** Something to tell about gifts. [key] is told once only. */
data class GiftNotice(val key: String, val at: Instant, val day: GiftDay? = null, val isAnswer: Boolean = false, val from: Person? = null)

/** [at], or the end of the quiet time it falls into. */
fun afterQuiet(at: Instant, zone: ZoneId, isQuiet: (Int) -> Boolean): Instant {
    var time = at
    repeat(24 * 12) {
        val clock = time.atZone(zone)
        if (!isQuiet(clock.hour * 60 + clock.minute)) return time
        time = time.plus(Duration.ofMinutes(5L - clock.minute % 5))
    }
    return at
}

/** Everything about gifts that [owner] is to be told, past and coming. The contents are never part of it. */
fun giftNotices(owner: Person, gifts: List<Gift>, days: List<GiftDay>, choices: GiftChoices, zone: ZoneId, isQuiet: (Int) -> Boolean): List<GiftNotice> = buildList {
    if (choices.tellOpening) for (gift in gifts) if (gift.toId == owner.id && !gift.deleted) {
        add(GiftNotice((if (gift.isAnswer) "answer:" else "opens:") + gift.id, afterQuiet(gift.unlockAt, zone, isQuiet), isAnswer = gift.isAnswer, from = Person(gift.fromId)))
    }
    if (choices.prepareDays > 0) for (day in days) {
        val prepared = gifts.any { it.fromId == owner.id && !it.deleted && !it.isAnswer && (day.person == null || it.toId == day.person.id) && it.unlockAt.atZone(zone).toLocalDate() == day.date }
        val at = day.date.minusDays(choices.prepareDays.toLong()).atTime(LocalTime.of(10, 0)).atZone(zone).toInstant()
        if (!prepared) add(GiftNotice("prepare:${day.occasion}:${day.person?.id.orEmpty()}:${day.date}", afterQuiet(at, zone, isQuiet), day))
    }
}.sortedBy { it.at }
