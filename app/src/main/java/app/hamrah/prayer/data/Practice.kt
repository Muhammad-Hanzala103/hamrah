// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

@file:UseSerializers(LocalDateSerializer::class, InstantSerializer::class)

package app.hamrah.prayer.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.hamrah.prayer.core.time.Prayer
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * Prayers owed from the time before the app, whose days nobody remembers: one row for each of the five and Witr.
 * What was missed since then stands as an entry of its own on its day.
 */
@Serializable
@Entity(tableName = "qaza_debt")
data class QazaDebt(
    @PrimaryKey val id: String,
    val ownerId: String,
    val prayer: Prayer,
    val owed: Int,
    val madeUp: Int = 0,
    /** The last day on which some were made up, and how many on it. */
    val lastDay: LocalDate? = null,
    val lastCount: Int = 0,
    val updatedAt: Instant,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
) {
    val left get() = (owed - madeUp).coerceAtLeast(0)

    fun on(day: LocalDate) = if (day == lastDay) lastCount else 0

    /** [count] more on [day], or fewer when it is negative; never more than are owed. */
    fun plus(count: Int, day: LocalDate): QazaDebt {
        val now = (madeUp + count).coerceIn(0, maxOf(owed, madeUp))
        return copy(madeUp = now, lastDay = day, lastCount = (on(day) + now - madeUp).coerceAtLeast(0))
    }

    companion object {
        fun idOf(ownerId: String, prayer: Prayer) = "${ownerId}_${prayer.name}"
    }
}

/** How many of the prayers of a time were missed, as far as somebody can still say. */
enum class MissedShare(val percent: Int) { NONE(0), SOME(25), HALF(50), MOST(75), ALL(100) }

/** Sums about prayers to be made up. They follow from what the owner says; the app decides nothing about it. */
object QazaPlan {
    val prayers = Prayer.entries.filter { it.hasQaza }

    /** Days from [from] up to, but without, [until]. Of every thirty, [without] are left out: days on which no prayer was due. */
    fun days(from: LocalDate, until: LocalDate, without: Int = 0): Int {
        val all = ChronoUnit.DAYS.between(from, until).coerceIn(0, 100L * 366)
        return (all - all * without.coerceIn(0, 15) / 30).toInt()
    }

    /** Rounded up, to be on the safe side. */
    fun missed(days: Int, share: MissedShare): Int = (days * share.percent + 99) / 100

    /** The day on which the last one is made up, when [perDay] are prayed from [today] on. */
    fun end(left: Int, perDay: Int, today: LocalDate): LocalDate? =
        if (left <= 0 || perDay <= 0) null else today.plusDays((left - 1L) / perDay)

    /** Of which prayer the most are left; so all of them come to an end together. */
    fun next(debts: List<QazaDebt>): QazaDebt? = debts.filter { it.left > 0 }.sortedBy { it.prayer.ordinal }.maxByOrNull { it.left }
}

/** A few verses learned by heart, which come up again after longer and longer pauses. */
@Serializable
@Entity(tableName = "hifz_part", indices = [Index("ownerId")])
data class HifzPart(
    @PrimaryKey val id: String,
    val ownerId: String,
    val surah: Int,
    val fromAyah: Int,
    val toAyah: Int,
    val addedOn: LocalDate,
    val dueOn: LocalDate,
    /** How many times in a row it went well; it decides the next pause, see [Hifz.PAUSES]. */
    val step: Int = 0,
    val lastOn: LocalDate? = null,
    val reviews: Int = 0,
    val updatedAt: Instant,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
) {
    val size get() = toAyah - fromAyah + 1
    val first get() = AyahRef(surah, fromAyah)
}

/** How a repetition went, by the word of whoever recited. */
enum class HifzGrade { FORGOTTEN, MISTAKES, WELL }

object Hifz {
    /** Days until the next repetition after one, two, three ... good ones in a row. */
    val PAUSES = listOf(1, 3, 7, 14, 30, 60, 90)

    /** From here on it counts as firm: it has lasted for a month. */
    private const val FIRM = 5

    fun isFirm(part: HifzPart) = part.step >= FIRM

    /** Going over it before its day is good, but says nothing about how long it lasts. */
    fun reviewed(part: HifzPart, grade: HifzGrade, today: LocalDate): HifzPart {
        val step = when (grade) {
            HifzGrade.FORGOTTEN -> 0
            HifzGrade.MISTAKES -> (part.step - 1).coerceAtLeast(1)
            HifzGrade.WELL -> if (today < part.dueOn) part.step.coerceAtLeast(1) else part.step + 1
        }.coerceAtMost(PAUSES.size)
        val pause = PAUSES[(step - 1).coerceAtLeast(0)]
        return part.copy(step = step, lastOn = today, dueOn = today.plusDays(pause.toLong()), reviews = part.reviews + 1)
    }

    /** What is to be recited on [today], what waits longest first. */
    fun due(parts: List<HifzPart>, today: LocalDate): List<HifzPart> =
        parts.filter { it.dueOn <= today }.sortedWith(compareBy({ it.dueOn }, { it.surah }, { it.fromAyah }))

    /** [from] to [to] in pieces of [size] verses. A last piece of one verse goes with the one before. */
    fun pieces(from: Int, to: Int, size: Int): List<IntRange> {
        val all = (from..to).chunked(size.coerceAtLeast(1)).map { it.first()..it.last() }
        return if (all.size > 1 && size > 1 && all.last().first == all.last().last) all.dropLast(2) + listOf(all[all.size - 2].first..to) else all
    }

    /** How many different verses the parts hold; parts may overlap. */
    fun verses(parts: List<HifzPart>): Int = parts.groupBy { it.surah }.values.sumOf { ofSurah -> ofSurah.flatMapTo(mutableSetOf()) { it.fromAyah..it.toAyah }.size }

    /** How many parts were recited on [day] and not again since. */
    fun recitedOn(parts: List<HifzPart>, day: LocalDate): Int = parts.count { it.lastOn == day }
}
