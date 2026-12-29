// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer

import app.hamrah.prayer.data.BackupDao
import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.Gift
import app.hamrah.prayer.data.GiftFile
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.HifzPart
import app.hamrah.prayer.data.Nafl
import app.hamrah.prayer.data.PrayerEntry
import app.hamrah.prayer.data.QazaDebt
import app.hamrah.prayer.data.Recitation
import app.hamrah.prayer.data.SymptomEntry
import app.hamrah.prayer.data.Trip

/** The database of a phone, without the phone. */
class MemoryDao : BackupDao {
    private val prayers = mutableMapOf<String, PrayerEntry>()
    private val trips = mutableMapOf<String, Trip>()
    private val gifts = mutableMapOf<String, Gift>()
    private val files = mutableMapOf<String, GiftFile>()
    private val health = mutableMapOf<String, HealthDay>()
    private val recitations = mutableMapOf<String, Recitation>()
    private val fasts = mutableMapOf<String, Fast>()
    private val nafl = mutableMapOf<String, Nafl>()
    private val symptoms = mutableMapOf<String, SymptomEntry>()
    private val debts = mutableMapOf<String, QazaDebt>()
    private val hifz = mutableMapOf<String, HifzPart>()
    override suspend fun debts() = debts.values.toList()
    override suspend fun putDebts(rows: List<QazaDebt>) = rows.forEach { debts[it.id] = it }
    override suspend fun hifz() = hifz.values.toList()
    override suspend fun putHifz(rows: List<HifzPart>) = rows.forEach { hifz[it.id] = it }
    override suspend fun symptoms() = symptoms.values.toList()
    override suspend fun putSymptoms(rows: List<SymptomEntry>) = rows.forEach { symptoms[it.id] = it }
    override suspend fun nafl() = nafl.values.toList()
    override suspend fun putNafl(rows: List<Nafl>) = rows.forEach { nafl[it.id] = it }
    override suspend fun fasts() = fasts.values.toList()
    override suspend fun putFasts(rows: List<Fast>) = rows.forEach { fasts[it.id] = it }
    override suspend fun prayers() = prayers.values.toList()
    override suspend fun trips() = trips.values.toList()
    override suspend fun gifts() = gifts.values.toList()
    override suspend fun giftFiles() = files.values.toList()
    override suspend fun deleteGift(id: String) { gifts.remove(id) }
    override suspend fun health() = health.values.toList()
    override suspend fun recitations() = recitations.values.toList()
    override suspend fun putRecitations(rows: List<Recitation>) = rows.forEach { recitations[it.id] = it }
    override suspend fun putPrayers(rows: List<PrayerEntry>) = rows.forEach { prayers[it.id] = it }
    override suspend fun putTrips(rows: List<Trip>) = rows.forEach { trips[it.id] = it }
    override suspend fun putGifts(rows: List<Gift>) = rows.forEach { gifts[it.id] = it }
    override suspend fun putGiftFiles(rows: List<GiftFile>) = rows.forEach { files[it.id] = it }
    override suspend fun putHealth(rows: List<HealthDay>) = rows.forEach { health[it.id] = it }
}
