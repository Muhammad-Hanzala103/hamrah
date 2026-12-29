// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

@file:UseSerializers(LocalDateSerializer::class, InstantSerializer::class)

package app.hamrah.prayer.cycle

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import app.hamrah.prayer.data.InstantSerializer
import app.hamrah.prayer.data.LocalDateSerializer
import app.hamrah.prayer.data.Symptom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

// Everything here exists only on the phone of its owner, encrypted with a key that opens with her PIN or fingerprint.

/** One line of the encrypted table. Neither the id nor the row says what kind of record it is. */
@Entity(tableName = "private_record")
data class PrivateRecord(@PrimaryKey val id: String, val sealed: String)

@Dao
interface PrivateDao {
    @Query("SELECT * FROM private_record")
    suspend fun all(): List<PrivateRecord>

    @Upsert
    suspend fun put(rows: List<PrivateRecord>)

    @Query("DELETE FROM private_record WHERE id IN (:ids)")
    suspend fun remove(ids: List<String>)

    @Query("DELETE FROM private_record")
    suspend fun clear()

    @Transaction
    suspend fun change(put: List<PrivateRecord>, remove: List<String>) {
        put(put)
        remove(remove)
    }
}

@Serializable
sealed interface PrivateItem {
    val updatedAt: Instant
}

/** What was observed: bleeding from [start] to [end]. It says nothing about prayer. */
@Serializable
@SerialName("bleed")
data class Bleed(
    val id: String,
    val start: Instant,
    val end: Instant?,
    /** Where it was entered, so that a later trip does not move it to another day. */
    val zone: String,
    val revision: Int = 1,
    val note: String = "",
    /** An old entry whose end nobody remembers. It is over, but its length counts nowhere. */
    val endUnknown: Boolean = false,
    override val updatedAt: Instant,
) : PrivateItem {
    val isOpen: Boolean get() = end == null && !endUnknown

    /** Until when it is known to last; an unknown end counts as the first day only. */
    val knownEnd: Instant? get() = end ?: if (endUnknown) start.plusSeconds(3600) else null
    val startDate: LocalDate get() = start.atZone(ZoneId.of(zone)).toLocalDate()

    /** The last day it touches as far as anybody knows. */
    fun lastDay(today: LocalDate): LocalDate = endDate ?: if (endUnknown) startDate else today
    val endDate: LocalDate? get() = end?.atZone(ZoneId.of(zone))?.toLocalDate()
}

/** One day's answers. Null is "not answered", which is different from zero. */
@Serializable
@SerialName("day")
data class DayLog(
    val date: LocalDate,
    /** 0 none, 1 spotting, 2 light, 3 medium, 4 strong. */
    val flow: Int? = null,
    /** 0 to 10. */
    val pain: Int? = null,
    /** 1 to 5. */
    val mood: Int? = null,
    val symptoms: Set<Symptom> = emptySet(),
    /** She answered that none of them was there, which is different from no answer. */
    val noSymptoms: Boolean = false,
    val note: String = "",
    /** Whether a pad or tampon was full within an hour, and for how many hours in a row. */
    val soaked: Boolean? = null,
    val soakedHours: Int? = null,
    val signs: Set<Sign> = emptySet(),
    /** Body temperature after waking, in hundredths of a degree Celsius. */
    val temperature: Int? = null,
    /** Pads or tampons used. */
    val pads: Int? = null,
    val medicine: String = "",
    /** Result of an LH strip, and when it was read. Null is "not tested", never "negative". */
    val lh: LhResult? = null,
    val lhAt: Instant? = null,
    /** What can make a temperature unreliable. */
    val disturbed: Set<Disturbance> = emptySet(),
    override val updatedAt: Instant = Instant.EPOCH,
) : PrivateItem {
    val isEmpty get() = copy(updatedAt = Instant.EPOCH) == DayLog(date)
}

/** Stored by name: never rename an entry. */
enum class LhResult { NEGATIVE, POSITIVE, UNCLEAR }

/** Stored by name: never rename an entry. */
enum class Disturbance { ILLNESS, SHORT_SLEEP, LATE_READING, MEDICINE, TRAVEL }

enum class SignGroup { FEELING, BODY, DIGESTION, SKIN, BLOOD, DISCHARGE, HELPED }

/** What else a day can be described with. Stored by name: never rename an entry. */
enum class Sign(val group: SignGroup) {
    HAPPY(SignGroup.FEELING), CALM(SignGroup.FEELING), ENERGETIC(SignGroup.FEELING), SENSITIVE(SignGroup.FEELING),
    IRRITABLE(SignGroup.FEELING), ANXIOUS(SignGroup.FEELING), SAD(SignGroup.FEELING), UNFOCUSED(SignGroup.FEELING),
    BREAST_TENDER(SignGroup.BODY), LEG_PAIN(SignGroup.BODY), JOINT_PAIN(SignGroup.BODY), DIZZY(SignGroup.BODY),
    FEVER(SignGroup.BODY), HOT_FLUSH(SignGroup.BODY), CHILLS(SignGroup.BODY), SWELLING(SignGroup.BODY), INSOMNIA(SignGroup.BODY),
    CONSTIPATION(SignGroup.DIGESTION), DIARRHOEA(SignGroup.DIGESTION), GAS(SignGroup.DIGESTION), HUNGRY(SignGroup.DIGESTION),
    NO_APPETITE(SignGroup.DIGESTION),
    OILY_SKIN(SignGroup.SKIN), DRY_SKIN(SignGroup.SKIN), HAIR_FALL(SignGroup.SKIN),
    CLOTS(SignGroup.BLOOD), BRIGHT_RED(SignGroup.BLOOD), DARK_RED(SignGroup.BLOOD), BROWN(SignGroup.BLOOD),
    NO_DISCHARGE(SignGroup.DISCHARGE), STICKY(SignGroup.DISCHARGE), CREAMY(SignGroup.DISCHARGE), WATERY(SignGroup.DISCHARGE),
    EGG_WHITE(SignGroup.DISCHARGE), UNUSUAL(SignGroup.DISCHARGE),
    PAINKILLER(SignGroup.HELPED), WARMTH(SignGroup.HELPED), REST(SignGroup.HELPED), MOVEMENT(SignGroup.HELPED), WARM_DRINK(SignGroup.HELPED),
}

/** Stored by name: never rename an entry. */
enum class Worship {
    /** She paused prayer herself; nobody has judged it yet. */
    PAUSED,

    /** Confirmed as haiz by herself, after asking if needed. */
    HAIZ,

    /** Confirmed as istihaza: prayer is due. */
    ISTIHAZA,

    /** Still to be asked about. Prayer goes on, and nothing counts as missed. */
    UNRESOLVED,
    ;

    /** No reminders. */
    val isQuiet get() = this == PAUSED || this == HAIZ
}

/** What she decided about prayer for one stretch of time; several may belong to one [Bleed]. */
@Serializable
@SerialName("worship")
data class WorshipSpan(
    val id: String,
    val bleedId: String?,
    val from: Instant,
    val to: Instant?,
    val status: Worship,
    override val updatedAt: Instant,
) : PrivateItem {
    operator fun contains(at: Instant) = at >= from && (to == null || at < to)
}

/** Stored by name: never rename an entry. */
enum class LifeStage { FIRST_YEARS, ADULT }

/** Choices, and what was already settled about the fasts of Ramadan. There is one of these. */
@Serializable
@SerialName("extras")
data class CycleExtras(
    val remindTwoDays: Boolean = false,
    val remindThreeDays: Boolean = false,
    /** Minutes after midnight. */
    val remindAt: Int = 10 * 60,
    val quietFrom: Int = 22 * 60,
    val quietTo: Int = 7 * 60,
    /** True for missed, false for kept, on days only partly inside a pause. */
    val fastAnswers: Map<@Serializable(LocalDateSerializer::class) LocalDate, Boolean> = emptyMap(),
    /** Fasts entered by the app itself, so that a correction can take them back. */
    val enteredFasts: Set<LocalDate> = emptySet(),
    /** What she says is usual, for as long as there are too few entries to tell. */
    val usualCycle: Int? = null,
    val usualLength: Int? = null,
    /** Whether strips and morning temperatures are asked for; null until she was asked. */
    val trackSignals: Boolean? = null,
    /** Told by herself if she wants to; it only chooses which reference is shown first. */
    val lifeStage: LifeStage? = null,
    /** Opens her recovery copies. It exists only in here and where she wrote it down. */
    val copyCode: String? = null,
    override val updatedAt: Instant = Instant.EPOCH,
) : PrivateItem

data class CycleData(
    val bleeds: List<Bleed> = emptyList(),
    val days: List<DayLog> = emptyList(),
    val worship: List<WorshipSpan> = emptyList(),
    val extras: CycleExtras = CycleExtras(),
) {
    val active: Bleed? get() = bleeds.firstOrNull { it.isOpen }

    /** The stretch in which prayer is paused at the moment. */
    val openPause: WorshipSpan? get() = worship.firstOrNull { it.to == null && it.status.isQuiet }

    /** Every record with a name that is unique within the table. */
    fun items(): Map<String, PrivateItem> = buildMap {
        bleeds.forEach { put("bleed/${it.id}", it) }
        days.forEach { put("day/${it.date}", it) }
        worship.forEach { put("worship/${it.id}", it) }
        if (extras != CycleExtras()) put("extras", extras)
    }

    companion object {
        fun of(items: Collection<PrivateItem>) = CycleData(
            bleeds = items.filterIsInstance<Bleed>().sortedByDescending { it.start },
            days = items.filterIsInstance<DayLog>().sortedByDescending { it.date },
            worship = items.filterIsInstance<WorshipSpan>().sortedByDescending { it.from },
            extras = items.filterIsInstance<CycleExtras>().firstOrNull() ?: CycleExtras(),
        )
    }
}