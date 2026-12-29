// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import app.hamrah.prayer.data.Symptom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a report for a doctor holds, and how it is divided into pages. All values are invented. */
class CycleReportTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private fun day(text: String) = LocalDate.parse(text)
    private fun at(text: String, hour: Int = 8) = day(text).atTime(hour, 0).atZone(zone).toInstant()
    private val now = at("2026-03-20", 20)

    private fun bleed(id: String, start: String, end: String?, unknown: Boolean = false, note: String = "") =
        Bleed(id, at(start), end?.let { at(it, 20) }, zone.id, endUnknown = unknown, note = note, updatedAt = Instant.EPOCH)

    private val data = CycleData(
        bleeds = listOf(
            bleed("1", "2025-05-02", "2025-05-06"), bleed("2", "2026-01-01", "2026-01-05", note = "written for me only"),
            bleed("3", "2026-01-29", null, unknown = true), bleed("4", "2026-02-28", "2026-03-04"),
        ),
        days = listOf(
            DayLog(day("2026-01-01"), pain = 0, symptoms = setOf(Symptom.HEADACHE), note = "private thought"),
            DayLog(day("2026-01-02"), pain = 6, noSymptoms = true, soaked = true),
            DayLog(day("2026-02-10"), temperature = 3650), DayLog(day("2026-02-11"), temperature = 3860, disturbed = setOf(Disturbance.ILLNESS)),
            DayLog(day("2026-02-12"), lh = LhResult.POSITIVE, lhAt = at("2026-02-12", 11)),
            DayLog(day("2025-05-03"), pain = 9),
        ),
        worship = listOf(WorshipSpan("w", "2", at("2026-01-01"), at("2026-01-05", 20), Worship.HAIZ, Instant.EPOCH)),
    )

    private fun report(months: Int = 6, parts: Set<ReportPart> = ReportChoice().parts) = CycleReport.of(data, ReportChoice(months, parts), now, zone)

    @Test
    fun `six months hold what was observed, with real hours and touched dates`() {
        val report = report()
        assertEquals(day("2025-09-21") to day("2026-03-20"), report.from to report.to)
        assertEquals(
            listOf(Episode(day("2026-01-01"), day("2026-01-05"), 108, 5, false), Episode(day("2026-01-29"), null, null, null, false), Episode(day("2026-02-28"), day("2026-03-04"), 108, 5, false)),
            report.episodes,
        )
        assertEquals("the long stretch without entries is marked, not hidden", listOf(244 to true, 28 to false, 30 to false), report.intervals.map { it.days to it.doubtful })
        assertEquals(listOf(5, 181, 1, 2), listOf(report.answeredDays, report.totalDays, report.soakedDays, report.symptomDays))
        assertEquals("zero pain is an answer", listOf(0, 6), report.pain.map { it.second })
        assertEquals(listOf(true, false), report.temperatures.map { it.third })
        assertEquals(at("2026-02-12", 11), report.strips.single().second)
    }

    @Test
    fun `twelve months reach further back`() {
        val report = report(12)
        assertEquals(day("2025-03-21"), report.from)
        assertEquals(4, report.episodes.size)
        assertEquals(365, report.totalDays)
        assertEquals(6, report.answeredDays)
    }

    @Test
    fun `notes and the estimate are only in it when chosen`() {
        val usual = report()
        assertTrue(usual.notes.isEmpty())
        assertNull(usual.estimate)
        assertTrue("prayer, fasting and private words never appear by themselves", listOf("private thought", "written for me", "HAIZ", "amina").none { it in "$usual" })
        val all = report(parts = ReportPart.entries.toSet())
        assertEquals(listOf("private thought", "written for me only"), all.notes.map { it.second }.sorted())
        assertTrue(report(parts = emptySet()).let { it.symptoms.isEmpty() && it.pain.isEmpty() && it.strips.isEmpty() && it.temperatures.isEmpty() })
    }

    @Test
    fun `nothing is empty and not zero`() {
        val report = CycleReport.of(CycleData(), ReportChoice(), now, zone)
        assertTrue(report.isEmpty)
        assertEquals(0, report.answeredDays)
    }

    @Test
    fun `pages lose nothing, repeat the heading of a table and leave no heading alone`() {
        val items = buildList {
            add(PageItem(30f))
            add(PageItem(20f, withNext = true))
            add(PageItem(10f, withNext = true))
            repeat(40) { add(PageItem(10f, head = 2)) }
            add(PageItem(20f, withNext = true))
            add(PageItem(50f))
        }
        val pages = paginate(items, 200f)
        pages.forEach { page -> assertTrue(page.sumOf { items[it].height.toDouble() } <= 200) }
        assertEquals("every piece in its order", items.indices.toList(), pages.flatten().filterIndexed { index, item -> item != 2 || pages.flatten().indexOf(2) == index })
        pages.drop(1).filter { page -> page.any { items[it].head == 2 } }.forEach { assertEquals("the heading comes first again", 2, it.first()) }
        assertTrue(pages.none { items[it.last()].withNext })
        assertEquals("something too tall still gets its page", listOf(listOf(0), listOf(1)), paginate(listOf(PageItem(500f), PageItem(10f)), 200f))
        assertEquals(listOf(emptyList<Int>()), paginate(emptyList(), 200f))
    }
}
