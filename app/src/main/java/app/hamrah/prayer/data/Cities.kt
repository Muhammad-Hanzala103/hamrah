// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.GeoPoint
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class City(val latin: String, val urdu: String, val arabic: String, val point: GeoPoint) {
    val names get() = listOf(latin, urdu, arabic)

    fun name(locale: Locale) = when {
        locale.language == "ar" -> arabic
        locale.language == "ur" && locale.script != "Latn" -> urdu
        else -> latin
    }
}

/** Towns to choose from and to name a measured place after. The centre of each is good enough for prayer times. */
object Cities {
    private const val EARTH_KM = 6371.0

    val all: List<City> = listOf(
        city("Islamabad", "اسلام آباد", "إسلام آباد", 33.6844, 73.0479),
        city("Jhelum", "جہلم", "جهلم", 32.9405, 73.7276),
        city("Rawalpindi", "راولپنڈی", "راولبندي", 33.5651, 73.0169),
        city("Dina", "دینہ", "دينة", 33.0286, 73.6011),
        city("Sohawa", "سوہاوہ", "سوهاوا", 33.1283, 73.4264),
        city("Pind Dadan Khan", "پنڈ دادن خان", "بند دادن خان", 32.5872, 73.0447),
        city("Gujar Khan", "گوجر خان", "غوجر خان", 33.2533, 73.3043),
        city("Chakwal", "چکوال", "تشكوال", 32.9328, 72.8630),
        city("Attock", "اٹک", "أتك", 33.7660, 72.3600),
        city("Taxila", "ٹیکسلا", "تاكسيلا", 33.7463, 72.8397),
        city("Murree", "مری", "مري", 33.9070, 73.3943),
        city("Mirpur", "میرپور", "ميربور", 33.1484, 73.7518),
        city("Kharian", "کھاریاں", "كهاريان", 32.8110, 73.8651),
        city("Gujrat", "گجرات", "غجرات", 32.5731, 74.1005),
        city("Mandi Bahauddin", "منڈی بہاؤالدین", "ماندي بهاء الدين", 32.5861, 73.4917),
        city("Gujranwala", "گوجرانوالہ", "غوجرانوالا", 32.1877, 74.1945),
        city("Sialkot", "سیالکوٹ", "سيالكوت", 32.4945, 74.5229),
        city("Lahore", "لاہور", "لاهور", 31.5204, 74.3587),
        city("Sheikhupura", "شیخوپورہ", "شيخوبورا", 31.7167, 73.9850),
        city("Sargodha", "سرگودھا", "سرغودا", 32.0836, 72.6711),
        city("Faisalabad", "فیصل آباد", "فيصل آباد", 31.4504, 73.1350),
        city("Jhang", "جھنگ", "جهنغ", 31.2698, 72.3169),
        city("Sahiwal", "ساہیوال", "ساهيوال", 30.6682, 73.1114),
        city("Multan", "ملتان", "ملتان", 30.1575, 71.5249),
        city("Bahawalpur", "بہاولپور", "بهاولبور", 29.3956, 71.6836),
        city("Rahim Yar Khan", "رحیم یار خان", "رحيم يار خان", 28.4212, 70.2989),
        city("Dera Ghazi Khan", "ڈیرہ غازی خان", "ديرة غازي خان", 30.0489, 70.6455),
        city("Mianwali", "میانوالی", "ميانوالي", 32.5839, 71.5370),
        city("Peshawar", "پشاور", "بيشاور", 34.0151, 71.5249),
        city("Mardan", "مردان", "مردان", 34.1989, 72.0404),
        city("Abbottabad", "ایبٹ آباد", "أبوت آباد", 34.1688, 73.2215),
        city("Mansehra", "مانسہرہ", "مانسهرة", 34.3300, 73.2000),
        city("Mingora", "مینگورہ", "مينغورا", 34.7717, 72.3600),
        city("Kohat", "کوہاٹ", "كوهات", 33.5869, 71.4414),
        city("Muzaffarabad", "مظفرآباد", "مظفر آباد", 34.3700, 73.4711),
        city("Gilgit", "گلگت", "غلغت", 35.9208, 74.3080),
        city("Skardu", "سکردو", "سكردو", 35.2971, 75.6333),
        city("Quetta", "کوئٹہ", "كويتا", 30.1798, 66.9750),
        city("Gwadar", "گوادر", "غوادر", 25.1264, 62.3225),
        city("Karachi", "کراچی", "كراتشي", 24.8607, 67.0011),
        city("Hyderabad", "حیدرآباد", "حيدر آباد", 25.3960, 68.3578),
        city("Sukkur", "سکھر", "سكر", 27.7052, 68.8574),
        city("Larkana", "لاڑکانہ", "لاركانا", 27.5570, 68.2028),
    )

    private fun city(latin: String, urdu: String, arabic: String, latitude: Double, longitude: Double) = City(latin, urdu, arabic, GeoPoint(latitude, longitude))

    fun kilometres(from: GeoPoint, to: GeoPoint): Double {
        val up = Math.toRadians(to.latitude - from.latitude) / 2
        val along = Math.toRadians(to.longitude - from.longitude) / 2
        val part = sin(up) * sin(up) +
            cos(Math.toRadians(from.latitude)) * cos(Math.toRadians(to.latitude)) * sin(along) * sin(along)
        return 2 * EARTH_KM * asin(sqrt(part.coerceIn(0.0, 1.0)))
    }

    /** The nearest town and how far it is; null when none is near enough to name the place after. */
    fun near(place: GeoPoint): Pair<City, Int>? =
        all.map { it to kilometres(place, it.point) }.minBy { it.second }.takeIf { it.second < 80 }?.let { it.first to it.second.roundToInt() }
}
