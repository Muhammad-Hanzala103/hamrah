// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

@file:UseSerializers(LocalDateSerializer::class)

package app.hamrah.prayer.data

import app.hamrah.prayer.secure.DeviceKey
import java.io.File
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/** One of the thirty paras of a [Khatm]: free, taken by [person], or read. */
@Serializable
data class KhatmPart(val part: Int, val person: String? = null, val done: Boolean = false)

/** One reading of the whole Quran, shared out among a group. */
@Serializable
data class Khatm(
    val id: String, val group: String, val title: String = "", val ends: LocalDate? = null,
    /** Who began it: they and the admins of the group may end it. */
    val by: String? = null,
    val parts: List<KhatmPart> = emptyList(),
) {
    val done get() = parts.count { it.done }
    val free get() = parts.count { it.person == null }
    val isComplete get() = parts.isNotEmpty() && parts.all { it.done }

    fun of(person: String?) = parts.filter { it.person != null && it.person == person }

    /** What to read next: the own paras that are not read yet. */
    fun openOf(person: String?) = of(person).filter { !it.done }.map { it.part }
}

/** What is counted together. Stored by name: never rename an entry. [steps] are the amounts added with one tap. */
@Serializable
enum class GoalKind(val steps: List<Int>, val suggestion: Long) {
    DUROOD(listOf(1, 10, 100), 10_000), ISTIGHFAR(listOf(1, 33, 100), 10_000), TASBIH(listOf(1, 33, 100), 10_000), KALIMA(listOf(1, 10, 100), 70_000),
    QURAN_PAGES(listOf(1, 5, 20), 604), NAFL(listOf(1, 2, 4), 100), FASTS(listOf(1), 30), OTHER(listOf(1, 10, 100), 1_000),
}

/** A number that a group reaches together. The server tells the sum and the own part, never who has added how much. */
@Serializable
data class Goal(
    val id: String, val group: String, val kind: GoalKind = GoalKind.OTHER, val title: String = "", val target: Long, val ends: LocalDate? = null,
    val by: String? = null, val total: Long = 0, val mine: Long = 0,
) {
    val progress get() = (total.toFloat() / target.coerceAtLeast(1)).coerceIn(0f, 1f)
    val isReached get() = total >= target
}

/** What the own groups do together. */
@Serializable
data class Projects(val khatms: List<Khatm> = emptyList(), val goals: List<Goal> = emptyList())

class ProjectStore(file: File, key: DeviceKey) : SealedState<Projects>(file, key, Projects.serializer(), Projects())
