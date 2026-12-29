// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSchedule
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrayerRepositoryTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private val schedule = PrayerSchedule(zone)
    private val place = GeoPoint(33.6844, 73.0479)
    private val date = LocalDate.of(2026, 12, 24)
    private val times = schedule.times(date, place)
    private val dao = FakeDao()

    private fun repositoryAt(now: Instant) = PrayerRepository(dao, schedule, Clock.fixed(now, ZoneOffset.UTC))

    private suspend fun entry(prayer: Prayer) =
        repositoryAt(times.nextFajr).observeDay("me", date).first().singleOrNull { it.prayer == prayer }

    @Test
    fun `second tap keeps the first time`() = runTest {
        val first = times.asr.plusSeconds(600)
        assertEquals(LogResult.LOGGED, repositoryAt(first).log("me", date, Prayer.ASR, place))
        assertEquals(
            LogResult.ALREADY_LOGGED,
            repositoryAt(first.plusSeconds(60)).log("me", date, Prayer.ASR, place),
        )
        assertEquals(first, entry(Prayer.ASR)?.prayedAt)
        assertEquals(PrayerStatus.ADA, entry(Prayer.ASR)?.status)
    }

    @Test
    fun `prayer after its window is qaza and nafl is refused`() = runTest {
        val repository = repositoryAt(times.zuhr)
        assertEquals(LogResult.LOGGED, repository.log("me", date, Prayer.FAJR, place))
        assertEquals(PrayerStatus.QAZA_DONE, entry(Prayer.FAJR)?.status)
        assertEquals(LogResult.WINDOW_OVER, repository.log("me", date, Prayer.ISHRAQ, place))
    }

    @Test
    fun `prayer cannot be logged before its time or in the future`() = runTest {
        val repository = repositoryAt(times.zuhr)
        assertEquals(LogResult.TOO_EARLY, repository.log("me", date, Prayer.ASR, place))
        assertEquals(
            LogResult.IN_FUTURE,
            repository.log("me", date, Prayer.ASR, place, at = times.asr.plusSeconds(60)),
        )
        assertNull(entry(Prayer.ASR))
    }

    @Test
    fun `Witr is entered with Isha and leaves with it`() = runTest {
        val at = times.isha.plusSeconds(600)
        val repository = repositoryAt(at)
        repository.log("me", date, Prayer.ISHA, place)
        assertEquals(at, entry(Prayer.WITR)?.prayedAt)
        repository.putBack("me", date, Prayer.ISHA, null)
        assertNull(entry(Prayer.ISHA))
        assertNull(entry(Prayer.WITR))
    }

    @Test
    fun `a Witr of its own is left alone, and undoing a change takes the common one back too`() = runTest {
        val at = times.isha.plusSeconds(3600)
        repositoryAt(at).log("me", date, Prayer.WITR, place)
        repositoryAt(at.plusSeconds(60)).log("me", date, Prayer.ISHA, place, at = at.minusSeconds(600))
        assertEquals(at, entry(Prayer.WITR)?.prayedAt)

        repositoryAt(at).delete("me", date, Prayer.WITR)
        repositoryAt(at).markMissed("me", date, Prayer.ISHA)
        val before = entry(Prayer.ISHA)
        assertEquals(PrayerStatus.QAZA_DUE, entry(Prayer.WITR)?.status)
        repositoryAt(at).log("me", date, Prayer.ISHA, place)
        assertEquals(PrayerStatus.ADA, entry(Prayer.WITR)?.status)
        repositoryAt(at).putBack("me", date, Prayer.ISHA, before)
        assertEquals(PrayerStatus.QAZA_DUE, entry(Prayer.ISHA)?.status)
        assertEquals(PrayerStatus.QAZA_DUE, entry(Prayer.WITR)?.status)
    }

    @Test
    fun `missed prayer can be made up, deleted and logged again`() = runTest {
        val repository = repositoryAt(times.maghrib)
        repository.markMissed("me", date, Prayer.ZUHR)
        assertEquals(PrayerStatus.QAZA_DUE, entry(Prayer.ZUHR)?.status)
        assertEquals(LogResult.LOGGED, repository.log("me", date, Prayer.ZUHR, place))
        assertEquals(PrayerStatus.QAZA_DONE, entry(Prayer.ZUHR)?.status)
        repository.delete("me", date, Prayer.ZUHR)
        assertNull(entry(Prayer.ZUHR))
        assertEquals(LogResult.LOGGED, repository.log("me", date, Prayer.ZUHR, place))
    }

    @Test
    fun `isha after midnight belongs to the previous day`() = runTest {
        val oneAm = schedule.resolve(LocalTime.of(1, 0), times)
        assertEquals(LocalDate.of(2026, 12, 25), oneAm.atZone(zone).toLocalDate())
        assertEquals(date, schedule.prayerDate(oneAm, place))
        assertEquals(Prayer.ISHA, schedule.current(oneAm, place)?.prayer)
        repositoryAt(oneAm).log("me", date, Prayer.ISHA, place)
        assertEquals(PrayerStatus.ADA, entry(Prayer.ISHA)?.status)
    }

    @Test
    fun `boundary always moves forward through a whole day`() {
        var now = times.fajr
        val seen = mutableListOf<Prayer?>()
        while (now < times.nextFajr) {
            seen += schedule.current(now, place)?.prayer
            val boundary = schedule.nextBoundary(now, place)
            assertTrue(Duration.between(now, boundary) > Duration.ZERO)
            now = boundary
        }
        assertEquals(
            listOf(Prayer.FAJR, null, Prayer.ZUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA),
            seen,
        )
    }

    @Test
    fun `streak survives unfinished today and paused days but not a gap`() {
        fun day(d: LocalDate) = Prayer.farz.map {
            PrayerEntry(PrayerEntry.idOf("me", d, it), "me", d, it, PrayerStatus.ADA, Instant.EPOCH, Instant.EPOCH)
        }
        val entries = day(date.minusDays(1)) + day(date.minusDays(4)) + day(date.minusDays(5))
        val paused = setOf(date.minusDays(2), date.minusDays(3))
        assertEquals(3, PrayerStats.of(entries, date, paused).streakDays)
        assertEquals(1, PrayerStats.of(entries, date).streakDays)
        assertEquals(0, PrayerStats.of(emptyList(), date).streakDays)
    }

    private class FakeDao : PrayerDao {
        private val rows = MutableStateFlow(emptyMap<String, PrayerEntry>())
        override suspend fun find(id: String) = rows.value[id]
        override fun observeRange(ownerId: String, from: LocalDate, to: LocalDate): Flow<List<PrayerEntry>> =
            rows.map { all -> all.values.filter { it.ownerId == ownerId && it.date in from..to && !it.deleted } }
        override fun observeAll(ownerId: String): Flow<List<PrayerEntry>> =
            rows.map { all -> all.values.filter { it.ownerId == ownerId && !it.deleted } }
        override suspend fun upsert(entry: PrayerEntry) {
            rows.value += entry.id to entry
        }
    }
}
