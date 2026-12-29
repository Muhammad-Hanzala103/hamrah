// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HealthCourseTest {
    private val today = LocalDate.of(2026, 12, 26)
    private fun day(back: Long, edit: HealthDay.() -> HealthDay) = HealthDay("$back", "x", today.minusDays(back), updatedAt = Instant.EPOCH).edit()

    @Test
    fun `a day without a value is a gap and not a zero`() {
        val days = listOf(day(0) { copy(waterGlasses = 8) }, day(2) { copy(waterGlasses = 4) }, day(3) { copy(mood = 3) }, day(9) { copy(waterGlasses = 20) })
        val course = HealthCourse.of(days, Measure.Basic.WATER, today, 7)
        assertEquals(listOf(null, null, null, null, 4.0, null, 8.0), course.points.map { it.second })
        assertEquals(listOf(2, 7), listOf(course.entered, course.days))
        assertEquals("the gaps do not pull the average down", 6.0, course.mean!!, 0.0)
        assertEquals(4.0 to 8.0, course.lowest to course.highest)
    }

    @Test
    fun `an entered zero of a further value counts`() {
        val days = listOf(day(0) { with(Metric.FRUIT, 0) }, day(1) { with(Metric.FRUIT, 2) }, day(2) { with(Metric.PULSE, 70) })
        val course = HealthCourse.of(days, Measure.More(Metric.FRUIT), today, 7)
        assertEquals(2, course.entered)
        assertEquals(1.0, course.mean!!, 0.0)
        assertNull(HealthCourse.of(emptyList(), Measure.Basic.SLEEP, today, 30).mean)
    }

    @Test
    fun `units are those on the screen`() {
        val one = day(0) { copy(sleepMinutes = 450, weightGrams = 61_500) }
        assertEquals(7.5, Measure.Basic.SLEEP.of(one)!!, 0.0)
        assertEquals(61.5, Measure.Basic.WEIGHT.of(one)!!, 0.0)
    }
}
