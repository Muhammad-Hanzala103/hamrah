// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core.time

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** The lines of a mosque's timetable that are clock times. Stored by name: never rename an entry. */
enum class Jamaat { FAJR, ZUHR, JUMMAH, ASR, ISHA }

/**
 * When the congregation stands up in the user's own mosque, copied by hand from its board. It says
 * nothing about when a prayer begins or ends; that is always calculated.
 */
@Serializable
data class Mosque(
    val name: String = "",
    val times: Map<Jamaat, @Serializable(LocalTimeSerializer::class) LocalTime> = emptyMap(),
    /** Maghrib follows the sunset, so it is kept as minutes after it. */
    val maghribDelayMinutes: Int? = null,
    /** How long before the jamaat to remind; null for never. */
    val remindMinutes: Int? = null,
) {
    val isEmpty: Boolean get() = this == Mosque()

    /** May lie outside the prayer's window when the board has changed and this copy has not. */
    fun jamaat(prayer: Prayer, day: DayTimes, schedule: PrayerSchedule): Instant? {
        val line = when (prayer) {
            Prayer.FAJR -> Jamaat.FAJR
            Prayer.ZUHR -> if (day.date.dayOfWeek == DayOfWeek.FRIDAY) Jamaat.JUMMAH else Jamaat.ZUHR
            Prayer.ASR -> Jamaat.ASR
            Prayer.MAGHRIB -> return maghribDelayMinutes?.let { day.maghrib.plus(it.toLong(), ChronoUnit.MINUTES) }
            Prayer.ISHA -> Jamaat.ISHA
            else -> return null
        }
        return times[line]?.let { schedule.resolve(it, day) }
    }

    /** The same, but only while it can be right. */
    fun validJamaat(prayer: Prayer, day: DayTimes, schedule: PrayerSchedule): Instant? =
        jamaat(prayer, day, schedule)?.takeIf { it in schedule.window(prayer, day) }
}

object LocalTimeSerializer : KSerializer<LocalTime> {
    override val descriptor = PrimitiveSerialDescriptor("LocalTime", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalTime) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalTime = LocalTime.parse(decoder.decodeString())
}
