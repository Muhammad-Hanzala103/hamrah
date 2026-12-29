// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import app.hamrah.prayer.data.AyahRef
import app.hamrah.prayer.data.Gender
import app.hamrah.prayer.data.Profile
import app.hamrah.prayer.data.Surahs
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenMapTest {
    private val pages = searchablePages(Profile(gender = Gender.MALE))
    private fun first(text: String) = ScreenMap.find(text, pages) { "" }.firstOrNull()

    @Test
    fun `every page can be found`() {
        // A person is found by their name, not by words.
        for (page in Page.entries - Page.PERSON) assertTrue(page.name, ScreenMap.covers(page))
    }

    @Test
    fun `places in four languages`() {
        for (text in listOf("where is the qibla", "Qibla kahan hai", "قبلہ کہاں ہے", "أين القبلة")) assertEquals(text, Page.QIBLA, first(text))
        for (text in listOf("backup", "بیک اپ", "نسخة احتياطية", "restore my backup")) assertEquals(text, Page.BACKUP, first(text))
        for (text in listOf("change language", "zaban badalna", "زبان", "اللغة")) assertEquals(text, Page.LANGUAGE, first(text))
        for (text in listOf("logout", "sign out", "لاگ آؤٹ")) assertEquals(text, Page.ACCOUNT, first(text))
        assertEquals(Page.REMINDERS, first("notif"))
        for (text in listOf("aqiqah", "khatna", "عقیقہ", "العقيقة")) assertEquals(text, Page.NEWBORN, first(text))
    }

    @Test
    fun `a question of religion is no place, and asking words alone are none`() {
        assertNull(first("What should somebody do who forgot the second sitting"))
        assertNull(first("where open show"))
    }

    @Test
    fun `the private area is offered only to whoever says to be a woman`() {
        assertFalse(Page.PERIOD in searchablePages(Profile()))
        assertFalse(Page.PERIOD in ScreenMap.find("haiz", pages) { "" })
        assertTrue(Page.PERIOD in ScreenMap.find("haiz", searchablePages(Profile(gender = Gender.FEMALE))) { "" })
    }

    @Test
    fun `places in the quran by number and by name`() {
        for (text in listOf("2:255", "baqarah 255", "surah Al-Baqarah 255", "سورۃ البقرۃ 255", "البقرة ٢٥٥".replace("٢٥٥", "255"))) {
            assertEquals(text, AyahRef(2, 255), Surahs.placeIn(text))
        }
        for (text in listOf("yaseen", "Ya-Sin", "surah yasin", "یس")) assertEquals(text, AyahRef(36, 1), Surahs.placeIn(text))
        for (text in listOf("115:1", "What is witr", "mulk ki duaein", "")) assertNull(text, Surahs.placeIn(text))
    }

    @Test
    fun `links into the calendar`() {
        val today = LocalDate.of(2026, 12, 26)
        assertEquals(LocalDate.of(2026, 12, 12), dayFor("day:2026-12-12", today, -1))
        assertNull(dayFor("day:damaged", today, -1))
        assertNull(dayFor("report", today, -1))
        val meraj = dayFor("event:SHAB_E_MERAJ", today, -1)!!
        assertTrue(meraj >= today && meraj < today.plusDays(356))
        assertNull(dayFor("event:UNKNOWN", today, -1))
    }
}