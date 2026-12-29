// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

@file:UseSerializers(LocalDateSerializer::class, InstantSerializer::class)

package app.hamrah.prayer.sync

import app.hamrah.prayer.data.Gender
import app.hamrah.prayer.data.InstantSerializer
import app.hamrah.prayer.data.LocalDateSerializer
import app.hamrah.prayer.data.Relation
import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/** What can be shared, each on its own. Stored by name: never rename an entry. */
@Serializable
enum class ShareCategory(
    /** Shown on the other phone only shortly after the server confirmed that it still may be. */
    val sensitive: Boolean = false,
) {
    PROFILE, SCHEDULE, PRAYERS, FASTS, STREAKS, TRIPS, RECITATIONS, HEALTH(true), SYMPTOMS(true), CYCLE(true),
    ;

    fun isFor(gender: Gender?) = this != CYCLE || gender == Gender.FEMALE
    val fields: List<ShareField> get() = ShareField.entries.filter { it.category == this }

    /** Which kinds of sharing make sense here. */
    val modes: List<ShareMode>
        get() = ShareMode.entries.filter { mode ->
            when (mode) {
                ShareMode.OFF, ShareMode.CUSTOM, ShareMode.FULL -> true
                ShareMode.STATUS -> fields.any { it.isStatus }
                ShareMode.SUMMARY -> fields.any { it.sums }
            }
        }
}

/** Stored by name: never rename an entry. */
@Serializable
enum class ShareMode { OFF, STATUS, SUMMARY, CUSTOM, FULL }

/** A recorded fact, something the app only estimates, or the owner's own words. */
enum class ShareKind { FACT, ESTIMATE, NOTE }

/** Stored by name: never rename an entry. A field added later is off for everybody until its owner turns it on. */
@Serializable
enum class ShareField(val category: ShareCategory, val isStatus: Boolean = false, val sums: Boolean = false, val kind: ShareKind = ShareKind.FACT) {
    NAME(ShareCategory.PROFILE), ABOUT(ShareCategory.PROFILE, kind = ShareKind.NOTE), BIRTH_DATE(ShareCategory.PROFILE), AGE(ShareCategory.PROFILE),
    HEIGHT(ShareCategory.PROFILE),

    PRAYER_TIMES(ShareCategory.SCHEDULE), JAMAAT_TIMES(ShareCategory.SCHEDULE),

    PRAYERS_TODAY(ShareCategory.PRAYERS, isStatus = true), PRAYERS_ON_TIME(ShareCategory.PRAYERS, sums = true),
    PRAYERS_MADE_UP(ShareCategory.PRAYERS, sums = true), PRAYERS_OWED(ShareCategory.PRAYERS, sums = true),
    PRAYER_STATE(ShareCategory.PRAYERS), PRAYER_HOURS(ShareCategory.PRAYERS), WITR(ShareCategory.PRAYERS), NAFL(ShareCategory.PRAYERS),

    FAST_TODAY(ShareCategory.FASTS, isStatus = true), FASTS_KEPT(ShareCategory.FASTS, sums = true), FAST_DAYS(ShareCategory.FASTS),
    FASTS_OWED(ShareCategory.FASTS, sums = true),

    STREAK_NOW(ShareCategory.STREAKS, isStatus = true), STREAK_BEST(ShareCategory.STREAKS), STREAK_GOAL(ShareCategory.STREAKS),

    /** Only the ones their owner marked for it. */
    TRIP_LIST(ShareCategory.TRIPS), RECITATION_LIST(ShareCategory.RECITATIONS),

    HEALTH_TODAY(ShareCategory.HEALTH, isStatus = true),
    WATER(ShareCategory.HEALTH, sums = true), SLEEP(ShareCategory.HEALTH, sums = true), WALK(ShareCategory.HEALTH, sums = true),
    STEPS(ShareCategory.HEALTH, sums = true), MOOD(ShareCategory.HEALTH, sums = true), CARE(ShareCategory.HEALTH),
    WEIGHT(ShareCategory.HEALTH, sums = true), PULSE(ShareCategory.HEALTH, sums = true), BLOOD_PRESSURE(ShareCategory.HEALTH, sums = true),
    SUGAR(ShareCategory.HEALTH, sums = true), EXERCISE(ShareCategory.HEALTH, sums = true), FOOD(ShareCategory.HEALTH), SCREEN(ShareCategory.HEALTH, sums = true),

    SYMPTOM_TODAY(ShareCategory.SYMPTOMS, isStatus = true), SYMPTOM_NAMES(ShareCategory.SYMPTOMS), SYMPTOM_SEVERITY(ShareCategory.SYMPTOMS),
    SYMPTOM_NOTES(ShareCategory.SYMPTOMS, kind = ShareKind.NOTE),

    CYCLE_STATUS(ShareCategory.CYCLE, isStatus = true), CYCLE_DATES(ShareCategory.CYCLE), CYCLE_DAY(ShareCategory.CYCLE),
    CYCLE_PHASE(ShareCategory.CYCLE, kind = ShareKind.ESTIMATE), CYCLE_PREDICTION(ShareCategory.CYCLE, kind = ShareKind.ESTIMATE),
    CYCLE_SYMPTOMS(ShareCategory.CYCLE), CYCLE_PAIN(ShareCategory.CYCLE), CYCLE_MOOD(ShareCategory.CYCLE), CYCLE_FLOW(ShareCategory.CYCLE),
    CYCLE_NOTES(ShareCategory.CYCLE, kind = ShareKind.NOTE), CYCLE_LH(ShareCategory.CYCLE), CYCLE_TEMPERATURE(ShareCategory.CYCLE),
}

/**
 * What one owner allows one other person to see of one category. [fields] holds exactly what was
 * chosen, also in [ShareMode.FULL], so that nothing new is ever added by an update.
 */
@Serializable
data class Grant(
    val mode: ShareMode = ShareMode.OFF,
    val fields: Set<ShareField> = emptySet(),
    /** How many days back it reaches. */
    val days: Int = 30,
    /** The moment it ends by itself. */
    val until: Instant? = null,
    /** Raised with every change. The server never takes an older one over a newer one. */
    val version: Int = 0,
) {
    fun isOn(now: Instant) = mode != ShareMode.OFF && allowed.isNotEmpty() && (until == null || until > now)

    /** Never more than the mode covers. */
    val allowed: Set<ShareField>
        get() = when (mode) {
            ShareMode.OFF -> emptySet()
            ShareMode.STATUS -> fields.filterTo(mutableSetOf()) { it.isStatus }
            ShareMode.SUMMARY -> fields.filterTo(mutableSetOf()) { it.sums }
            ShareMode.CUSTOM, ShareMode.FULL -> fields
        }

    fun stopped() = copy(mode = ShareMode.OFF, fields = emptySet(), until = null)

    companion object {
        val DAYS = listOf(1, 7, 30, 90, 365)

        /** Everything of [category], as far back as it goes. */
        fun everything(category: ShareCategory) = Grant(ShareMode.FULL, category.fields.toSet(), DAYS.last())

        /**
         * What the app offers to share with somebody who is [relation] to the owner. It is only an offer: nothing goes out
         * before the owner has confirmed it, and nothing of health or the private area is ever in it.
         */
        fun proposal(relation: Relation): Map<ShareCategory, Grant> {
            val prayers = Grant(ShareMode.CUSTOM, setOf(ShareField.PRAYERS_TODAY, ShareField.PRAYER_STATE, ShareField.WITR), days = 30)
            val fasts = Grant(ShareMode.CUSTOM, setOf(ShareField.FAST_TODAY, ShareField.FASTS_KEPT, ShareField.FAST_DAYS), days = 30)
            val streak = Grant(ShareMode.STATUS, setOf(ShareField.STREAK_NOW), days = 1)
            val name = Grant(ShareMode.CUSTOM, setOf(ShareField.NAME, ShareField.BIRTH_DATE), days = 1)
            return when (relation) {
                Relation.SPOUSE -> mapOf(ShareCategory.PROFILE to name, ShareCategory.PRAYERS to prayers, ShareCategory.FASTS to fasts, ShareCategory.STREAKS to streak)
                Relation.PARENT, Relation.CHILD -> mapOf(ShareCategory.PROFILE to name, ShareCategory.PRAYERS to prayers, ShareCategory.STREAKS to streak)
                Relation.SIBLING, Relation.FRIEND -> mapOf(ShareCategory.STREAKS to streak)
                Relation.OTHER -> emptyMap()
            }
        }

        /** What a person starts from after choosing [mode]: nothing, except where the mode leaves no choice. */
        fun fieldsFor(category: ShareCategory, mode: ShareMode, before: Set<ShareField>): Set<ShareField> = when (mode) {
            ShareMode.OFF -> emptySet()
            ShareMode.STATUS -> category.fields.filterTo(mutableSetOf()) { it.isStatus }
            ShareMode.SUMMARY -> before.filterTo(mutableSetOf()) { it.sums }
            ShareMode.CUSTOM -> before
            ShareMode.FULL -> category.fields.toSet()
        }
    }
}

/**
 * The part of a category that leaves the phone. It holds only what [fields] names: single [values],
 * and [days] with the values of one day each. The other phone adds the words in its own language.
 */
@Serializable
data class SharedPart(
    val category: ShareCategory,
    val version: Int,
    val mode: ShareMode,
    val fields: Set<ShareField>,
    val from: LocalDate,
    val to: LocalDate,
    val values: Map<ShareField, String> = emptyMap(),
    val days: Map<LocalDate, Map<ShareField, String>> = emptyMap(),
    val until: Instant? = null,
) {
    val isEmpty get() = values.isEmpty() && days.isEmpty()

    /** Made smaller once more before it is sent: an old preparation must not say more than is allowed now. */
    fun within(grant: Grant, today: LocalDate): SharedPart {
        val first = maxOf(from, today.minusDays(grant.days - 1L))
        return copy(
            version = grant.version, mode = grant.mode, fields = grant.allowed, from = first, until = grant.until,
            values = values.filterKeys { it in grant.allowed },
            days = days.filterKeys { it >= first }.mapValues { (_, day) -> day.filterKeys { it in grant.allowed } }.filterValues { it.isNotEmpty() },
        )
    }
}