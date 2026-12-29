// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import app.hamrah.prayer.data.TextSearch

/**
 * Where everything is, in the words people use for it: English, Urdu, Roman Urdu and Arabic. Titles
 * are added by the caller in the language of the screen. This never leaves the phone.
 */
internal object ScreenMap {
    private val WORDS: Map<Page, String> = mapOf(
        Page.QURAN to "quran koran surah surat ayah ayat tilawat read recite para juz قرآن سورہ آیت تلاوت پارہ القرآن سورة آية تلاوة",
        Page.HADITH to "hadith bukhari muslim sunnah ahadith حدیث احادیث بخاری مسلم سنت الحديث البخاري",
        Page.NAMAZ to "namaz method how rakat steps tariqa salah wudu wuzu ghusl azan niyyah niyat janaza funeral نماز طریقہ رکعت وضو غسل اذان نیت جنازہ الصلاة الوضوء الغسل الأذان النية الجنازة",
        Page.DUAS to "dua duas supplication qunoot azkar دعا دعائیں قنوت اذکار دعاء أدعية الأذكار",
        Page.FASTS to "fast fasts fasting roza roze qaza fidya روزہ روزے قضا صوم صيام",
        Page.RAMADAN to "ramadan sehri iftar taraweeh رمضان سحری افطار تراویح السحور الإفطار",
        Page.QAZA to "qaza kaza missed prayers owed umri plan namaz makeup calculate chhooti namazein قضا نماز نمازیں عمری حساب قضاء الفوائت",
        Page.HIFZ to "hifz hafiz memorise memorize memorising learn heart yaad sabaq sabqi manzil revision dohrai حفظ حافظ یاد سبق منزل دہرائی تحفيظ مراجعة",
        Page.KHATM to "khatm khatam quran together para paras juz share completion ختم قرآن پارے ختمة الأجزاء",
        Page.GOALS to "goal goals target together durood tasbih istighfar count hadaf ہدف درود تسبیح استغفار مل أهداف هدف",
        Page.RECITATION to "recitation record recording voice share tilawat تلاوت ریکارڈ ریکارڈنگ تسجيل",
        Page.MOSQUE to "mosque masjid jamaat timetable congregation مسجد جماعت المسجد الجماعة",
        Page.QIBLA to "qibla compass direction kaaba قبلہ رخ کعبہ القبلة الكعبة اتجاه",
        Page.LEARN to "learn basics islam pillars iman faith seekhein سیکھیں ارکان ایمان بنیاد تعلم أركان الإيمان",
        Page.KALIMAS to "kalima kalma kalimas shahada کلمہ کلمے الكلمات الشهادة",
        Page.NAMES_ALLAH to "names allah asma husna نام اللہ اسماء الحسنیٰ أسماء الله الحسنى",
        Page.NAMES_PROPHET to "names prophet muhammad نام نبی محمد أسماء النبي",
        Page.ROZA to "roza rules fasting masail breaks روزہ مسائل أحكام الصيام",
        Page.ZAKAT to "zakat zakah nisab gold silver calculator sadqa fitr زکوٰۃ زکات نصاب سونا چاندی صدقہ فطر الزكاة النصاب",
        Page.HAJJ to "hajj umrah tawaf ihram حج عمرہ طواف احرام الحج العمرة",
        Page.HISTORY to "history battle badr uhud seerah tareekh ghazwa تاریخ غزوہ بدر احد سیرت التاريخ غزوة السيرة",
        Page.CALENDAR to "calendar date hijri islamic events days report history past week month year eid miraj barat qadr کیلنڈر تاریخ ہجری دن رپورٹ عید معراج برات قدر التقويم هجري تقرير العيد",
        Page.MASAIL_MEN to "masail men mard rulings مسائل مرد أحكام الرجال",
        Page.MASAIL_WOMEN to "masail women khawateen aurat rulings مسائل خواتین عورت أحكام النساء",
        Page.HUQUQ to "rights huquq parents neighbours حقوق والدین پڑوسی الحقوق الوالدين",
        Page.NIKAH to "nikah نکاح النكاح",
        Page.NEWBORN to "baby newborn aqiqah aqeeqa khatna circumcision bacha naam name بچہ نومولود عقیقہ ختنہ نام مولود العقيقة الختان",
        Page.CLEAN to "cleanliness purity taharat pak napak صفائی طہارت پاکی ناپاکی الطهارة النظافة",
        Page.GROUPS to "group groups family friends invite join code member parents wife husband child gharwale dost dawat گروپ خاندان گھر والے دوست دعوت العائلة الأصدقاء دعوة مجموعة",
        Page.GIFTS to "gift gifts birthday tohfa surprise تحفہ تحفے سالگرہ هدية عيد ميلاد",
        Page.TRAVEL to "travel trip safar qasr journey musafir سفر قصر مسافر السفر القصر",
        Page.SHARE to "share report picture pdf send شیئر رپورٹ تصویر بھیجیں مشاركة تقرير",
        Page.HEALTH to "health water sleep steps walk weight mood symptom headache sehat pani neend qadam wazan صحت پانی نیند قدم وزن علامت سر درد الصحة الماء النوم الخطوات الوزن",
        Page.PERIOD to "period cycle private haiz ayyam حیض ایام ماہواری نجی الدورة الحيض",
        Page.SUN to "sun sunrise sunset suraj tulu ghurub سورج طلوع غروب الشمس الشروق",
        Page.MOON to "moon phase chand crescent چاند القمر الهلال",
        Page.WEATHER to "weather temperature rain mausam barish موسم بارش الطقس المطر",
        Page.PROFILE to "profile name photo birthday height پروفائل نام تصویر الملف الشخصي",
        Page.SHARING to "sharing permission see hide allow ijazat شیئرنگ اجازت چھپائیں المشاركة إذن",
        Page.ACCOUNT to "account sign in login logout sign out switch google email password اکاؤنٹ لاگ ان لاگ آؤٹ سائن پاس ورڈ الحساب تسجيل الدخول الخروج",
        Page.LOCK to "lock pin fingerprint password security قفل پن فنگر پرنٹ القفل البصمة",
        Page.REMINDERS to "reminder reminders notification alarm azan alert yaad یاد دہانی الارم اطلاع تنبيه إشعار التذكير",
        Page.AZAN to "azan adhan schedule week weekly university office class silent dnd disturb volume hafta اذان شیڈول ہفتہ یونیورسٹی دفتر خاموش الأذان جدول أسبوع الجامعة صامت",
        Page.PLACE to "place city town country world location prayer times method calculation asr hanafi shafi angle minutes tareeqa جگہ شہر اوقات مقام المكان المدينة المواقيت",
        Page.APPEARANCE to "theme dark light colour appearance تھیم رنگ اندھیرا المظهر داكن",
        Page.COMFORT to "text size font large motion comfort بڑا حرف سائز حرکت الخط الحجم",
        Page.WIDGET to "widget home screen ویجٹ ويدجت",
        Page.PERMISSIONS to "permission permissions battery autostart اجازت اجازتیں بیٹری الأذونات",
        Page.PRIVACY to "privacy data who sees رازداری ڈیٹا الخصوصية",
        Page.ASSISTANT to "rafiq assistant chat ask ai رفیق مدد چیٹ رفيق المساعد",
        Page.LANGUAGE to "language urdu english arabic roman zaban زبان اردو انگریزی عربی اللغة العربية",
        Page.HIJRI to "hijri date moon adjust correct ہجری تاریخ چاند درست التاريخ الهجري تعديل",
        Page.BACKUP to "backup restore folder copy export import بیک اپ واپس نقل فولڈر نسخة احتياطية استعادة",
        Page.UPDATE to "update version new install اپڈیٹ ورژن تحديث إصدار",
        Page.CREDITS to "credits copyright license sources rights thanks owner font haqooq maakhaz کاپی رائٹ حقوق لائسنس ماخذ شکریہ حقوق النشر المصادر الترخيص",
        Page.CHECK to "problem crash check diagnose خرابی مسئلہ جانچ مشكلة فحص",
        Page.FEEDBACK to "feedback complaint suggestion improve bug report issue rating shikayat mashwara raye رائے شکایت مشورہ فیڈبیک ملاحظات اقتراح شكوى",
        Page.HOME to "home shortcuts tiles arrange ہوم شارٹ کٹ ترتیب الرئيسية اختصارات",
    )

    /** Words that ask for a place in the app instead of naming one. */
    private val ASKING = (
        "where open show find go edit change set turn switch page screen setting settings kahan kidhar kholo khol kholein dikhao badal badlun badalna " +
            "badloon jana hai mein کہاں کدھر کھولو کھولیں دکھاؤ بدل بدلوں بدلنا جانا صفحہ سیٹنگ سیٹنگز أين افتح أظهر غير صفحة إعدادات الإعدادات"
        ).split(" ").map(TextSearch::normal).toSet()

    private val index = WORDS.mapValues { (_, words) -> words.split(" ").map(TextSearch::normal).filter { it.isNotEmpty() }.toSet() }

    /** The screens of [pages] that fit, best first. [titleOf] gives what stands on the screen in the present language. */
    fun find(query: String, pages: List<Page>, titleOf: (Page) -> String): List<Page> {
        val all = TextSearch.words(query)
        val said = all.filter { it !in ASKING }.ifEmpty { return emptyList() }
        return pages.mapNotNull { page ->
            val title = TextSearch.normal(titleOf(page)).split(" ").toSet()
            val known = index[page].orEmpty()
            val score = said.sumOf { word ->
                when {
                    word in title -> 1.2
                    word in known -> 1.0
                    word.length >= 3 && (title.any { it.startsWith(word) } || known.any { it.startsWith(word) }) -> 0.6
                    else -> 0.0
                }
            } / said.size
            (page to score).takeIf { score >= 0.5 }
        }.sortedByDescending { it.second }.map { it.first }
    }

    /** Every page has words; a test keeps it so. */
    fun covers(page: Page) = page == Page.SEARCH || page in WORDS
}