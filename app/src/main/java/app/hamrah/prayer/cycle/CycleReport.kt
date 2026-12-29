// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import app.hamrah.prayer.data.Symptom
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What a report for a doctor may contain. Bleeding and intervals are always in it. */
enum class ReportPart(val standard: Boolean = true) { SYMPTOMS, PAIN, STRIPS, TEMPERATURE, ESTIMATE(false), NOTES(false) }

data class ReportChoice(val months: Int = 6, val parts: Set<ReportPart> = ReportPart.entries.filterTo(mutableSetOf()) { it.standard })

/** One bleeding. [hours] is real elapsed time, [calendarDays] the dates it touched; both null without a known end. */
data class Episode(val start: LocalDate, val end: LocalDate?, val hours: Long?, val calendarDays: Int?, val ongoing: Boolean)

/** From one start to the next. A doubtful one may hide a missing entry. */
data class ReportInterval(val from: LocalDate, val to: LocalDate, val days: Int, val doubtful: Boolean)

/**
 * The observations of some months for a doctor, and apart from them the estimate if it was chosen.
 * There is no name in it, nothing about prayer or fasting and nothing of the other person.
 */
data class CycleReport(
    val from: LocalDate,
    val to: LocalDate,
    val choice: ReportChoice,
    val episodes: List<Episode>,
    val intervals: List<ReportInterval>,
    val answeredDays: Int,
    val totalDays: Int,
    /** Days with a pad or tampon full within an hour. */
    val soakedDays: Int,
    val symptoms: List<Pair<Symptom, Int>>,
    /** Days on which the question about symptoms was answered. */
    val symptomDays: Int,
    val pain: List<Pair<LocalDate, Int>>,
    val strips: List<Triple<LocalDate, Instant?, LhResult>>,
    /** The value in hundredths of a degree and whether it counts. */
    val temperatures: List<Triple<LocalDate, Int, Boolean>>,
    val estimate: Estimate?,
    val notes: List<Pair<LocalDate, String>>,
) {
    val isEmpty get() = episodes.isEmpty() && answeredDays == 0

    companion object {
        fun of(data: CycleData, choice: ReportChoice, now: Instant, zone: ZoneId): CycleReport {
            val to = now.atZone(zone).toLocalDate()
            val from = to.minusMonths(choice.months.toLong()).plusDays(1)
            val days = data.days.filter { it.date in from..to }.sortedBy { it.date }
            val bleeds = data.bleeds.filter { it.startDate <= to && it.lastDay(to) >= from }.sortedBy { it.start }
            fun <T> chosen(part: ReportPart, list: () -> List<T>): List<T> = if (part in choice.parts) list() else emptyList()
            val asked = days.filter(CycleTrends::isAnswered)
            val doubtful = CycleRules.gaps(data.bleeds).toSet()
            val starts = data.bleeds.map { it.startDate }.distinct().sorted()
            return CycleReport(
                from, to, choice,
                bleeds.map { entry ->
                    Episode(
                        entry.startDate, entry.endDate, entry.end?.let { Duration.between(entry.start, it).toHours() },
                        entry.endDate?.let { ChronoUnit.DAYS.between(entry.startDate, it).toInt() + 1 }, entry.isOpen,
                    )
                },
                // An interval belongs to the months in which it ended.
                starts.zipWithNext(::Gap).filter { it.to in from..to }.map { ReportInterval(it.from, it.to, it.days, it in doubtful) },
                days.size, ChronoUnit.DAYS.between(from, to).toInt() + 1, days.count { it.soaked == true },
                chosen(ReportPart.SYMPTOMS) { Symptom.entries.map { symptom -> symptom to asked.count { symptom in it.symptoms } }.filter { it.second > 0 }.sortedByDescending { it.second } },
                asked.size,
                chosen(ReportPart.PAIN) { days.mapNotNull { day -> day.pain?.let { day.date to it } } },
                chosen(ReportPart.STRIPS) { days.mapNotNull { day -> day.lh?.let { Triple(day.date, day.lhAt, it) } } },
                chosen(ReportPart.TEMPERATURE) { days.mapNotNull { day -> day.temperature?.let { Triple(day.date, it, CycleSignals.isUsable(day)) } } },
                if (ReportPart.ESTIMATE in choice.parts) CycleRules.expect(data) else null,
                chosen(ReportPart.NOTES) {
                    (days.filter { it.note.isNotBlank() }.map { it.date to it.note } + bleeds.filter { it.note.isNotBlank() }.map { it.startDate to it.note }).sortedBy { it.first }
                },
            )
        }
    }
}

/** One piece of a page. [head] is the heading of a table, which is written again on every page the table reaches. */
data class PageItem(val height: Float, val head: Int? = null, /** Never the last thing on a page. */ val withNext: Boolean = false)

/** Divides pieces into pages of [room] without losing, cutting or lonely headings. */
fun paginate(items: List<PageItem>, room: Float): List<List<Int>> {
    val pages = mutableListOf(mutableListOf<Int>())
    var used = 0f
    var index = 0
    while (index < items.size) {
        // What has to stay together: headings and the first piece after them.
        var last = index
        while (items[last].withNext && last < items.lastIndex) last++
        val block = index..last
        val height = block.sumOf { items[it].height.toDouble() }.toFloat()
        if (used + height > room && pages.last().isNotEmpty()) {
            pages += mutableListOf<Int>()
            used = 0f
            val head = items[index].head
            if (head != null && head !in block) {
                pages.last() += head
                used += items[head].height
            }
        }
        pages.last() += block
        used += height
        index = last + 1
    }
    return pages
}
