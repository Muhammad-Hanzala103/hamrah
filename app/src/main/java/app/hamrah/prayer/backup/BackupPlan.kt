// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.backup

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Stored by name: never rename an entry. */
enum class BackupRhythm { OFF, HALF_DAY, DAILY, WEEKLY, MONTHLY }

object BackupPlan {
    /** At night, when the phone usually lies still. */
    val AT: LocalTime = LocalTime.of(3, 0)
    private val EARLY: Duration = Duration.ofMinutes(10)

    /**
     * When the next copy is planned; null for never. [last] is the last one that worked and [since]
     * the day the rhythm was chosen, which gives the day of the week or of the month. A month
     * without that day uses its last day: chosen on the 31st, the copies are made on 28 February,
     * 31 March and 30 April. Twice a day simply means twelve hours after the last one.
     */
    fun next(rhythm: BackupRhythm, last: Instant?, since: LocalDate, now: Instant, zone: ZoneId): Instant? {
        if (rhythm == BackupRhythm.OFF) return null
        // Without a copy, or with one "from the future" after the clock was set back, it is time now.
        if (last == null || last > now + Duration.ofDays(1)) return now
        if (rhythm == BackupRhythm.HALF_DAY) return last + Duration.ofHours(12)
        val day = last.atZone(zone).toLocalDate()
        val date = when (rhythm) {
            BackupRhythm.DAILY -> day.plusDays(1)
            BackupRhythm.WEEKLY -> day.with(TemporalAdjusters.next(since.dayOfWeek))
            else -> {
                fun inMonthOf(date: LocalDate) = date.withDayOfMonth(minOf(since.dayOfMonth, date.lengthOfMonth()))
                inMonthOf(day).takeIf { it > day } ?: inMonthOf(day.withDayOfMonth(1).plusMonths(1))
            }
        }
        return date.atTime(AT).atZone(zone).toInstant()
    }

    fun isDue(next: Instant?, now: Instant): Boolean = next != null && next <= now + EARLY
}

/** Why a copy did not work. Stored by name: never rename an entry. */
enum class BackupFailure {
    /** No connection to where the copy should go. It is tried again. */
    OFFLINE,

    PHONE_FULL,

    /** What arrived is not what was sent; it was removed again and the older copies stay. */
    DAMAGED,

    /** Copies of another installation are there, and nobody has decided about them yet. */
    OLDER_FOUND,

    /** This phone has no records, but the copies do. */
    NOTHING_HERE,

    /** The file or folder chosen by hand cannot be written to. */
    PLACE,
    OTHER,
    ;

    /** Goes away by itself, so the work is tried again. */
    val passes: Boolean get() = this == OFFLINE

    /** Only the owner can solve it. */
    val needsOwner: Boolean get() = this in setOf(PHONE_FULL, OLDER_FOUND, PLACE)
}