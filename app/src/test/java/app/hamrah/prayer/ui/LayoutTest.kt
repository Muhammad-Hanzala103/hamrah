// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import app.hamrah.prayer.data.Library
import app.hamrah.prayer.data.Section
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    @Test
    fun `a long value never squeezes the name of its row`() {
        assertEquals("both fit", 200, valueWidth(1000, 300, 200))
        // "Read from" beside "Compass, gravity and gyroscope together".
        assertEquals("the name keeps its line", 700, valueWidth(1000, 300, 1500))
        assertEquals("two long texts share the row", 500, valueWidth(1000, 1400, 1500))
        assertEquals(400, valueWidth(1000, 1400, 400))
        assertEquals(0, valueWidth(0, 10, 10))
    }

    @Test
    fun `the sun goes from sunrise to sunset and below the line at night`() {
        val rise = Instant.parse("2026-12-28T02:00:00Z")
        val set = Instant.parse("2026-12-28T12:00:00Z")
        fun at(time: String) = sunPlace(rise, set, Instant.parse(time))
        assertEquals(0.0, at("2026-12-28T02:00:00Z"), 0.001)
        assertEquals(0.5, at("2026-12-28T07:00:00Z"), 0.001)
        assertEquals(1.0, at("2026-12-28T12:00:00Z"), 0.001)
        assertEquals("the middle of the night", 1.5, at("2026-12-28T19:00:00Z"), 0.001)
        assertEquals("before sunrise it is still that night", 1.5, at("2026-12-27T19:00:00Z"), 0.001)
    }

    @Test
    fun `both creeds stand with the Kalimas under their own names`() = runBlocking {
        val creeds = Library({ File("src/main/assets/$it").inputStream() }).topics(Section.BASICS).filter { it.id == "beliefs" || it.id == "mujmal" }.map(::creedAlone)
        assertEquals(listOf("Iman e Mufassal", "Iman e Mujmal"), creeds.map { it.title[2] })
        assertEquals(listOf("ایمانِ مفصل", "ایمانِ مجمل"), creeds.map { it.title[1] })
        assertTrue(creeds.all { it.points.size == 1 && it.entries.single().arabic!!.startsWith("اٰمَنْتُ") })
    }
}
