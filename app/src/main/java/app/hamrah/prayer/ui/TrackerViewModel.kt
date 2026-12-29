// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.DayTimes
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSlot
import app.hamrah.prayer.data.DaySummary
import app.hamrah.prayer.data.LogResult
import app.hamrah.prayer.data.Pauses
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerEntry
import app.hamrah.prayer.data.PrayerStats
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.Settings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [jamaat] is the time in the user's own mosque, if one is entered. */
data class PrayerRow(
    val slot: PrayerSlot,
    val entry: PrayerEntry?,
    val jamaat: Instant? = null,
    /** Not expected, so nothing asks about it. */
    val paused: Boolean = false,
)

data class TrackerState(
    val owner: Person,
    val now: Instant,
    val today: LocalDate,
    val times: DayTimes,
    val rows: List<PrayerRow>,
    val current: PrayerSlot?,
    val next: PrayerSlot,
    val stats: PrayerStats,
    val qazaDue: List<PrayerEntry>,
    /** True when prayers of the shown day are not expected, so nothing asks about them. */
    val paused: Boolean,
    /** Today, whatever day is being browsed. */
    val todayRows: List<PrayerRow>,
    val pausedToday: Boolean,
    val makroohNow: Boolean,
    /** The five prayers of today in numbers. */
    val summary: DaySummary,
)

/** What came of a tap, with the way back when something was changed. */
class LogEvent(val result: LogResult, val undo: (suspend () -> Unit)? = null)

sealed interface ScreenState {
    data object Loading : ScreenState
    data object ChooseOwner : ScreenState
    data class Ready(val tracker: TrackerState) : ScreenState
}

@OptIn(ExperimentalCoroutinesApi::class)
class TrackerViewModel(application: Application) : AndroidViewModel(application) {
    private val container = application.container
    private val schedule = container.schedule

    val settings: StateFlow<Settings?> =
        container.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Null follows today, also across midnight; a value is a day the user browsed to. */
    private val browsedDate = MutableStateFlow<LocalDate?>(null)

    private val resultChannel = Channel<LogEvent>(Channel.BUFFERED)
    val results: Flow<LogEvent> = resultChannel.receiveAsFlow()

    private val ticks = flow {
        while (true) {
            emit(container.clock.instant())
            delay(10_000)
        }
    }

    val state: StateFlow<ScreenState> = container.settings.settings.flatMapLatest { settings ->
        val owner = settings.owner ?: return@flatMapLatest flowOf(ScreenState.ChooseOwner)
        combine(
            container.prayers.observeAll(owner.id), browsedDate, ticks, container.pauses.pauses,
        ) { entries, browsed, now, pauses ->
            ScreenState.Ready(build(settings, owner, entries, browsed, now, pauses))
        }
        // Times are shown to the minute. Within one nothing is drawn anew unless something else changed.
    }.distinctUntilChanged(::looksTheSame).flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScreenState.Loading)

    private fun looksTheSame(old: ScreenState, new: ScreenState): Boolean {
        if (old !is ScreenState.Ready || new !is ScreenState.Ready) return old == new
        return old.tracker.now.epochSecond / 60 == new.tracker.now.epochSecond / 60 && old.tracker == new.tracker.copy(now = old.tracker.now)
    }

    private fun build(
        settings: Settings,
        owner: Person,
        entries: List<PrayerEntry>,
        browsed: LocalDate?,
        now: Instant,
        pauses: Pauses,
    ): TrackerState {
        schedule.minutes = settings.minutes
        schedule.rules = settings.rules
        val today = schedule.prayerDate(now, settings.place)
        val times = schedule.times(browsed ?: today, settings.place)
        fun rowsOf(day: DayTimes): List<PrayerRow> {
            val ofDay = entries.filter { it.date == day.date }.associateBy { it.prayer }
            return Prayer.entries.map {
                val window = schedule.window(it, day)
                PrayerRow(
                    PrayerSlot(day.date, it, window), ofDay[it], settings.mosque.validJamaat(it, day, schedule), pauses.touches(window),
                )
            }
        }
        val todayTimes = schedule.times(today, settings.place)
        return TrackerState(
            owner = owner,
            now = now,
            today = today,
            times = times,
            rows = rowsOf(times),
            current = schedule.current(now, settings.place),
            next = schedule.next(now, settings.place),
            stats = PrayerStats.of(entries, today, pauses.days(schedule.zone, today)),
            qazaDue = entries.filter { it.status == PrayerStatus.QAZA_DUE },
            paused = rowsOf(times).filter { it.slot.prayer.isFarz }.all { it.paused },
            todayRows = rowsOf(todayTimes),
            pausedToday = pauses.isQuiet(now),
            makroohNow = todayTimes.makroohWindows.any { now in it },
            summary = DaySummary.of(entries.filter { it.date == today }),
        )
    }

    fun showDate(date: LocalDate, today: LocalDate) {
        browsedDate.value = date.takeIf { it < today }
    }

    fun logNow(tracker: TrackerState, date: LocalDate, prayer: Prayer) = log(tracker, date, prayer, null)

    fun setTime(tracker: TrackerState, prayer: Prayer, time: LocalTime) =
        log(tracker, tracker.times.date, prayer, schedule.resolve(time, tracker.times))

    private fun log(tracker: TrackerState, date: LocalDate, prayer: Prayer, at: Instant?) {
        viewModelScope.launch {
            val place = container.settings.settings.first().place
            val before = entryOf(tracker.owner, date, prayer)
            val result = container.prayers.log(
                ownerId = tracker.owner.id,
                date = date,
                prayer = prayer,
                place = place,
                at = at ?: container.clock.instant(),
                replace = at != null,
            )
            resultChannel.send(LogEvent(result, undoOf(tracker.owner, date, prayer, before).takeIf { result == LogResult.LOGGED }))
        }
    }

    private suspend fun entryOf(owner: Person, date: LocalDate, prayer: Prayer) =
        container.prayers.observeDay(owner.id, date).first().firstOrNull { it.prayer == prayer }

    private fun undoOf(owner: Person, date: LocalDate, prayer: Prayer, before: PrayerEntry?): suspend () -> Unit =
        { container.prayers.putBack(owner.id, date, prayer, before) }

    fun markMissed(tracker: TrackerState, prayer: Prayer) {
        viewModelScope.launch {
            val before = entryOf(tracker.owner, tracker.times.date, prayer)
            container.prayers.markMissed(tracker.owner.id, tracker.times.date, prayer)
            resultChannel.send(LogEvent(LogResult.LOGGED, undoOf(tracker.owner, tracker.times.date, prayer, before)))
        }
    }

    fun delete(tracker: TrackerState, prayer: Prayer) {
        viewModelScope.launch {
            val before = entryOf(tracker.owner, tracker.times.date, prayer)
            container.prayers.delete(tracker.owner.id, tracker.times.date, prayer)
            resultChannel.send(LogEvent(LogResult.LOGGED, undoOf(tracker.owner, tracker.times.date, prayer, before)))
        }
    }
}
