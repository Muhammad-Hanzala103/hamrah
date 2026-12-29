// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import app.hamrah.prayer.data.Symptom
import java.time.LocalDate

/**
 * How often [symptom] was logged [offset] days from a confirmed start. A negative offset is before it.
 * [asked] counts only starts with an answer on that very day; the others are [missing], never "no".
 */
data class Pattern(val symptom: Symptom, val offset: Int, val seen: Int, val asked: Int, val starts: Int) {
    val without get() = asked - seen
    val missing get() = starts - asked
}

/** One line of a chart: null where nobody answered. */
data class CycleDay(val offset: Int, val pain: Double?, val answers: Int)

/** What repeats in the own entries. It counts; it does not explain and does not predict. */
object CycleTrends {
    private const val NEEDED = 3
    private const val REPEATED = 2
    private val OFFSETS = -3..2

    /** An answer about symptoms: at least one of them, or an explicit "none of these". */
    fun isAnswered(day: DayLog) = day.symptoms.isNotEmpty() || day.noSymptoms

    fun patterns(data: CycleData): List<Pattern> {
        val starts = data.bleeds.map { it.startDate }.distinct()
        val days = data.days.associateBy { it.date }
        return Symptom.entries.mapNotNull { symptom ->
            OFFSETS.map { offset -> of(symptom, offset, starts, days) }.filter { it.asked >= NEEDED && it.seen >= REPEATED }
                // The clearest day of each symptom; with a draw the one with more answers, then the earlier one.
                .maxWithOrNull(compareBy({ it.seen.toDouble() / it.asked }, { it.asked }, { -it.offset }))
        }.sortedWith(compareByDescending<Pattern> { it.seen.toDouble() / it.asked }.thenByDescending { it.asked })
    }

    private fun of(symptom: Symptom, offset: Int, starts: List<LocalDate>, days: Map<LocalDate, DayLog>): Pattern {
        val answered = starts.mapNotNull { days[it.plusDays(offset.toLong())] }.filter(::isAnswered)
        return Pattern(symptom, offset, answered.count { symptom in it.symptoms }, answered.size, starts.size)
    }

    /** The mean pain around the start, over all entries, with how many answers stand behind it. */
    fun painAroundStart(data: CycleData): List<CycleDay> {
        val starts = data.bleeds.map { it.startDate }.distinct()
        val days = data.days.associateBy { it.date }
        return (-3..6).map { offset ->
            val answers = starts.mapNotNull { days[it.plusDays(offset.toLong())]?.pain }
            CycleDay(offset, answers.takeIf { it.isNotEmpty() }?.average(), answers.size)
        }
    }
}
