// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    private val all = listOf("QURAN", "NAMAZ", "DUAS", "GROUPS", "HADITH", "FASTS", "QIBLA", "GIFTS", "MOON", "PERIOD").toSet()
    private fun of(count: Int, style: HomeStyle = HomeStyle.SWIPE) = HomeLayout(all.take(count), style = style)

    @Test
    fun `the first launch shows four, and plus on the next page`() {
        val pages = HomeLayout().pages(all)
        assertEquals(listOf("QURAN", "NAMAZ", "DUAS", "GROUPS"), pages[0])
        assertEquals(listOf<String?>(null, null, null, null), pages[1])
        assertEquals(2, pages.size)
    }

    @Test
    fun `the fifth goes to the second page and plus follows it`() {
        val pages = HomeLayout().add("HADITH").pages(all)
        assertEquals(listOf("HADITH", null, null, null), pages[1])
        assertEquals(2, pages.size)
    }

    @Test
    fun `after eight there is a third page for the ninth`() {
        assertEquals(3, of(8).pages(all).size)
        assertTrue(of(8).pages(all)[2].all { it == null })
        assertEquals("MOON", of(9).pages(all)[2][0])
    }

    @Test
    fun `two rows hold eight and the ninth begins a page`() {
        assertEquals(listOf(8, 8), of(8, HomeStyle.TWO_ROWS).pages(all).map { it.size })
        val nine = of(9, HomeStyle.TWO_ROWS).pages(all)
        assertEquals(all.take(8), nine[0])
        assertEquals("MOON", nine[1][0])
        assertNull(nine[1][1])
        assertEquals(1, HomeLayout(style = HomeStyle.TWO_ROWS).pages(all).size)
    }

    @Test
    fun `changing the style keeps every shortcut in its order`() {
        val nine = of(9)
        for (style in HomeStyle.entries) assertEquals(all.take(9), nine.copy(style = style).pages(all).flatten().filterNotNull())
    }

    @Test
    fun `nothing appears twice`() {
        val layout = HomeLayout().add("QURAN").add("HADITH").add("HADITH")
        assertEquals(5, layout.pages(all).flatten().filterNotNull().size)
        assertEquals(1, HomeLayout(listOf("QURAN", "QURAN")).shown(all).size)
    }

    @Test
    fun `replace takes the place, and changes places with one that is there`() {
        assertEquals(listOf("QURAN", "NAMAZ", "PERIOD", "GROUPS"), HomeLayout().replace("DUAS", "PERIOD").tiles)
        assertEquals(listOf("DUAS", "NAMAZ", "QURAN", "GROUPS"), HomeLayout().replace("QURAN", "DUAS").tiles)
        assertEquals(HomeLayout(), HomeLayout().replace("MOON", "DUAS"))
    }

    @Test
    fun `hidden ones keep their place`() {
        val hidden = HomeLayout().toggleHidden("NAMAZ")
        assertEquals(listOf("QURAN", "DUAS", "GROUPS"), hidden.shown(all))
        assertEquals(HomeLayout(), hidden.toggleHidden("NAMAZ"))
        assertEquals(HomeLayout(), hidden.add("NAMAZ"))
    }

    @Test
    fun `the order changes by one step and stops at the ends`() {
        assertEquals(listOf("NAMAZ", "QURAN", "DUAS", "GROUPS"), HomeLayout().move("QURAN", forward = true).tiles)
        assertEquals(HomeLayout(), HomeLayout().move("QURAN", forward = false))
        assertEquals(HomeLayout(), HomeLayout().move("GROUPS", forward = true))
        assertEquals(HomeLayout(), HomeLayout().move("MOON", forward = true))
    }

    @Test
    fun `the private area is not there for the other person and nothing is lost`() {
        val layout = HomeLayout().replace("DUAS", "PERIOD")
        assertEquals(listOf("QURAN", "NAMAZ", "GROUPS"), layout.shown(all - "PERIOD"))
        assertTrue("PERIOD" in layout.tiles)
    }

    @Test
    fun `start again keeps the style, and storage keeps everything`() {
        val layout = of(9, HomeStyle.TWO_ROWS).toggleHidden("MOON").copy(discreet = false)
        assertEquals(HomeLayout(style = HomeStyle.TWO_ROWS, discreet = false), layout.reset())
        assertEquals(layout, Json.decodeFromString(HomeLayout.serializer(), Json.encodeToString(HomeLayout.serializer(), layout)))
        // A phone that comes from an older build has nothing stored yet.
        assertEquals(HomeLayout(), Json.decodeFromString(HomeLayout.serializer(), "{}"))
    }
}