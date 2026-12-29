// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

@file:UseSerializers(LocalDateSerializer::class, InstantSerializer::class)

package app.hamrah.prayer.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import app.hamrah.prayer.core.time.Prayer
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/** Stored by name: never rename an entry. */
enum class PrayerStatus { ADA, QAZA_DUE, QAZA_DONE }

/** Where an entry was made. Stored by name: never rename an entry. */
enum class LogSource { APP, WIDGET, NOTIFICATION, LATER }

/**
 * One prayer of one person on one day. The id is derived from those three values, so the same
 * prayer logged twice, or on two devices, is always the same row.
 */
@Serializable
@Entity(tableName = "prayer_entry", indices = [Index("ownerId", "date")])
data class PrayerEntry(
    @PrimaryKey val id: String,
    val ownerId: String,
    val date: LocalDate,
    val prayer: Prayer,
    val status: PrayerStatus,
    val prayedAt: Instant?,
    val updatedAt: Instant,
    /** Deletions are kept as markers so that sync can pass them on. */
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
    /** The time zone the phone was in, and the time of the prayer as it was calculated then. */
    val zone: String? = null,
    val windowStart: Instant? = null,
    val windowEnd: Instant? = null,
    val source: LogSource? = null,
) {
    companion object {
        fun idOf(ownerId: String, date: LocalDate, prayer: Prayer) = "${ownerId}_${date}_${prayer.name}"
    }
}

@Dao
interface PrayerDao {
    @Query("SELECT * FROM prayer_entry WHERE id = :id")
    suspend fun find(id: String): PrayerEntry?

    @Query("SELECT * FROM prayer_entry WHERE ownerId = :ownerId AND date >= :from AND date <= :to AND deleted = 0")
    fun observeRange(ownerId: String, from: LocalDate, to: LocalDate): Flow<List<PrayerEntry>>

    @Query("SELECT * FROM prayer_entry WHERE ownerId = :ownerId AND deleted = 0 ORDER BY date DESC")
    fun observeAll(ownerId: String): Flow<List<PrayerEntry>>

    @Upsert
    suspend fun upsert(entry: PrayerEntry)
}

/** Whole tables, deletion markers included, for backup and restore. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM prayer_entry") suspend fun prayers(): List<PrayerEntry>
    @Query("SELECT * FROM trip") suspend fun trips(): List<Trip>
    @Query("SELECT * FROM gift") suspend fun gifts(): List<Gift>
    @Query("SELECT * FROM gift_file") suspend fun giftFiles(): List<GiftFile>
    @Query("SELECT * FROM health_day") suspend fun health(): List<HealthDay>
    @Query("SELECT * FROM fast") suspend fun fasts(): List<Fast>
    @Query("SELECT * FROM recitation") suspend fun recitations(): List<Recitation>
    @Query("SELECT * FROM nafl") suspend fun nafl(): List<Nafl>
    @Query("SELECT * FROM symptom") suspend fun symptoms(): List<SymptomEntry>
    @Query("SELECT * FROM qaza_debt") suspend fun debts(): List<QazaDebt>
    @Query("SELECT * FROM hifz_part") suspend fun hifz(): List<HifzPart>

    @Upsert suspend fun putPrayers(rows: List<PrayerEntry>)
    @Upsert suspend fun putTrips(rows: List<Trip>)
    @Upsert suspend fun putGifts(rows: List<Gift>)
    @Upsert suspend fun putGiftFiles(rows: List<GiftFile>)
    @Upsert suspend fun putHealth(rows: List<HealthDay>)
    @Upsert suspend fun putFasts(rows: List<Fast>)
    @Upsert suspend fun putRecitations(rows: List<Recitation>)
    @Upsert suspend fun putNafl(rows: List<Nafl>)
    @Upsert suspend fun putSymptoms(rows: List<SymptomEntry>)
    @Upsert suspend fun putDebts(rows: List<QazaDebt>)
    @Upsert suspend fun putHifz(rows: List<HifzPart>)

    /** Of somebody who is no longer in a group with the owner: gifts that never opened. */
    @Query("DELETE FROM gift WHERE id = :id") suspend fun deleteGift(id: String)
}

class Converters {
    @TypeConverter fun dateToText(value: LocalDate?): String? = value?.toString()
    @TypeConverter fun textToDate(value: String?): LocalDate? = value?.let(LocalDate::parse)
    @TypeConverter fun instantToMillis(value: Instant?): Long? = value?.toEpochMilli()
    @TypeConverter fun millisToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)
}

@Database(
    entities = [
        PrayerEntry::class, Trip::class, Gift::class, GiftFile::class, HealthDay::class,
        Fast::class, Recitation::class, Nafl::class, SymptomEntry::class, QazaDebt::class, HifzPart::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class HamrahDatabase : RoomDatabase() {
    abstract fun prayerDao(): PrayerDao
    abstract fun moduleDao(): ModuleDao
    abstract fun backupDao(): BackupDao
}
