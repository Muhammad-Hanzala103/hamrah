// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core.time

/**
 * How Fajr and Isha are found, by the authorities that people follow. Angles are degrees of the sun below the horizon.
 * Stored by name: never rename an entry.
 */
enum class Method(
    val fajr: Double,
    /** Zero when Isha comes so many [minutes] after Maghrib. */
    val isha: Double,
    val minutes: Int = 0,
    /** Zero for the moment of sunset. */
    val maghrib: Double = 0.0,
    /** The number of the same method at aladhan.com, for the comparison. */
    val online: Int,
) {
    KARACHI(18.0, 18.0, online = 1),
    WORLD_LEAGUE(18.0, 17.0, online = 3),
    NORTH_AMERICA(15.0, 15.0, online = 2),
    EGYPT(19.5, 17.5, online = 5),
    MAKKAH(18.5, 0.0, minutes = 90, online = 4),
    GULF(19.5, 0.0, minutes = 90, online = 8),
    DUBAI(18.2, 18.2, online = 16),
    KUWAIT(18.0, 17.5, online = 9),
    QATAR(18.0, 0.0, minutes = 90, online = 10),
    JORDAN(18.0, 18.0, online = 23),
    TURKEY(18.0, 17.0, online = 13),
    MOROCCO(19.0, 17.0, online = 21),
    ALGERIA(18.0, 17.0, online = 19),
    TUNISIA(18.0, 18.0, online = 18),
    SINGAPORE(20.0, 18.0, online = 11),
    MALAYSIA(20.0, 18.0, online = 17),
    INDONESIA(20.0, 18.0, online = 20),
    FRANCE(12.0, 12.0, online = 12),
    PORTUGAL(18.0, 0.0, minutes = 77, online = 22),
    RUSSIA(16.0, 15.0, online = 14),
    TEHRAN(17.7, 14.0, maghrib = 4.5, online = 7),
    JAFARI(16.0, 14.0, maghrib = 4.0, online = 0),
    ;

    companion object {
        private val BY_ZONE = mapOf(
            KARACHI to "Asia/Karachi Asia/Kolkata Asia/Calcutta Asia/Dhaka Asia/Kabul Asia/Kathmandu Asia/Colombo Asia/Tashkent Asia/Samarkand Asia/Dushanbe",
            MAKKAH to "Asia/Riyadh Asia/Aden",
            EGYPT to "Africa/Cairo Africa/Khartoum Africa/Tripoli Asia/Beirut Asia/Damascus Asia/Baghdad",
            DUBAI to "Asia/Dubai Asia/Muscat",
            KUWAIT to "Asia/Kuwait",
            QATAR to "Asia/Qatar Asia/Bahrain",
            JORDAN to "Asia/Amman Asia/Gaza Asia/Hebron Asia/Jerusalem",
            TURKEY to "Europe/Istanbul Asia/Istanbul Asia/Nicosia",
            MOROCCO to "Africa/Casablanca Africa/El_Aaiun",
            ALGERIA to "Africa/Algiers",
            TUNISIA to "Africa/Tunis",
            SINGAPORE to "Asia/Singapore",
            MALAYSIA to "Asia/Kuala_Lumpur Asia/Kuching Asia/Brunei",
            INDONESIA to "Asia/Jakarta Asia/Pontianak Asia/Makassar Asia/Jayapura",
            FRANCE to "Europe/Paris",
            PORTUGAL to "Europe/Lisbon Atlantic/Madeira Atlantic/Azores",
            RUSSIA to "Europe/Moscow Europe/Samara Europe/Volgograd Asia/Yekaterinburg Asia/Omsk Asia/Novosibirsk Asia/Krasnoyarsk Asia/Irkutsk Asia/Vladivostok",
            TEHRAN to "Asia/Tehran",
        ).flatMap { (method, zones) -> zones.split(" ").map { it to method } }.toMap()

        /** What most mosques follow where the clock says [zone]. Only the first guess; the person can choose another one. */
        fun of(zone: String): Method = BY_ZONE[zone] ?: if (zone.startsWith("America/")) NORTH_AMERICA else WORLD_LEAGUE
    }
}

/** How long the shadow is when Asr begins, beside the one of noon. Stored by name: never rename an entry. */
enum class AsrRule(val shadow: Double) {
    /** Shafi'i, Maliki, Hanbali and Jafari. */
    ONE(1.0),

    /** Hanafi. */
    TWO(2.0),
    ;

    companion object {
        fun of(method: Method) = if (method == Method.KARACHI) TWO else ONE
    }
}

/** For places where the summer night never gets dark. The order is known to the Rust part: never change it. */
enum class NightRule { MIDDLE, SEVENTH, ANGLE }

/** Everything that decides the times besides place and day. */
data class TimeRules(val method: Method = Method.KARACHI, val asr: AsrRule = AsrRule.of(method), val night: NightRule = NightRule.MIDDLE) {
    /** In Ramadan the calendar of Umm al-Qura leaves two hours between Maghrib and Isha. */
    fun ishaMinutes(isRamadan: Boolean) = if (method == Method.MAKKAH && isRamadan) 120 else method.minutes
}
