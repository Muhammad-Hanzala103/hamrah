// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.TimeRules
import app.hamrah.prayer.core.time.PrayerSchedule
import android.content.Context
import app.hamrah.prayer.core.time.DayTimes
import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerTimeCalculator
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** How many minutes the times of [date] on this phone differ from those on the internet; plus means the phone is later. */
data class TimesReport(val date: LocalDate, val place: String, val offBy: Map<Prayer, Int>) {
    val isFine get() = offBy.values.all { abs(it) <= 2 }
}

/**
 * Compares the calculated times once a day with aladhan.com, for the same rules and the same place. Only while the owner wants it.
 * The app keeps its own times, which need no internet; a difference is shown, never applied silently.
 */
class TimesCheck(context: Context, private val schedule: PrayerSchedule) {
    private val store = context.getSharedPreferences("times_check", Context.MODE_PRIVATE)
    private val mutableReport = MutableStateFlow(read())
    val report: StateFlow<TimesReport?> = mutableReport.asStateFlow()

    /** False when there was no answer. */
    suspend fun run(place: GeoPoint, today: LocalDate, force: Boolean = false): Boolean {
        val rounded = String.format(Locale.ROOT, "%.2f,%.2f", place.latitude, place.longitude)
        val last = mutableReport.value
        val rules = schedule.rules
        val where = "$rounded,${rules.method.name},${rules.asr.name}"
        if (!force && last?.date == today && last.place == where) return true
        val (latitude, longitude) = rounded.split(",").map(String::toDouble)
        val online = withContext(Dispatchers.IO) { fetch(today, rounded, rules, schedule.zone) } ?: return false
        val own = PrayerTimeCalculator.calculate(today, GeoPoint(latitude, longitude), rules)
        val found = TimesReport(today, where, differences(own, online, schedule.zone))
        store.edit().putString(KEY, listOf(found.date, found.place, found.offBy.entries.joinToString(",") { "${it.key}=${it.value}" }).joinToString("|")).apply()
        mutableReport.value = found
        return true
    }

    private fun read(): TimesReport? {
        val parts = store.getString(KEY, null)?.split("|")?.takeIf { it.size == 3 } ?: return null
        val values = parts[2].split(",").mapNotNull { part ->
            val prayer = Prayer.entries.firstOrNull { it.name == part.substringBefore("=") } ?: return@mapNotNull null
            part.substringAfter("=").toIntOrNull()?.let { prayer to it }
        }.toMap()
        return TimesReport(LocalDate.parse(parts[0]), parts[1], values)
    }

    /** Only the rounded place, the date, the zone and the rules are sent. */
    private fun fetch(date: LocalDate, place: String, rules: TimeRules, zone: ZoneId): Map<Prayer, LocalTime>? {
        val (latitude, longitude) = place.split(",")
        val day = date.format(DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.ROOT))
        val url = "https://api.aladhan.com/v1/timings/$day?latitude=$latitude&longitude=$longitude&method=${rules.method.online}&school=${rules.asr.ordinal}&timezonestring=$zone"
        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
                parse(connection.inputStream.use { it.readBytes().decodeToString() })
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            null
        }
    }

    companion object {
        private const val KEY = "report"
        private val NAMES = mapOf(
            Prayer.FAJR to "Fajr", Prayer.ZUHR to "Dhuhr", Prayer.ASR to "Asr", Prayer.MAGHRIB to "Maghrib", Prayer.ISHA to "Isha",
        )

        /** Null unless all five are there. */
        fun parse(answer: String): Map<Prayer, LocalTime>? = try {
            val timings = Json.parseToJsonElement(answer).jsonObject.getValue("data").jsonObject.getValue("timings").jsonObject
            NAMES.mapValues { (_, name) -> LocalTime.parse(timings.getValue(name).jsonPrimitive.content.take(5)) }
        } catch (_: SerializationException) {
            null
        } catch (_: RuntimeException) {
            null
        }

        fun differences(own: DayTimes, online: Map<Prayer, LocalTime>, zone: ZoneId): Map<Prayer, Int> {
            val mine: Map<Prayer, Instant> = mapOf(
                Prayer.FAJR to own.fajr, Prayer.ZUHR to own.zuhr, Prayer.ASR to own.asr, Prayer.MAGHRIB to own.maghrib, Prayer.ISHA to own.isha,
            )
            return online.mapValues { (prayer, time) ->
                Duration.between(time, mine.getValue(prayer).atZone(zone).toLocalTime()).toMinutes().toInt()
            }
        }
    }
}
