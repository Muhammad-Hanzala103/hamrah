// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.time.LocalDate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectsTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    @Test
    fun `the answer of the server is understood`() {
        val answer = """{"khatms":[{"id":"k","group":"g","title":"Ramadan","ends":"2027-03-09","by":"a","parts":[
            {"part":1,"person":"a","done":true},{"part":2,"person":"a","done":false},{"part":3,"person":null,"done":false}]}],
            "goals":[{"id":"z","group":"g","kind":"DUROOD","title":"","target":100,"ends":null,"by":null,"total":130,"mine":30},
                {"id":"y","group":"g","kind":"SOMETHING_NEW","title":"x","target":100,"ends":null,"by":"b","total":25,"mine":0}]}"""
        val projects = json.decodeFromString(Projects.serializer(), answer)
        val khatm = projects.khatms.single()
        assertEquals(LocalDate.of(2027, 3, 9), khatm.ends)
        assertEquals(1, khatm.done)
        assertEquals(1, khatm.free)
        assertEquals(listOf(2), khatm.openOf("a"))
        assertTrue("nobody has none", khatm.openOf(null).isEmpty())
        assertFalse(khatm.isComplete)
        assertTrue(khatm.copy(parts = khatm.parts.map { it.copy(person = "a", done = true) }).isComplete)
        val (durood, other) = projects.goals
        assertTrue(durood.isReached)
        assertEquals("never more than full", 1f, durood.progress)
        assertNull(durood.ends)
        assertEquals("a kind of a newer app", GoalKind.OTHER, other.kind)
        assertEquals(0.25f, other.progress)
    }

    @Test
    fun `places that were found by name`() {
        val answer = """{"results":[{"id":1,"name":"Bradford","latitude":53.79391,"longitude":-1.75206,"country":"United Kingdom","admin1":"England","timezone":"Europe/London"},
            {"id":2,"name":"Singapore","latitude":1.28967,"longitude":103.85007,"country":"Singapore","admin1":"Singapore"},
            {"id":3,"name":"Broken","latitude":530.0,"longitude":0.0}],"generationtime_ms":0.6}"""
        val found = PlaceSearch.parse(answer)!!
        assertEquals(listOf("Bradford", "Singapore"), found.map { it.name })
        assertEquals("England · United Kingdom", found[0].region)
        assertEquals("Singapore", found[1].region)
        assertEquals("nothing under this name", emptyList<FoundPlace>(), PlaceSearch.parse("""{"generationtime_ms":0.3}"""))
        assertNull(PlaceSearch.parse("<html>"))
        assertEquals("Bradford", PlaceSearch.near(found, found[0].point)!!.first.name)
        assertNull(PlaceSearch.near(found, found[0].point.copy(latitude = 55.0)))
    }
}
