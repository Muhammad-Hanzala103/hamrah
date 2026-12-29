// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import app.hamrah.prayer.data.Symptom
import java.io.ByteArrayInputStream
import java.io.IOException
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Which column of a table holds what, counted from zero. */
data class ImportColumns(val start: Int? = null, val end: Int? = null, val day: Int? = null, val flow: Int? = null) {
    val isEmpty get() = start == null && day == null
}

/** The first lines of a table, to choose the columns by. */
data class ImportTable(val head: List<String>, val sample: List<List<String>>)

/** What was found in the export of another app, before anything is taken over. */
data class ImportFound(
    val periods: List<Pair<LocalDate, LocalDate>>,
    val days: List<DayLog>,
    /** Starts without an end. The app does not make one up: they are kept with an unknown end. */
    val openStarts: List<LocalDate> = emptyList(),
    /** Dates such as 03/04/2026 can be read in two ways. */
    val ambiguous: Boolean = false,
    /** Set for a table, whose columns can also be chosen by hand. */
    val table: ImportTable? = null,
) {
    val isEmpty get() = periods.isEmpty() && days.isEmpty() && openStarts.isEmpty()

    /** How many starts and days are there already. They stay as they are. */
    fun known(data: CycleData): Int {
        val starts = data.bleeds.mapTo(mutableSetOf()) { it.startDate }
        val answered = data.days.mapTo(mutableSetOf()) { it.date }
        return (periods.map { it.first } + openStarts).count { it in starts } + days.count { it.date in answered }
    }

    fun data(zone: ZoneId, now: Instant): CycleData {
        val today = now.atZone(zone).toLocalDate()
        val bleeds = periods.filter { it.first <= today }.map { (first, last) ->
            // The same file read twice gives the same names, so nothing is entered twice.
            Bleed(
                "import-$first", first.atStartOfDay(zone).toInstant(),
                if (last >= today) null else last.atTime(23, 59).atZone(zone).toInstant(), zone.id, updatedAt = OLD,
            )
        }
        val unknown = openStarts.filter { it <= today }.map { first ->
            Bleed("import-$first", first.atStartOfDay(zone).toInstant(), null, zone.id, endUnknown = true, updatedAt = OLD)
        }
        // Nothing that is imported pauses prayer: every stretch waits for her decision.
        val worship = (bleeds + unknown).map { WorshipSpan("${it.id}-pause", it.id, it.start, it.knownEnd, Worship.UNRESOLVED, OLD) }
        return CycleData.of(bleeds + unknown + worship + days.filter { it.date <= today }.map { it.copy(updatedAt = OLD) })
    }

    private companion object {
        /** Older than anything typed in here, which therefore always wins. */
        val OLD: Instant = Instant.ofEpochSecond(1)
    }
}

/**
 * Reads exports of Clue, Flo, drip and similar apps: JSON, CSV or a ZIP with such files. The formats
 * are not published and change, so it looks for what the values mean instead of for one exact form.
 */
object CycleImport {
    private const val LARGEST = 40_000_000
    private val START_KEYS = listOf("period_start_date", "periodstart", "periodstartdate", "start_date", "startdate", "start", "from", "begin")
    private val END_KEYS = listOf("period_end_date", "periodend", "periodenddate", "end_date", "enddate", "end", "to")
    private val DATE_KEYS = listOf("date", "day", "logged_at", "datetime")
    private val FLOW_KEYS = listOf("period", "flow", "bleeding", "menstruation", "menstrual flow", "period flow", "spotting")
    private val FLOWS = mapOf(
        "spotting" to 1, "light" to 2, "medium" to 3, "normal" to 3, "moderate" to 3, "heavy" to 4, "strong" to 4, "very heavy" to 4,
        "super heavy" to 4,
    )
    private val SYMPTOMS = mapOf(
        "cramps" to Symptom.CRAMPS, "cramp" to Symptom.CRAMPS, "period cramps" to Symptom.CRAMPS, "headache" to Symptom.HEADACHE,
        "migraine" to Symptom.HEADACHE, "back pain" to Symptom.BACK_PAIN, "backache" to Symptom.BACK_PAIN, "lower back" to Symptom.BACK_PAIN,
        "fatigue" to Symptom.TIRED, "tired" to Symptom.TIRED, "exhausted" to Symptom.TIRED, "low energy" to Symptom.TIRED,
        "bloating" to Symptom.BLOATING, "bloated" to Symptom.BLOATING, "acne" to Symptom.ACNE, "pimples" to Symptom.ACNE,
        "nausea" to Symptom.NAUSEA, "nauseated" to Symptom.NAUSEA, "cravings" to Symptom.CRAVINGS, "low spirits" to Symptom.LOW_SPIRITS,
        "depressed" to Symptom.LOW_SPIRITS,
    )
    private val SIGNS = mapOf(
        "happy" to Sign.HAPPY, "calm" to Sign.CALM, "energetic" to Sign.ENERGETIC, "energized" to Sign.ENERGETIC, "sensitive" to Sign.SENSITIVE,
        "irritated" to Sign.IRRITABLE, "irritable" to Sign.IRRITABLE, "angry" to Sign.IRRITABLE, "anxious" to Sign.ANXIOUS, "stressed" to Sign.ANXIOUS,
        "sad" to Sign.SAD, "unfocused" to Sign.UNFOCUSED, "tender breasts" to Sign.BREAST_TENDER, "breast tenderness" to Sign.BREAST_TENDER,
        "leg pain" to Sign.LEG_PAIN, "joint pain" to Sign.JOINT_PAIN, "dizziness" to Sign.DIZZY, "dizzy" to Sign.DIZZY, "fever" to Sign.FEVER,
        "hot flashes" to Sign.HOT_FLUSH, "hot flushes" to Sign.HOT_FLUSH, "chills" to Sign.CHILLS, "insomnia" to Sign.INSOMNIA,
        "constipation" to Sign.CONSTIPATION, "constipated" to Sign.CONSTIPATION, "diarrhea" to Sign.DIARRHOEA, "diarrhoea" to Sign.DIARRHOEA,
        "gassy" to Sign.GAS, "gas" to Sign.GAS, "oily" to Sign.OILY_SKIN, "clots" to Sign.CLOTS, "blood clots" to Sign.CLOTS,
        "sticky" to Sign.STICKY, "creamy" to Sign.CREAMY, "watery" to Sign.WATERY, "egg white" to Sign.EGG_WHITE, "eggwhite" to Sign.EGG_WHITE,
        "unusual" to Sign.UNUSUAL, "atypical" to Sign.UNUSUAL, "no discharge" to Sign.NO_DISCHARGE,
        "pain medicine" to Sign.PAINKILLER, "painkiller" to Sign.PAINKILLER,
    )

    /** Null when the file is nothing of the kind. */
    fun read(bytes: ByteArray, monthFirst: Boolean = false, columns: ImportColumns? = null): ImportFound? {
        val collector = Collector(monthFirst, columns?.takeIf { !it.isEmpty })
        for (text in textsOf(bytes)) {
            val start = text.trimStart().firstOrNull()
            if (start == '{' || start == '[') {
                try {
                    collector.walk(Json.parseToJsonElement(text), "")
                } catch (_: SerializationException) {
                    continue
                }
            } else {
                collector.table(text)
            }
        }
        return collector.result().takeIf { !it.isEmpty || it.table != null }
    }

    private fun textsOf(bytes: ByteArray): List<String> {
        if (bytes.size < 4 || bytes.size > LARGEST) return emptyList()
        if (bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) return listOfNotNull(plain(bytes))
        return try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var left = LARGEST
                buildList {
                    for (entry in generateSequence { zip.nextEntry }) {
                        val name = entry.name.lowercase()
                        if (entry.isDirectory || listOf(".json", ".csv", ".txt").none(name::endsWith)) continue
                        // A small archive can hold a huge file; no more than [LARGEST] is ever unpacked.
                        val content = readAtMost(zip, left) ?: break
                        left -= content.size
                        plain(content)?.let(::add)
                    }
                }
            }
        } catch (_: IOException) {
            emptyList()
        }
    }

    private fun readAtMost(from: ZipInputStream, most: Int): ByteArray? {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = from.read(buffer)
            if (count < 0) return output.toByteArray()
            if (output.size() + count > most) return null
            output.write(buffer, 0, count)
        }
    }

    /** Null for anything that is not text, such as an encrypted copy of this app. */
    private fun plain(bytes: ByteArray): String? = bytes.decodeToString().removePrefix("\uFEFF").takeIf { text -> text.take(2000).none { it == '\uFFFD' || it == '\u0000' } }

    private fun word(text: String) = text.trim().lowercase().replace('_', ' ').replace('-', ' ')

    private class Collector(private val monthFirst: Boolean, private val columns: ImportColumns?) {
        private var table: ImportTable? = null
        private val periods = sortedMapOf<LocalDate, LocalDate>()
        private val starts = mutableSetOf<LocalDate>()
        private val days = sortedMapOf<LocalDate, DayLog>()
        private val bled = sortedSetOf<LocalDate>()
        private var ambiguous = false

        fun walk(element: JsonElement, path: String) {
            when (element) {
                is JsonArray -> element.forEach { walk(it, path) }
                is JsonPrimitive -> Unit
                is JsonObject -> {
                    val keys = element.entries.associate { it.key.lowercase() to it.value }
                    val isPeriod = "period" in path || keys.keys.any { it.startsWith("period") && "start" in it }
                    val from = START_KEYS.firstNotNullOfOrNull { keys[it].text() }?.let(::date)
                    if (isPeriod && from != null) {
                        range(from, END_KEYS.firstNotNullOfOrNull { keys[it].text() }?.let(::date))
                    } else {
                        DATE_KEYS.firstNotNullOfOrNull { keys[it].text() }?.let(::date)?.let { describe(it, keys) }
                    }
                    element.forEach { (key, value) -> walk(value, "$path/${key.lowercase()}") }
                }
            }
        }

        private fun describe(date: LocalDate, keys: Map<String, JsonElement>) {
            val rest = keys.filterKeys { it !in DATE_KEYS }
            val named = listOf("type", "category", "name").mapNotNull { rest[it].text()?.let(::word) }
            val flowPart = rest.entries.firstOrNull { word(it.key) in FLOW_KEYS }?.value
            val leaves = rest.values.flatMap(::leaves).map(::word)
            when {
                flowPart != null -> flow(date, leaves(flowPart).map(::word))
                named.any { it in FLOW_KEYS } -> flow(date, leaves + named.filter { it == "spotting" })
            }
            leaves.forEach { sign(date, it) }
        }

        private fun leaves(element: JsonElement): List<String> = when (element) {
            is JsonArray -> element.flatMap(::leaves)
            is JsonObject -> element.values.flatMap(::leaves)
            is JsonPrimitive -> listOfNotNull(element.text())
        }

        private fun flow(date: LocalDate, words: List<String>) {
            val strength = words.firstNotNullOfOrNull(FLOWS::get)
            if (strength != null) change(date) { it.copy(flow = maxOf(it.flow ?: 0, strength)) }
            if (strength != 1 && words.none { it in NOTHING }) bled += date
        }

        private fun sign(date: LocalDate, word: String) {
            SYMPTOMS[word]?.let { found -> change(date) { it.copy(symptoms = it.symptoms + found) } }
            SIGNS[word]?.let { found -> change(date) { it.copy(signs = it.signs + found) } }
        }

        /** Rows of days or of whole periods, by the names of the columns. */
        fun table(text: String) {
            val rows = rows(text)
            val head = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return
            if (table == null && rows.size > 1 && head.size > 1) table = ImportTable(rows.first().map { it.trim().take(40) }, rows.drop(1).take(3))
            fun column(vararg names: String) = head.indexOfFirst { title -> names.any { it in title } }.takeIf { it >= 0 }
            // What was chosen by hand wins over the names of the columns.
            val from = if (columns != null) columns.start else column("start", "begin")
            val to = if (columns != null) columns.end else column("end", "finish", "stop")
            val length = head.indexOfFirst { ("period" in it || "bleed" in it) && ("length" in it || "duration" in it || "days" in it) }.takeIf { it >= 0 }
            val day = if (columns != null) columns.day else head.indexOfFirst { it == "date" || it == "day" || it.endsWith("date") }.takeIf { it >= 0 }
            for (row in rows.drop(1)) {
                if (from != null) {
                    val first = row.getOrNull(from)?.let(::date) ?: continue
                    val last = to?.let { row.getOrNull(it) }?.let(::date)
                        ?: length?.let { row.getOrNull(it) }?.trim()?.toIntOrNull()?.takeIf { it in 1..60 }?.let { first.plusDays(it - 1L) }
                    range(first, last)
                    continue
                }
                val date = row.getOrNull(day ?: return)?.let(::date) ?: continue
                row.forEachIndexed { index, cell ->
                    if (index != day) cell(date, if (index == columns?.flow) "flow" else head.getOrNull(index).orEmpty(), cell.trim(), row, head)
                }
            }
        }

        private fun cell(date: LocalDate, title: String, value: String, row: List<String>, head: List<String>) {
            if (value.isEmpty()) return
            val said = word(value)
            val name = word(title.substringAfterLast(".").takeIf { it != "value" } ?: title.substringBefore("."))
            val kind = head.indexOfFirst { it == "type" || it == "category" }.takeIf { it >= 0 }?.let { row.getOrNull(it) }?.let(::word)
            when {
                "exclude" in title -> Unit
                title == "bleeding.value" -> value.toDoubleOrNull()?.toInt()?.takeIf { it in 0..3 }?.let { strength ->
                    change(date) { it.copy(flow = strength + 1) }
                    if (strength > 0) bled += date
                }
                "temperature" in title -> value.replace(',', '.').toDoubleOrNull()?.takeIf { it in 34.0..43.0 }
                    ?.let { degrees -> change(date) { it.copy(temperature = (degrees * 100).roundToInt()) } }
                name.startsWith("note") -> change(date) { it.copy(note = value.take(1000)) }
                FLOW_KEYS.any { it == name } || (kind in FLOW_KEYS && name in listOf("value", "option", "subcategory")) -> {
                    val strength = value.toDoubleOrNull()?.toInt()
                    if (strength == null) flow(date, listOf(said))
                    else if (strength > 0) {
                        bled += date
                        // One to three is a strength; other numbers have a meaning only that app knows.
                        if (strength in 1..3 && name != "period") change(date) { it.copy(flow = strength + 1) }
                    }
                }
                said in YES -> sign(date, name)
                else -> value.split(',', ';', '|', '/').forEach { sign(date, word(it)) }
            }
        }

        /** Commas, semicolons or tabs, with quotes around cells that contain them. */
        private fun rows(text: String): List<List<String>> {
            val first = text.lineSequence().firstOrNull().orEmpty()
            val separator = listOf(',', ';', '\t').maxBy { sign -> first.count { it == sign } }
            if (first.none { it == separator }) return emptyList()
            val rows = mutableListOf<List<String>>()
            var row = mutableListOf<String>()
            val cell = StringBuilder()
            var quoted = false
            var at = 0
            while (at < text.length) {
                val sign = text[at]
                when {
                    quoted && sign == '"' && text.getOrNull(at + 1) == '"' -> { cell.append('"'); at++ }
                    sign == '"' -> quoted = !quoted
                    !quoted && sign == separator -> { row += cell.toString(); cell.clear() }
                    !quoted && sign == '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = mutableListOf() }
                    sign != '\r' -> cell.append(sign)
                }
                at++
            }
            if (cell.isNotEmpty() || row.isNotEmpty()) rows += row + cell.toString()
            return rows.filter { cells -> cells.any(String::isNotBlank) }
        }

        private fun range(from: LocalDate, to: LocalDate?) {
            if (to == null || to < from || ChronoUnit.DAYS.between(from, to) > 60) starts += from else periods[from] = to
        }

        private fun change(date: LocalDate, edit: (DayLog) -> DayLog) {
            days[date] = edit(days[date] ?: DayLog(date))
        }

        private fun date(text: String): LocalDate? {
            val numbers = DATE.find(text.trim()) ?: return SHORT.matchEntire(text.trim().substringBefore(' '))?.destructured?.let { (a, b, year) ->
                val one = a.toInt()
                val two = b.toInt()
                if (one <= 12 && two <= 12 && one != two) ambiguous = true
                val monthLeads = two > 12 || (one <= 12 && monthFirst)
                valid(year.toInt(), if (monthLeads) one else two, if (monthLeads) two else one)
            }
            return numbers.destructured.let { (year, month, day) -> valid(year.toInt(), month.toInt(), day.toInt()) }
        }

        private fun valid(year: Int, month: Int, day: Int): LocalDate? = try {
            LocalDate.of(year, month, day).takeIf { year in 1980..2100 }
        } catch (_: DateTimeException) {
            null
        }

        fun result(): ImportFound {
            // Days of bleeding with at most one day between them belong together.
            val groups = mutableListOf<Pair<LocalDate, LocalDate>>()
            for (day in bled) {
                val last = groups.lastOrNull()
                if (last != null && ChronoUnit.DAYS.between(last.second, day) <= 2) groups[groups.lastIndex] = last.first to day else groups += day to day
            }
            val known = periods.map { it.key to it.value }
            val more = groups.filter { (first, last) -> known.none { it.first <= last && first <= it.second } }
            val all = (known + more).sortedBy { it.first }
            return ImportFound(
                all, days.values.filterNot { it.isEmpty }.sortedBy { it.date },
                starts.filter { start -> all.none { start >= it.first && start <= it.second } }.sorted(), ambiguous, table,
            )
        }

        private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.content?.takeIf { it != "null" }
    }

    private val DATE = Regex("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})")
    private val SHORT = Regex("(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4})")
    private val YES = setOf("true", "yes", "x", "1")
    private val NOTHING = setOf("none", "no", "false", "0", "no flow", "excluded")
}
