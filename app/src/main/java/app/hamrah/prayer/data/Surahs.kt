// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

data class SurahName(val number: Int, val latin: String, val arabic: String)

object Surahs {
    /** Without the article and the small differences of spelling: "Baqarah", "baqara", "البقرة", "Yaseen". */
    private fun plain(name: String) = TextSearch.normal(name).replace(Regex("^(a[a-z]{1,2} |ال)"), "").replace(" ", "").replace("y", "i").replace("ii", "i")

    private val plainNames by lazy { all.map { it.number to setOf(plain(it.latin.replace("-", " ")), plain(it.arabic)) } }

    /** "2:255", "baqarah 255", "surah yaseen", "سورۃ الکہف 10"; null when no surah is named. */
    fun placeIn(text: String): AyahRef? {
        Regex("(\\d{1,3})\\s*:\\s*(\\d{1,3})").find(text)?.let { found ->
            return AyahRef(found.groupValues[1].toInt(), found.groupValues[2].toInt()).takeIf { it.surah in 1..114 && it.ayah in 1..286 }
        }
        val words = TextSearch.normal(text).split(" ").filter { it !in setOf("surah", "surat", "sura", "سورہ", "سورت", "ayah", "ayat", "aya", "آیت", "ایت", "quran") }
        val number = words.firstNotNullOfOrNull(String::toIntOrNull)
        val name = plain(words.filter { it.toIntOrNull() == null }.joinToString(" "))
        if (name.length < 2) return null
        val surah = plainNames.firstOrNull { (_, names) -> name in names }?.first ?: return null
        return AyahRef(surah, number?.takeIf { it in 1..286 } ?: 1)
    }

    val all: List<SurahName> = """
        Al-Fatihah|الفاتحة
        Al-Baqarah|البقرة
        Aal-e-Imran|آل عمران
        An-Nisa|النساء
        Al-Maidah|المائدة
        Al-Anam|الأنعام
        Al-Araf|الأعراف
        Al-Anfal|الأنفال
        At-Tawbah|التوبة
        Yunus|يونس
        Hud|هود
        Yusuf|يوسف
        Ar-Rad|الرعد
        Ibrahim|إبراهيم
        Al-Hijr|الحجر
        An-Nahl|النحل
        Al-Isra|الإسراء
        Al-Kahf|الكهف
        Maryam|مريم
        Taha|طه
        Al-Anbiya|الأنبياء
        Al-Hajj|الحج
        Al-Muminun|المؤمنون
        An-Nur|النور
        Al-Furqan|الفرقان
        Ash-Shuara|الشعراء
        An-Naml|النمل
        Al-Qasas|القصص
        Al-Ankabut|العنكبوت
        Ar-Rum|الروم
        Luqman|لقمان
        As-Sajdah|السجدة
        Al-Ahzab|الأحزاب
        Saba|سبأ
        Fatir|فاطر
        Ya-Sin|يس
        As-Saffat|الصافات
        Sad|ص
        Az-Zumar|الزمر
        Ghafir|غافر
        Fussilat|فصلت
        Ash-Shura|الشورى
        Az-Zukhruf|الزخرف
        Ad-Dukhan|الدخان
        Al-Jathiyah|الجاثية
        Al-Ahqaf|الأحقاف
        Muhammad|محمد
        Al-Fath|الفتح
        Al-Hujurat|الحجرات
        Qaf|ق
        Adh-Dhariyat|الذاريات
        At-Tur|الطور
        An-Najm|النجم
        Al-Qamar|القمر
        Ar-Rahman|الرحمن
        Al-Waqiah|الواقعة
        Al-Hadid|الحديد
        Al-Mujadilah|المجادلة
        Al-Hashr|الحشر
        Al-Mumtahanah|الممتحنة
        As-Saff|الصف
        Al-Jumuah|الجمعة
        Al-Munafiqun|المنافقون
        At-Taghabun|التغابن
        At-Talaq|الطلاق
        At-Tahrim|التحريم
        Al-Mulk|الملك
        Al-Qalam|القلم
        Al-Haqqah|الحاقة
        Al-Maarij|المعارج
        Nuh|نوح
        Al-Jinn|الجن
        Al-Muzzammil|المزمل
        Al-Muddaththir|المدثر
        Al-Qiyamah|القيامة
        Al-Insan|الإنسان
        Al-Mursalat|المرسلات
        An-Naba|النبأ
        An-Naziat|النازعات
        Abasa|عبس
        At-Takwir|التكوير
        Al-Infitar|الانفطار
        Al-Mutaffifin|المطففين
        Al-Inshiqaq|الانشقاق
        Al-Buruj|البروج
        At-Tariq|الطارق
        Al-Ala|الأعلى
        Al-Ghashiyah|الغاشية
        Al-Fajr|الفجر
        Al-Balad|البلد
        Ash-Shams|الشمس
        Al-Layl|الليل
        Ad-Duha|الضحى
        Ash-Sharh|الشرح
        At-Tin|التين
        Al-Alaq|العلق
        Al-Qadr|القدر
        Al-Bayyinah|البينة
        Az-Zalzalah|الزلزلة
        Al-Adiyat|العاديات
        Al-Qariah|القارعة
        At-Takathur|التكاثر
        Al-Asr|العصر
        Al-Humazah|الهمزة
        Al-Fil|الفيل
        Quraysh|قريش
        Al-Maun|الماعون
        Al-Kawthar|الكوثر
        Al-Kafirun|الكافرون
        An-Nasr|النصر
        Al-Masad|المسد
        Al-Ikhlas|الإخلاص
        Al-Falaq|الفلق
        An-Nas|الناس
    """.trimIndent().lines().mapIndexed { index, line ->
        val (latin, arabic) = line.split("|")
        SurahName(index + 1, latin, arabic)
    }

    fun of(number: Int): SurahName = all[number - 1]

    /** The Arabic name for readers of an Arabic script. */
    fun name(number: Int, language: TextLanguage) = of(number).let { if (language.isRtl) it.arabic else it.latin }

    private val VERSES = intArrayOf(
        7, 286, 200, 176, 120, 165, 206, 75, 129, 109, 123, 111, 43, 52, 99, 128, 111, 110, 98, 135,
        112, 78, 118, 64, 77, 227, 93, 88, 69, 60, 34, 30, 73, 54, 45, 83, 182, 88, 75, 85,
        54, 53, 89, 59, 37, 35, 38, 29, 18, 45, 60, 49, 62, 55, 78, 96, 29, 22, 24, 13,
        14, 11, 11, 18, 12, 12, 30, 52, 52, 44, 28, 28, 20, 56, 40, 31, 50, 40, 46, 42,
        29, 19, 36, 25, 22, 17, 19, 26, 30, 20, 15, 21, 11, 8, 8, 19, 5, 8, 8, 11,
        11, 8, 3, 9, 5, 4, 7, 3, 6, 3, 5, 4, 5, 6,
    )

    fun versesOf(number: Int): Int = VERSES[number - 1]
}
