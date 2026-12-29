// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.assistant

import app.hamrah.prayer.data.Reports
import app.hamrah.prayer.data.Span
import app.hamrah.prayer.data.TextSearch
import java.time.LocalDate

/** What a question is about, as far as the phone can tell without help. */
enum class Subject { PRIVATE, PRAYERS, STREAK, QAZA, FASTS, TIMES, WATER, SLEEP, WALK, STEPS, OTHER }

/**
 * [from] and [to] are the days that were asked about; [wantsPlace] means "where do I find it", [opens] "open it".
 * [counts] is true for a question about the own records, and false for one like "what breaks the fast".
 */
data class Question(
    val subject: Subject, val span: Span, val from: LocalDate, val to: LocalDate, val wantsPlace: Boolean, val opens: Boolean, val counts: Boolean,
)

/**
 * Understands the usual questions in English, Urdu, Roman Urdu and Arabic on the phone itself. It only picks
 * which stored numbers to show; the numbers always come from the records.
 */
object Questions {
    private fun words(text: String) = text.split(" ").map(TextSearch::normal).filter { it.isNotEmpty() }.toSet()

    private val PRIVATE = words("period periods menstruation menstrual haiz haidh hayd ayyam ayam mahwari istihaza cycle pregnancy hamal حیض ایام ماہواری استحاضہ حمل الحيض الدورة دورتي دورة الشهرية الاستحاضة الحمل")
    private val PLACE = words("where edit change find kahan kidhar badal badlun badalna badloon tabdeel کہاں کدھر بدل بدلوں بدلنا تبدیل أين اين أغير أعدل تعديل تغيير أجد")
    private val OPEN = words("open show kholo khol kholein dikhao کھولو کھول کھولیں دکھاؤ افتح افتحي أرني اعرض")
    private val SUBJECTS = listOf(
        Subject.STREAK to words("streak tasalsul silsila تسلسل سلسلہ تتابع تتابعي التتابع"),
        Subject.FASTS to words("fast fasts fasting roza roze rozay روزہ روزے روزوں صيام الصيام صوم الصوم صمت"),
        Subject.QAZA to words("qaza qada missed owed قضا قضاء القضاء الفائتة فاتتني"),
        Subject.WATER to words("water pani glass پانی گلاس ماء الماء كوب أكواب"),
        Subject.SLEEP to words("sleep slept neend soya soyi نیند سویا سوئی نوم النوم نمت نومي"),
        Subject.STEPS to words("steps step qadam قدم خطوة خطوات خطواتي"),
        Subject.WALK to words("walk walked walking chehel sair چہل سیر مشي المشي مشيت"),
        Subject.TIMES to words("time times waqt auqat next agli kab sehri iftar وقت اوقات اگلی کب سحری افطار متى موعد أوقات التالية القادمة السحور الإفطار"),
        Subject.PRAYERS to words("prayer prayers pray prayed namaz namazein namazain fajr zuhr asr maghrib isha witr jummah نماز نمازیں فجر ظہر عصر مغرب عشاء وتر جمعہ صلاة الصلاة صلوات الصلوات صلاتي صليت الفجر الظهر العصر المغرب العشاء الوتر الجمعة"),
    )
    /** “When” and “time” mean the prayer times only beside one of these; a birthday has a time as well. */
    private val TIMED = words("azan adhan sehri suhoor iftar auqat jamaat اذان سحری افطار اوقات جماعت الأذان السحور الإفطار أوقات الجماعة") + SUBJECTS.last().second
    private val COUNT = words(
        "many much count total average my mine did logged log recorded today so far kitni kitna kitne kitnay mera meri mere meray maine aaj ausat " +
            "کتنی کتنا کتنے میرا میری میرے آج اوسط كم اليوم متوسط مجموع سجلي",
    )
    private val YESTERDAY = words("yesterday kal کل أمس امس البارحة")
    private val WEEK = words("week weekly haftay hafte hafta ہفتے ہفتہ أسبوع الأسبوع")
    private val MONTH = words("month monthly mahine mahinay mahina مہینے مہینہ شهر الشهر")
    private val YEAR = words("year yearly saal سال سنة السنة عام العام")
    private val ALL = words("ever total overall lifetime all kul sari saari shuru کل ساری شروع إجمالي المجموع كلها")

    fun parse(text: String, today: LocalDate, first: LocalDate?): Question {
        val said = words(text)
        fun any(list: Set<String>) = said.any { it in list }
        // "kal" is yesterday here, but "کل نمازیں" also means all of them: a day named together with a number of days decides.
        val named = SaidDate.exact(text, today)
        val day = named ?: if (any(YESTERDAY)) today.minusDays(1) else today
        val span = when {
            named != null -> Span.DAY
            any(WEEK) -> Span.WEEK
            any(MONTH) -> Span.MONTH
            any(YEAR) -> Span.YEAR
            any(YESTERDAY) -> Span.DAY
            any(ALL) -> Span.ALL
            else -> Span.DAY
        }
        val days = Reports.range(span, day, today, first)
        val subject = if (any(PRIVATE)) Subject.PRIVATE else SUBJECTS.firstOrNull { (subject, list) ->
            any(list) && (subject != Subject.TIMES || any(TIMED) || said.size <= 2)
        }?.first ?: Subject.OTHER
        val counts = said.size <= 2 || named != null || subject == Subject.STREAK || subject == Subject.TIMES ||
            any(COUNT) || any(YESTERDAY) || any(WEEK) || any(MONTH) || any(YEAR)
        return Question(subject, span, days.start, days.endInclusive, any(PLACE), any(OPEN), counts)
    }

    /** Never sent anywhere, whatever the settings say. */
    fun isPrivate(text: String) = words(text).any { it in PRIVATE }

    private val EMAIL = Regex("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+")
    private val NUMBER = Regex("\\+?\\d[\\d\\s-]{7,}\\d")

    private val PLACE_ON_EARTH = Regex("-?\\d{1,3}\\.\\d{3,}")

    /** About the other person: their records are looked at on their page, as far as they share them. */
    fun mentions(text: String, names: Set<String>) = words(text).any { word -> names.any { TextSearch.normal(it) == word } }

    /** Takes [names], addresses, phone numbers and coordinates out of a text before it leaves the phone. */
    fun redact(text: String, names: Collection<String> = emptyList()): String {
        val plain = text.replace(EMAIL, "[email]").replace(PLACE_ON_EARTH, "[place]").replace(NUMBER, "[number]")
        // Every part of a name counts, the long ones first. Very short ones would tear ordinary words apart.
        return names.flatMap { listOf(it.trim()) + it.trim().split(' ') }.filter { it.length > 2 }.distinct().sortedByDescending { it.length }
            .fold(plain) { rest, name -> rest.replace(Regex("(?iu)(?<!\\p{L})" + Regex.escape(name) + "(?!\\p{L})"), "[name]") }
    }
}