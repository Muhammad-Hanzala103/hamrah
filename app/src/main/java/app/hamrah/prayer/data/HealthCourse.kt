// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.time.LocalDate

/** A value of the day that can be followed over time. */
sealed interface Measure {
    /** Null when nothing was entered. The basic values store "not entered" as zero, the others not at all. */
    fun of(day: HealthDay): Double?

    enum class Basic(private val read: (HealthDay) -> Int, private val divisor: Int = 1) : Measure {
        WATER(HealthDay::waterGlasses), SLEEP(HealthDay::sleepMinutes, 60), WALK(HealthDay::walkMinutes), STEPS(HealthDay::steps),
        MOOD(HealthDay::mood), WEIGHT(HealthDay::weightGrams, 1000);

        override fun of(day: HealthDay) = read(day).takeIf { it > 0 }?.let { it / divisor.toDouble() }
    }

    data class More(val metric: Metric) : Measure {
        override fun of(day: HealthDay) = day.metricMap()[metric]?.toDouble()
    }
}

/** The days up to [to], one entry each, with a gap where nothing was entered. */
data class HealthCourse(val points: List<Pair<LocalDate, Double?>>) {
    private val known = points.mapNotNull { it.second }
    val entered get() = known.size
    val days get() = points.size
    val mean get() = known.takeIf { it.isNotEmpty() }?.average()
    val lowest get() = known.minOrNull()
    val highest get() = known.maxOrNull()

    companion object {
        fun of(all: List<HealthDay>, measure: Measure, to: LocalDate, days: Int): HealthCourse {
            val byDate = all.associateBy { it.date }
            return HealthCourse((days - 1L downTo 0L).map { back -> to.minusDays(back).let { it to byDate[it]?.let(measure::of) } })
        }
    }
}
