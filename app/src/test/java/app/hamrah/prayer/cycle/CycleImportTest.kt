// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import app.hamrah.prayer.data.Symptom
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All files here are invented; they only follow the shape of the exports. */
class CycleImportTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private fun day(text: String) = LocalDate.parse(text)
    private fun read(text: String, monthFirst: Boolean = false) = CycleImport.read(text.toByteArray(), monthFirst)

    @Test
    fun `an old Clue file`() {
        val found = read(
            """{"data":[{"day":"2026-03-01T00:00:00Z","period":"heavy","pain":["cramps"]},{"day":"2026-03-02T00:00:00Z","period":"medium"},
            {"day":"2026-03-03T00:00:00Z","period":"light"},{"day":"2026-03-20T00:00:00Z","period":"spotting"},{"day":"2026-03-29T00:00:00Z","period":"heavy"}]}""",
        )!!
        assertEquals(listOf(day("2026-03-01") to day("2026-03-03"), day("2026-03-29") to day("2026-03-29")), found.periods)
        assertEquals(setOf(Symptom.CRAMPS), found.days.first().symptoms)
        assertEquals(listOf(4, 3, 2, 1, 4), found.days.map { it.flow })
    }

    @Test
    fun `a new Clue file inside a zip`() {
        val json = """[{"date":"2026-05-01","type":"period","value":{"option":"heavy"}},{"date":"2026-05-02","type":"period","value":{"option":"light"}},
            {"date":"2026-05-02","type":"feelings","value":[{"option":"anxious"}]},{"date":"2026-05-10","type":"spotting","value":{"option":"red"}}]"""
        val zip = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use {
                it.putNextEntry(ZipEntry("measurements.json"))
                it.write(json.toByteArray())
            }
        }.toByteArray()
        val found = CycleImport.read(zip)!!
        assertEquals(listOf(day("2026-05-01") to day("2026-05-02")), found.periods)
        assertTrue(found.days.any { Sign.ANXIOUS in it.signs })
    }

    @Test
    fun `a Flo file with whole periods`() {
        val found = read(
            """{"operationalData":{"cycles":[{"period_start_date":"2026-01-05 00:00:00","period_end_date":"2026-01-10 00:00:00"},
            {"period_start_date":"2026-02-02 00:00:00","period_end_date":null}]}}""",
        )!!
        assertEquals(listOf(day("2026-01-05") to day("2026-01-10")), found.periods)
        assertEquals("an end is never made up", 1, found.openStarts.size)
        val data = found.data(zone, Instant.parse("2026-03-10T08:00:00Z"))
        assertEquals("it is kept, marked as unknown and not as going on", 1, data.bleeds.count { it.endUnknown })
        assertTrue(data.bleeds.none { it.isOpen })
        assertNull("an unknown end is no length", data.bleeds.first { it.endUnknown }.endDate)
        assertFalse("nothing imported pauses prayer", CycleRules.pauses(data, Instant.parse("2026-02-02T08:00:00Z"), zone).isQuiet(Instant.parse("2026-02-02T08:00:00Z")))
    }

    @Test
    fun `columns can be chosen by hand and doubles are counted`() {
        val text = "Aghaz,Ikhtitam,Kuch\n2026-01-01,2026-01-05,x\n2026-01-29,2026-02-02,y\n"
        val unknown = read(text)!!
        assertTrue("the names say nothing", unknown.isEmpty)
        assertEquals(listOf("Aghaz", "Ikhtitam", "Kuch"), unknown.table!!.head)
        val found = CycleImport.read(text.toByteArray(), columns = ImportColumns(start = 0, end = 1))!!
        assertEquals(2, found.periods.size)
        val own = CycleData(bleeds = listOf(Bleed("own", day("2026-01-01").atTime(9, 0).atZone(zone).toInstant(), null, zone.id, endUnknown = true, updatedAt = Instant.EPOCH)))
        assertEquals(1, found.known(own))
        assertEquals(0, found.known(CycleData()))
        val byDay = CycleImport.read("Tareekh,Bahao\n2026-01-01,heavy\n2026-01-02,light\n".toByteArray(), columns = ImportColumns(day = 0, flow = 1))!!
        assertEquals(day("2026-01-01") to day("2026-01-02"), byDay.periods.single())
    }

    @Test
    fun `tables of days and of periods`() {
        val drip = read("date,temperature.value,bleeding.value,bleeding.exclude,note.value\n2026-04-01,36.55,2,false,\"a, b\"\n2026-04-02,,3,false,\n2026-04-09,,0,false,\n")!!
        assertEquals(listOf(day("2026-04-01") to day("2026-04-02")), drip.periods)
        assertEquals(3655, drip.days.first().temperature)
        assertEquals("a, b", drip.days.first().note)
        val simple = read("Start Date;End Date\n2026-06-01;2026-06-05\n2026-06-29;2026-07-03\n")!!
        assertEquals(2, simple.periods.size)
    }

    @Test
    fun `dates that can be read in two ways are pointed out`() {
        val text = "start,end\n03/04/2026,07/04/2026\n"
        assertTrue(read(text)!!.ambiguous)
        assertEquals(day("2026-04-03") to day("2026-04-07"), read(text)!!.periods.single())
        assertEquals("03/04 is the fourth of March there, and 7 April a month later is no period", 0, read("start,end\n03/04/2026,03/03/2026\n", monthFirst = true)!!.periods.size)
        assertFalse(read("start,end\n13/04/2026,17/04/2026\n")!!.ambiguous)
    }

    @Test
    fun `other files are nothing`() {
        assertNull(read("hello"))
        assertNull(read("""{"name":"x"}"""))
        assertNull(CycleImport.read(ByteArray(500) { it.toByte() }))
        assertNull(CycleImport.read(ByteArray(0)))
    }

    @Test
    fun `reading a file twice adds nothing, and own entries win`() {
        val now = Instant.parse("2026-07-10T08:00:00Z")
        val file = read("start,end\n2026-06-01,2026-06-05\n2026-07-08,2026-07-10\n")!!.data(zone, now)
        assertEquals("one that reaches today goes on", 1, file.bleeds.count { it.end == null })
        val once = merge(CycleData(), file, now).first
        val twice = merge(once, file, now).first
        assertEquals(once.bleeds.map { it.id }, twice.bleeds.map { it.id })
        assertEquals(2, twice.bleeds.size)
        val own = CycleData(days = listOf(DayLog(day("2026-06-01"), pain = 3, updatedAt = now)))
        val foreign = CycleData(days = listOf(DayLog(day("2026-06-01"), pain = 9, updatedAt = Instant.ofEpochSecond(1))))
        assertEquals(3, merge(own, foreign, now).first.days.single().pain)
    }
}
