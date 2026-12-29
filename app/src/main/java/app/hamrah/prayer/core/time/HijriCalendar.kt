// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core.time

import app.hamrah.prayer.core.Native
import java.time.DateTimeException
import java.time.LocalDate
import java.time.Month
import java.time.Period
import java.time.temporal.ChronoUnit

data class HijriDate(val year: Int, val month: Int, val day: Int)

/** How sure the day itself is, apart from the moon. */
enum class Surety {
    /** Fixed by the religion or agreed upon. */
    KNOWN,

    /** The best known day; the reports differ. */
    REPORTED,

    /** Only the month is handed down. The first of it stands for all of it. */
    MONTH,
}

/**
 * Found by month and day in every year to come, so nothing has to be entered again. Named as the topics in days.json.
 * [last] is the end of days that belong together, [marked] the ones that stand out in the calendar. [year] is the
 * year of the Hijrah of something that happened once; the others are kept anew every year. A [night] comes before its day.
 */
enum class IslamicDay(
    val month: Int, val day: Int, val last: Int = day, val marked: List<Int> = listOf(day), val year: Int? = null,
    val surety: Surety = Surety.KNOWN, val night: Boolean = false,
) {
    NEW_YEAR(1, 1),
    KHAYBAR(1, 1, last = 30, year = 7, surety = Surety.MONTH),
    URS_BABA_FARID(1, 5),
    ASHURA(1, 10),
    FALL_OF_BAGHDAD(2, 4, year = 656, surety = Surety.REPORTED),
    URS_DATA_SAHIB(2, 18, last = 20, marked = listOf(18, 19, 20)),
    URS_ALA_HAZRAT(2, 25),
    URS_MUJADDID(2, 28),
    URS_MEHR_ALI(2, 29),
    WISAL_HASAN(3, 5, year = 50, surety = Surety.REPORTED),
    HIJRAH(3, 8, year = 1, surety = Surety.REPORTED),
    EID_MILAD_UN_NABI(3, 12, surety = Surety.REPORTED),
    GYARVI_SHARIF(4, 11),
    MUTAH(5, 1, last = 30, year = 8, surety = Surety.MONTH),
    CONSTANTINOPLE(5, 20, year = 857),
    WISAL_ABU_BAKR(6, 22, year = 13),
    HABSHA(7, 1, last = 30, year = -8, surety = Surety.MONTH),
    TABUK(7, 1, last = 30, year = 9, surety = Surety.MONTH),
    URS_GHARIB_NAWAZ(7, 6),
    BIRTH_OF_ALI(7, 13, surety = Surety.REPORTED),
    QIBLA_CHANGED(7, 15, year = 2, surety = Surety.REPORTED),
    JAFAR_SADIQ(7, 15, year = 148, surety = Surety.REPORTED),
    SHAB_E_MERAJ(7, 27, surety = Surety.REPORTED, night = true),
    JERUSALEM(7, 27, year = 583),
    IMAM_ABU_HANIFA(8, 2, year = 150, surety = Surety.REPORTED),
    BIRTH_OF_HUSAIN(8, 5, year = 4, surety = Surety.REPORTED),
    SHAB_E_BARAT(8, 15, night = true),
    RAMADAN_BEGINS(9, 1, last = 30),
    FIRST_REVELATION(9, 1, last = 30, year = -13, surety = Surety.MONTH),
    WISAL_FATIMA(9, 3, year = 11, surety = Surety.REPORTED),
    WISAL_KHADIJA(9, 10, surety = Surety.REPORTED),
    BIRTH_OF_HASAN(9, 15, year = 3, surety = Surety.REPORTED),
    BATTLE_OF_BADR(9, 17, year = 2),
    WISAL_AISHA(9, 17, year = 58, surety = Surety.REPORTED),
    CONQUEST_OF_MAKKAH(9, 20, year = 8, surety = Surety.REPORTED),
    MARTYRDOM_OF_ALI(9, 21, year = 40, surety = Surety.REPORTED),
    LAYLAT_UL_QADR(9, 21, last = 29, marked = listOf(21, 23, 25, 27, 29), surety = Surety.REPORTED, night = true),
    PAKISTAN(9, 27, year = 1366),
    EID_UL_FITR(10, 1),
    SHAWWAL_FASTS(10, 2, last = 30),
    KHANDAQ(10, 1, last = 30, year = 5, surety = Surety.MONTH),
    BATTLE_OF_UHUD(10, 7, year = 3, surety = Surety.REPORTED),
    HUNAYN(10, 10, year = 8, surety = Surety.REPORTED),
    BIRTH_OF_BUKHARI(10, 13, year = 194),
    HUDAYBIYAH(11, 1, last = 30, year = 6, surety = Surety.MONTH),
    TEN_DAYS_BEGIN(12, 1, last = 10),
    HAJJ_BEGINS(12, 8, last = 13),
    DAY_OF_ARAFAH(12, 9),
    FAREWELL_SERMON(12, 9, year = 10),
    EID_UL_ADHA(12, 10),
    TASHREEQ(12, 11, last = 13),
    MARTYRDOM_OF_UTHMAN(12, 18, year = 35),
    MARTYRDOM_OF_UMAR(12, 26, year = 23, surety = Surety.REPORTED),
}

/** One time that a day comes round: from [start] to [end], the days themselves without the evening before. */
data class Occurrence(val day: IslamicDay, val start: LocalDate, val end: LocalDate) {
    fun isRunning(today: LocalDate) = today in start..end

    /** Whole days left, 0 when it has begun. */
    fun daysLeft(today: LocalDate): Int = maxOf(0, ChronoUnit.DAYS.between(today, start).toInt())

    /** Whole days since it was over; 0 while it lasts or lies ahead. */
    fun daysAgo(today: LocalDate): Int = maxOf(0, ChronoUnit.DAYS.between(end, today).toInt())

    fun isOver(today: LocalDate) = end < today

    /** The distance to a day behind in months of the common calendar and the days that remain. */
    fun monthsAgo(today: LocalDate): Pair<Int, Int> {
        if (end >= today) return 0 to 0
        val gone = Period.between(end, today)
        return gone.toTotalMonths().toInt() to gone.days
    }

    /** The same distance in months of the common calendar and the days that remain. */
    fun monthsLeft(today: LocalDate): Pair<Int, Int> {
        if (start <= today) return 0 to 0
        val left = Period.between(today, start)
        return left.toTotalMonths().toInt() to left.days
    }
}

object HijriCalendar {
    const val RAMADAN = 9

    /** Pakistan, India and Bangladesh usually start a month one day after the calendar of Umm al-Qura. */
    const val PAKISTAN_OFFSET_DAYS = -1

    /** The table of Umm al-Qura covers the years 1300 to 1600; the picker of days ends with these, too. */
    val FIRST: LocalDate = LocalDate.of(1900, 1, 1)
    val LAST: LocalDate = LocalDate.of(2100, 12, 31)

    /**
     * Hijri date of the daytime of [date]. The calendar is an estimate until the moon is sighted,
     * so [offsetDays] stays adjustable by the user.
     */
    fun of(date: LocalDate, offsetDays: Int = PAKISTAN_OFFSET_DAYS): HijriDate {
        val (year, month, day) = Native.hijriOf(date.toEpochDay() + offsetDays) ?: throw DateTimeException("The table of Umm al-Qura does not hold $date")
        return HijriDate(year, month, day)
    }

    /** The day of the common calendar; a 30th that the month does not have becomes its 29th. */
    fun dateOf(hijri: HijriDate, offsetDays: Int = PAKISTAN_OFFSET_DAYS): LocalDate {
        val day = minOf(hijri.day, monthLength(hijri.year, hijri.month))
        return LocalDate.ofEpochDay(Native.hijriDay(hijri.year, hijri.month, day) - offsetDays)
    }

    fun monthLength(year: Int, month: Int): Int = Native.hijriMonthLength(year, month)

    /** The same day some months earlier or later, for turning pages. */
    fun plusMonths(date: HijriDate, months: Int): HijriDate {
        val index = date.year * 12 + (date.month - 1) + months
        return HijriDate(Math.floorDiv(index, 12), Math.floorMod(index, 12) + 1, date.day)
    }

    /** What falls on a day. Days kept every year come before what happened once; of what only the month is known, no day is named. */
    fun specialDays(date: HijriDate): List<IslamicDay> =
        IslamicDay.entries.filter { it.month == date.month && date.day in it.marked && it.surety != Surety.MONTH }.sortedBy { it.year != null }

    fun specialDay(date: HijriDate): IslamicDay? = specialDays(date).firstOrNull()

    /** The Hijri years that can be looked up as a whole. */
    val YEARS = 1301..1599

    /** When a day falls in one Hijri year. */
    fun inYear(day: IslamicDay, year: Int, offsetDays: Int) =
        Occurrence(day, dateOf(HijriDate(year, day.month, day.day), offsetDays), dateOf(HijriDate(year, day.month, day.last), offsetDays))

    /** Everything of one Hijri year in its order. */
    fun year(year: Int, offsetDays: Int): List<Occurrence> =
        IslamicDay.entries.map { inYear(it, year, offsetDays) }.sortedWith(compareBy({ it.start }, { it.day.year != null }))

    /** The time a day comes round next, or the one that is going on. */
    fun next(day: IslamicDay, today: LocalDate, offsetDays: Int): Occurrence {
        val year = of(today, offsetDays).year
        return (year - 1..year + 1).map { inYear(day, it, offsetDays) }.first { it.end >= today }
    }

    /** The next time the Hijri day of [first] comes round after it, on [today] at the earliest. */
    fun anniversary(first: LocalDate, today: LocalDate, offsetDays: Int): LocalDate {
        val day = of(first, offsetDays)
        val from = maxOf(of(today, offsetDays).year - 1, day.year + 1)
        return generateSequence(from) { it + 1 }.map { dateOf(day.copy(year = it), offsetDays) }.first { it >= today }
    }

    /** Every special day once: what is going on, then what comes next. */
    fun upcoming(today: LocalDate, offsetDays: Int): List<Occurrence> =
        IslamicDay.entries.map { next(it, today, offsetDays) }.sortedWith(compareBy({ !it.isRunning(today) }, { it.start }, { it.day.year != null }))

    /** What happened once, oldest first. */
    val history: List<IslamicDay> = IslamicDay.entries.filter { it.year != null }.sortedBy { it.year!! * 1000 + it.month * 31 + it.day }

    /** The Ramadan of one Hijri year. */
    fun ramadanOf(year: Int, offsetDays: Int): List<LocalDate> {
        val first = dateOf(HijriDate(year, RAMADAN, 1), offsetDays)
        return List(monthLength(year, RAMADAN)) { first.plusDays(it.toLong()) }
    }

    /** The days of the present Ramadan, or of the next one. */
    fun ramadan(today: LocalDate, offsetDays: Int): List<LocalDate> {
        val found = next(IslamicDay.RAMADAN_BEGINS, today, offsetDays)
        return generateSequence(found.start) { it.plusDays(1) }.takeWhile { it <= found.end }.toList()
    }
}

/** Seasons as commonly reckoned on the Potohar plateau. */
enum class Season {
    SPRING, SUMMER, MONSOON, AUTUMN, WINTER;

    companion object {
        fun of(date: LocalDate): Season = when (date.month) {
            Month.MARCH, Month.APRIL -> SPRING
            Month.MAY, Month.JUNE -> SUMMER
            Month.JULY, Month.AUGUST, Month.SEPTEMBER -> MONSOON
            Month.OCTOBER, Month.NOVEMBER -> AUTUMN
            else -> WINTER
        }
    }
}
