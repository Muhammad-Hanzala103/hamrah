// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

@file:UseSerializers(LocalDateSerializer::class, InstantSerializer::class)

package app.hamrah.prayer.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/** Stored by name: never rename an entry. */
enum class Symptom { CRAMPS, HEADACHE, BACK_PAIN, TIRED, BLOATING, ACNE, NAUSEA, CRAVINGS, LOW_SPIRITS }

@Serializable
@Entity(tableName = "trip")
data class Trip(
    @PrimaryKey val id: String,
    val ownerId: String,
    val origin: String,
    val destination: String,
    val distanceKm: Int,
    val destinationIsHometown: Boolean,
    val plannedStayDays: Int,
    val departedAt: Instant,
    val arrivedAt: Instant?,
    val leftForReturnAt: Instant?,
    val returnedAt: Instant?,
    val updatedAt: Instant,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
    /** Whoever may see trips sees this one only while it is on. */
    val shared: Boolean = false,
    val plannedReturnAt: Instant? = null,
)

@Serializable
@Entity(tableName = "gift")
data class Gift(
    @PrimaryKey val id: String,
    val fromId: String,
    val toId: String,
    val title: String,
    val message: String,
    val link: String,
    val unlockAt: Instant,
    val updatedAt: Instant,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
    /** Encrypts the files; the server hands it to the receiver only once the gift is unlocked. */
    val fileKey: String = "",
    /** On the receiver's phone: whether the contents have arrived, not just the announcement. */
    val received: Boolean = false,
    /** Name of an [Occasion]; empty for none. */
    @ColumnInfo(defaultValue = "") val occasion: String = "",
    /** Names of a [GiftWrap] and a [GiftEffect]. */
    @ColumnInfo(defaultValue = "") val wrap: String = "",
    @ColumnInfo(defaultValue = "") val effect: String = "",
    /** One line that may be read before the gift opens. */
    @ColumnInfo(defaultValue = "") val hint: String = "",
    /** The receiver's app does not show it before its time. */
    @ColumnInfo(defaultValue = "0") val secret: Boolean = false,
    /** An answer is a small gift of its own that opens at once; this is the gift it belongs to. */
    @ColumnInfo(defaultValue = "") val replyTo: String = "",
)

/** Begun but without a title: it stays on the sender's phone. */
val Gift.isDraft: Boolean get() = title.isBlank()

/** On the receiver's phone: it was opened once, and stays open even while a late change is being fetched. */
val Gift.isOpened: Boolean get() = received || title.isNotBlank()

/** The sender may change everything until the moment it opens. */
fun Gift.canChange(now: Instant): Boolean = isDraft || now < unlockAt

@Serializable
@Entity(tableName = "gift_file", indices = [Index("giftId")])
data class GiftFile(
    @PrimaryKey val id: String,
    val giftId: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val updatedAt: Instant,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
)

@Serializable
@Entity(tableName = "health_day", indices = [Index("ownerId", "date")])
data class HealthDay(
    @PrimaryKey val id: String,
    val ownerId: String,
    val date: LocalDate,
    val waterGlasses: Int = 0,
    val sleepMinutes: Int = 0,
    val walkMinutes: Int = 0,
    val nailsCut: Boolean = false,
    val updatedAt: Instant,
    val pendingSync: Boolean = true,
    /** Names of [Care], separated by commas. */
    @ColumnInfo(defaultValue = "") val care: String = "",
    /** 0 stands for not entered, otherwise 1 (low) to 5 (very good). */
    @ColumnInfo(defaultValue = "0") val mood: Int = 0,
    @ColumnInfo(defaultValue = "0") val weightGrams: Int = 0,
    @ColumnInfo(defaultValue = "0") val steps: Int = 0,
    /** Further values as "NAME=number", separated by commas; see [Metric]. */
    @ColumnInfo(defaultValue = "") val metrics: String = "",
)

/** Values beside the basic ones. Stored by name: never rename an entry. [step] is one tap on plus or minus. */
enum class Metric(val step: Int, val start: Int, val most: Int, val forWomen: Boolean? = null) {
    EXERCISE(5, 0, 600), PULSE(1, 72, 220), SYSTOLIC(1, 120, 250), DIASTOLIC(1, 80, 150), SUGAR(5, 95, 600),
    FRUIT(1, 0, 20), PROTEIN(5, 0, 300), IRON(1, 0, 5, forWomen = true), CALCIUM(1, 0, 5, forWomen = true),
    FOLIC(1, 0, 5, forWomen = true), PUSHUPS(5, 0, 500, forWomen = false), SITUPS(5, 0, 500, forWomen = false),
    SCREEN_MINUTES(15, 0, 1440),
    ;

    /** What is only for one of them is not offered before the profile says so. */
    fun isFor(gender: Gender?) = forWomen == null || gender != null && forWomen == (gender == Gender.FEMALE)
}

/** Only what was entered; a missing value is not zero. */
fun HealthDay.metricMap(): Map<Metric, Int> = metrics.split(",").mapNotNull { part ->
    val metric = Metric.entries.firstOrNull { it.name == part.substringBefore("=") } ?: return@mapNotNull null
    part.substringAfter("=", "").toIntOrNull()?.let { metric to it }
}.toMap()

fun HealthDay.with(metric: Metric, value: Int?): HealthDay {
    val map = if (value == null) metricMap() - metric else metricMap() + (metric to value.coerceIn(0, metric.most))
    return copy(metrics = map.toSortedMap().entries.joinToString(",") { "${it.key.name}=${it.value}" })
}

/** A nafl prayer with a reason, or simply more of them. */
@Serializable
@Entity(tableName = "nafl", indices = [Index("ownerId", "date")])
data class Nafl(
    @PrimaryKey val id: String,
    val ownerId: String,
    val date: LocalDate,
    val kind: NaflKind,
    val rakats: Int,
    val prayedAt: Instant,
    val updatedAt: Instant,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
)

/** Complaints of everyday life. They have nothing to do with the private area. Stored by name: never rename an entry. */
enum class Ailment {
    HEADACHE, FEVER, COUGH, COLD, SORE_THROAT, STOMACH, NAUSEA, DIARRHOEA, BACK_PAIN, JOINT_PAIN, DIZZY, TIRED, ALLERGY, SKIN, EYES, TOOTH,
    SHORT_BREATH, CHEST, SLEEPLESS, STRESS, OTHER,
}

/** One complaint at one time. [severity] is 1 (mild) to 3 (strong). */
@Serializable
@Entity(tableName = "symptom", indices = [Index("ownerId", "date")])
data class SymptomEntry(
    @PrimaryKey val id: String,
    val ownerId: String,
    val date: LocalDate,
    val at: Instant,
    val kind: Ailment,
    val severity: Int,
    val note: String = "",
    val updatedAt: Instant,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
)

/** The daily list of cleanliness. Stored by name: never rename an entry. */
enum class Care { BRUSH_MORNING, BRUSH_NIGHT, TONGUE, MISWAK, BATH, PERFUME, CLEAN_CLOTHES }

/** Whether anything was entered that day. A missing value is not a zero. */
val HealthDay.hasValues: Boolean
    get() = waterGlasses > 0 || sleepMinutes > 0 || walkMinutes > 0 || steps > 0 || mood > 0 || weightGrams > 0 || nailsCut ||
        care.isNotEmpty() || metrics.isNotEmpty()

val HealthDay.careSet: Set<Care>
    get() = care.split(",").mapNotNull { name -> Care.entries.firstOrNull { it.name == name } }.toSet()

fun HealthDay.toggle(item: Care): HealthDay {
    val done = careSet
    return copy(care = (if (item in done) done - item else done + item).sorted().joinToString(",") { it.name })
}

/** Stored by name: never rename an entry. */
enum class FastKind {
    RAMADAN, MISSED, QAZA, NAFL,

    /** Not kept for a valid reason such as a journey or illness. It is owed like a missed one. */
    EXCUSED,
    ;

    val isOwed get() = this == MISSED || this == EXCUSED
}

/** One day of fasting, or of a fast that was missed. One row per person and day. */
@Serializable
@Entity(tableName = "fast", indices = [Index("ownerId", "date")])
data class Fast(
    @PrimaryKey val id: String,
    val ownerId: String,
    /** Null for the single row that holds how many fasts are owed from before the app: [count]. */
    val date: LocalDate?,
    val kind: FastKind,
    val count: Int = 1,
    val updatedAt: Instant,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
)

/** A recorded or picked audio file: a surah, or anything else with a [title]. */
@Serializable
@Entity(tableName = "recitation", indices = [Index("ownerId")])
data class Recitation(
    @PrimaryKey val id: String,
    val ownerId: String,
    val surah: Int?,
    val title: String,
    val durationMillis: Long,
    val recordedAt: Instant,
    /** Whoever may hear recitations hears this one only while it is on. */
    val shared: Boolean,
    val fileKey: String,
    val updatedAt: Instant,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
    /** Keeps a change of title or sharing from uploading the audio again. */
    val fileSent: Boolean = false,
)

@Dao
interface ModuleDao {
    @Query("SELECT * FROM trip WHERE ownerId = :ownerId AND deleted = 0 ORDER BY departedAt DESC")
    fun observeTrips(ownerId: String): Flow<List<Trip>>

    @Upsert suspend fun upsert(trip: Trip)

    @Query("SELECT * FROM gift WHERE deleted = 0 ORDER BY unlockAt")
    fun observeGifts(): Flow<List<Gift>>

    @Upsert suspend fun upsert(gift: Gift)

    @Query("SELECT * FROM gift_file WHERE deleted = 0")
    fun observeGiftFiles(): Flow<List<GiftFile>>

    @Upsert suspend fun upsert(file: GiftFile)

    @Query("SELECT * FROM health_day WHERE ownerId = :ownerId ORDER BY date DESC")
    fun observeHealth(ownerId: String): Flow<List<HealthDay>>

    @Upsert suspend fun upsert(day: HealthDay)

    @Query("SELECT * FROM fast WHERE ownerId = :ownerId AND deleted = 0")
    fun observeFasts(ownerId: String): Flow<List<Fast>>

    @Upsert suspend fun upsert(fast: Fast)

    @Query("SELECT * FROM nafl WHERE ownerId = :ownerId AND deleted = 0 ORDER BY prayedAt DESC")
    fun observeNafl(ownerId: String): Flow<List<Nafl>>

    @Upsert suspend fun upsert(nafl: Nafl)

    @Query("SELECT * FROM symptom WHERE ownerId = :ownerId AND deleted = 0 ORDER BY at DESC")
    fun observeSymptoms(ownerId: String): Flow<List<SymptomEntry>>

    @Upsert suspend fun upsert(symptom: SymptomEntry)

    @Query("SELECT * FROM recitation WHERE deleted = 0 ORDER BY recordedAt DESC")
    fun observeRecitations(): Flow<List<Recitation>>

    @Upsert suspend fun upsert(recitation: Recitation)

    @Query("SELECT * FROM qaza_debt WHERE ownerId = :ownerId AND deleted = 0")
    fun observeDebts(ownerId: String): Flow<List<QazaDebt>>

    @Upsert suspend fun upsert(debt: QazaDebt)

    @Query("SELECT * FROM hifz_part WHERE ownerId = :ownerId AND deleted = 0")
    fun observeHifz(ownerId: String): Flow<List<HifzPart>>

    @Upsert suspend fun upsert(part: HifzPart)
}
