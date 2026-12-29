// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.text.Normalizer

/**
 * Urdu in Latin letters, for whoever reads Roman Urdu. The words stay the same ones in the same order; only the letters
 * change, on the phone and for the eye alone. [words] knows how a word is spelled; any other word is written letter by letter.
 */
class UrduRoman(private val words: Map<String, String>) {
    fun toRoman(text: String): String {
        val parts = whole(plain(text))
        val result = StringBuilder()
        for ((at, part) in parts.withIndex()) {
            if (!part.isWord) {
                val isTied = part.text == " " && at > 0 && at < parts.lastIndex && parts[at - 1].text + " " + parts[at + 1].text in IZAFAT
                result.append(if (isTied) "-e " else marks(part.text))
            } else {
                if (result.isNotEmpty() && result.last().let { it in ",.?!;:)" }) result.append(' ')
                result.append(byNeighbours(parts, at) ?: spelled(part.text))
            }
        }
        val line = result.toString().replace(SPACES, " ").replace(BEFORE_MARK, "$1").trim()
        return BEGINNING.replace(line) { it.groupValues[1] + it.groupValues[2].uppercase() }
    }

    private data class Part(val text: String, val isWord: Boolean)

    /** Words and what is between them. Two halves that a stray space has parted become one word again. */
    private fun whole(text: String): List<Part> {
        val parts = mutableListOf<Part>()
        var last = 0
        for (match in WORD.findAll(text)) {
            if (match.range.first > last) parts += Part(text.substring(last, match.range.first), false)
            parts += Part(match.value, true)
            last = match.range.last + 1
        }
        if (last < text.length) parts += Part(text.substring(last), false)
        var at = 0
        while (at + 2 < parts.size) {
            val (one, gap, two) = Triple(parts[at], parts[at + 1], parts[at + 2])
            val isParted = one.isWord && two.isWord && gap.text == " " && (one.text !in words || two.text !in words) && one.text + two.text in words
            if (isParted) {
                parts[at] = Part(one.text + two.text, true)
                parts.subList(at + 1, at + 3).clear()
            } else at++
        }
        return parts
    }

    /** Words that are written alike and read in two ways. */
    private fun byNeighbours(parts: List<Part>, at: Int): String? {
        fun word(step: Int): String {
            var place = at
            repeat(kotlin.math.abs(step)) {
                place += if (step < 0) -1 else 1
                // Only a space may lie between them, not a comma or a stop.
                if (parts.getOrNull(place)?.text != " ") return ""
                place += if (step < 0) -1 else 1
            }
            return parts.getOrNull(place)?.takeIf { it.isWord }?.text.orEmpty()
        }
        val before = word(-1)
        val next = word(1)
        return when (parts[at].text) {
            // "In", or "I": what is in something has it in front.
            "میں" -> if (next == "نے" || before.isEmpty() || before in BEFORE_I) "main" else "mein"
            "کیا" -> when {
                before.isEmpty() -> "kya"
                next == "ہے" && before in ASKED -> "kya"
                before in DID_AFTER -> "kiya"
                next in ASKS_BEFORE -> "kya"
                next.isEmpty() || next in AFTER_DONE -> "kiya"
                else -> "kya"
            }
            "تو" -> if (next == "نے" || next == "ہی" || before == "بیشک" || before == "تو") "tu" else "to"
            "ان" -> if (next == "جیسے" || next == "جیسا" || next == "باتوں") "in" else "un"
            "من" -> if (next.startsWith("مان") || next == "گھڑت") "man" else "mann"
            "ملک" -> if (next == "ہیں" || next == "ہے") "milk" else "mulk"
            "گرد" -> "gird"
            "اس" -> if (next in WITH_THIS) "is" else "us"
            "اسی" -> if (next in WITH_THIS) "isi" else "usi"
            "بن" -> if (next.isEmpty() || next in AFTER_DONE || next.startsWith("گ") || next.startsWith("ج") || next.startsWith("ک")) "ban" else "bin"
            else -> null
        }
    }

    private fun spelled(word: String): String {
        words[word]?.let { return it }
        // Two known words that are written together: "کروگے".
        for (cut in word.length - 2 downTo 2) {
            val (one, two) = words[word.take(cut)] to words[word.drop(cut)]
            if (one != null && two != null) return if (word.drop(cut) in JOINED_END) "$one $two" else continue
        }
        // Endings on a known word: "کتابوں" from "کتاب".
        for ((ending, latin) in ENDINGS) if (word.length > ending.length + 2 && word.endsWith(ending)) words[word.dropLast(ending.length)]?.let { return it + latin }
        return letters(word)
    }

    private fun letters(word: String): String = buildString {
        var at = 0
        while (at < word.length) {
            val letter = word[at]
            val aspirated = word.getOrNull(at + 1) == 'ھ'
            val isFirst = at == 0
            val isLast = at == word.lastIndex
            // Between two consonants there is a short vowel that Urdu does not write.
            if (!isFirst && letter in CONSONANTS && word[at - 1].let { it in CONSONANTS || it == 'ھ' } && !(isLast && length > 2) && (lastOrNull() ?: 'a') !in "aeiou") append('a')
            when (letter) {
                'ا' -> append(if (isFirst && word.getOrNull(1)?.let { it in "یو" } == true) "" else if (isFirst || isLast) "a" else "aa")
                'آ' -> append("aa")
                'و' -> append(if (isFirst || word.getOrNull(at + 1)?.let { it in "اےیآ" } == true) "w" else "o")
                'ی' -> append(if (isFirst || word.getOrNull(at + 1)?.let { it in "اےوآ" } == true) "y" else "i")
                'ے' -> append("e")
                'ئ', 'ء', 'ؤ' -> append(if (letter == 'ؤ') "o" else if (word.getOrNull(at + 1) == 'ے') "y" else "")
                'ں' -> append("n")
                'ہ' -> append(if (isLast && length > 1 && (lastOrNull() ?: 'a') !in "aeiou") "a" else "h")
                'ۃ' -> append("at")
                else -> append(LETTERS[letter] ?: "")
            }
            if (aspirated) append('h')
            at += if (aspirated) 2 else 1
        }
    }

    private fun marks(text: String) = text.map { MARKS[it] ?: it }.joinToString("")

    companion object {
        /** Each line is a word and how it is spelled; an earlier line counts more than a later one. */
        fun parse(vararg tables: Sequence<Pair<String, String>>): UrduRoman {
            val words = HashMap<String, String>()
            for (table in tables) for ((urdu, roman) in table) words.putIfAbsent(plain(urdu), roman)
            return UrduRoman(words)
        }

        /** Without vowel signs, and every letter in the form that Urdu uses. */
        fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC).replace(SIGNS, "").map { SAME[it] ?: it }.joinToString("")

        private val SIGNS = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060\\uFEFF\\u00AD\\u0610-\\u061A\\u064B-\\u0652\\u0656-\\u065F\\u0670\\u0674]")
        private val SAME = mapOf('ي' to 'ی', 'ى' to 'ی', 'ك' to 'ک', 'ه' to 'ہ', 'ة' to 'ۃ', 'أ' to 'ا', 'إ' to 'ا', 'ٱ' to 'ا')
        private val WORD = Regex("[\\u0620-\\u06D3]+")
        private val SPACES = Regex("\\s+")
        private val BEFORE_MARK = Regex(" ([,.?!;:)])")
        private val BEGINNING = Regex("(^[(\"'“‘\\[]*|[.!?] [(\"'“‘\\[]*)([a-z])")
        private val MARKS = mapOf('،' to ',', '۔' to '.', '؟' to '?', '؛' to ';', '٪' to '%') + ('۰'..'۹').associateWith { '0' + (it - '۰') } + ('٠'..'٩').associateWith { '0' + (it - '٠') }
        private const val CONSONANTS = "بپتٹثجچحخدڈذرڑزژسشصضطظعغفقکگلمنہ"
        private val BEFORE_I = (
            "کہ,اور,بیشک,تو,فرماؤ,پھر,ابھی,کہا,بولا,بولی,جب,باپ,قوم,اگر,کیا,فرمایا,مگر,یا,جو,نہ,جسے,ضرور,تاکہ,دو,کی,عنقریب,رب,لوگو," +
            "ہاں,کاش,نہیں,کہو,ہوں,ہے,ہیں,اب,یہ,جیسے,وہ,دے,تا,لیے,لئے,شاید,کرو,جاؤ,تجھے,فرمادو,دوں,کہے,دیکھو,چلو,موسی,عیسی,گئے,چھوڑو," +
            "پکارے"
            ).split(',').toSet()

        /** Words after which "کیا" means "did", and words before which it asks. */
        private val DID_AFTER = (
            "پیدا,کفر,صبر,تکبر,بھروسہ,گمراہ,زندہ,ظلم,غرور,پسند,جہاد,انکار,آسان,سائبان,اقرار,شہید,ذبح,فرض,بلند,مکر,احسان,قتل,ہلاک," +
            "ٹھٹھا,منع,نائب,حرام,حلال,جانشین,جھوٹا,مسخر,سجدہ,سوار,آراستہ,ٹھیک,مہر,رنگ,خون,مقرر,گناہ,افضل,پورا,ستھرا,قبول,اونچا,بخل," +
            "داخل,فضل,سپرد,غضب,بڑا,عہد,دعوی,بادشاہ,واجب,مضبوط,معاف,باعث,رد,آغاز,گرفتار,وارث,گواہ,یاد,برآمد,معاہدہ,ارادہ,دوست,مفصل,برا," +
            "وعدہ,شریک,ایسا,جمع,ظاہر,نہ,خرچ,تمنا,حاضر,تھوڑا,کیا,نقصان,جرم,فساد,ہلکا,فرش,پاک,روشن,نکاح,شق,سیاہ,مبارک,گمان,فیصلہ,ملامت," +
            "مذمت,الہام,مجبور,اپنا"
            ).split(',').toSet()
        private val ASKS_BEFORE = (
            "ہوا,ہی,جانا,حال,جانو,جانوں,جانے,جانیں,خبر,کام,مشورہ,علاقہ,جواب,پوجتے,پوچھتے,مقصود,اتارا,سوچتے,کہتے,غور,اچھا,بری,کرسکتا," +
            "نقصان,کیا"
            ).split(',').toSet()

        /** Two words with an izafat between them: "roz-e qiyamat". */
        private val IZAFAT = (
            "روز جزا,روز قیامت,روز فیصلہ,ماہ حرام,حسب دستور,قرب خاص,قرب الہی,قضائے حاجت,آیات الہی,رحمت الہی,پروردگار عالم,دعائے خیر," +
            "ملک سبا,شہر سبا,مال غنیمت,اہل باطل,اہل مدین,اہل کتاب,سلسلہ آخرت,وادی مکہ,شب قدر,طور سینا,کوہ طور,راہ خدا,دین خدا,خوف خدا," +
            "یاد خدا,یاد الہی,حکم خدا,حکم الہی,زیر حکم,عالم بالا,صاحب علم,صاحب عزت,رسول خدا,فضل خدا,عذاب الہی,وعدہ الہی,بندگان خدا," +
            "راہ حق,دین حق,جزائے خیر,تخت شاہی,مسجد حرام,مسجد اقصی,بیت معمور,آسمان بریں,سرزمین احقاف,سر راہ,درد سر,وصف علم,جنس بشر," +
            "لوح محفوظ,اولاد یعقوب,اولاد آدم"
            ).split(',').toSet()
        private val AFTER_DONE = setOf("ہے", "ہو", "ہوں", "اور", "کہ", "گیا", "جائے", "جاتا", "تھا", "پھر", "تاکہ", "مگر", "تو", "کرتے", "کرتا", "کرو", "کرے", "کر")
        private val WITH_THIS = setOf(
            "لیے", "لئے", "طرح", "حدیث", "آیت", "قرآن", "دنیا", "کتاب", "وقت", "بات", "شہر", "بستی", "امید", "زمین", "گھر", "گمان", "زمانہ", "قبلہ", "کیلئے",
        )
        private val ASKED = setOf("تمہیں", "انہیں", "مجھے", "رنگ", "بدلہ", "میں")
        private val JOINED_END = setOf("گا", "گے", "گی", "کر", "ہے", "ہیں", "دی", "دیا", "دے", "لو", "دو", "سے", "کو", "نے", "میں", "کا", "کی", "کے", "لیا", "لیے", "سکتے", "سکتا", "سکتی")
        private val ENDINGS = listOf("وں" to "on", "یں" to "ein", "ات" to "aat", "ی" to "i", "ے" to "e")
        private val LETTERS = mapOf(
            'ب' to "b", 'پ' to "p", 'ت' to "t", 'ٹ' to "t", 'ث' to "s", 'ج' to "j", 'چ' to "ch", 'ح' to "h", 'خ' to "kh", 'د' to "d", 'ڈ' to "d", 'ذ' to "z",
            'ر' to "r", 'ڑ' to "r", 'ز' to "z", 'ژ' to "zh", 'س' to "s", 'ش' to "sh", 'ص' to "s", 'ض' to "z", 'ط' to "t", 'ظ' to "z", 'ع' to "a", 'غ' to "gh",
            'ف' to "f", 'ق' to "q", 'ک' to "k", 'گ' to "g", 'ل' to "l", 'م' to "m", 'ن' to "n",
        )
    }
}
