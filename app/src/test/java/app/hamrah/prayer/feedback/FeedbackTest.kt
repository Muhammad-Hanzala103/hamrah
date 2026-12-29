// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.feedback

import app.hamrah.prayer.ui.feedbackText
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FeedbackTest {
    @get:Rule
    val temporary = TemporaryFolder()
    private val clock = Clock.fixed(Instant.parse("2027-01-10T08:00:00Z"), ZoneOffset.UTC)
    private val folder get() = File(temporary.root, "feedback/own")
    private fun store() = FeedbackStore(folder, clock)

    private fun FeedbackStore.file(ending: String) = newFile(ending).apply { writeText("x") }.name

    @Test
    fun `what is being written survives a closed app`() {
        store().edit { it.copy(text = "half a sen", stars = 4) }
        assertEquals("half a sen", store().state.value.draft.text)
        assertEquals(4, store().state.value.draft.stars)
    }

    @Test
    fun `an empty one is not kept, a full one starts a fresh page`() {
        val store = store()
        assertNull(store.keep())
        store.edit { it.copy(text = "  The bell is late ", kind = FeedbackKind.IDEA, technical = false) }
        val kept = store.keep()!!
        assertEquals("The bell is late", kept.text)
        assertEquals(clock.millis(), kept.at)
        assertTrue(store.state.value.draft.isEmpty)
        assertFalse("the choice stays", store.state.value.draft.technical)
        assertEquals(listOf(kept), store().state.value.kept)
    }

    @Test
    fun `files go with what they belong to and no others`() {
        val store = store()
        val (first, second, voice) = listOf(store.file("jpg"), store.file("jpg"), store.file("m4a"))
        store.edit { it.copy(pictures = listOf(first, second), voice = voice) }
        store.edit { it.copy(pictures = it.pictures - first) }
        assertFalse(store.fileOf(first).exists())
        val kept = store.keep()!!
        assertTrue(store.fileOf(second).exists() && store.fileOf(voice).exists())
        store.update(kept.id) { it.copy(settled = true) }
        assertTrue(store.state.value.kept.single().settled)
        store.remove(kept.id)
        assertFalse(store.fileOf(second).exists() || store.fileOf(voice).exists())
        assertTrue(store().state.value.kept.isEmpty())
    }

    @Test
    fun `a damaged list is set aside and the page still opens`() {
        folder.mkdirs()
        File(folder, "list.json").writeText("{ broken")
        assertTrue(store().state.value.kept.isEmpty())
        assertTrue(File(folder, "list.damaged").exists())
    }

    @Test
    fun `the text says only what was entered`() {
        val feedback = Feedback("1", 0, stars = 3, text = " Nice ")
        assertEquals("App · Praise · ★★★☆☆\n[Home]\n\nNice", feedbackText(feedback, "Praise", "Home", "App", null))
        assertEquals("App · Problem\n\n---\nphone", feedbackText(Feedback("2", 0), "Problem", null, "App", "phone\n"))
    }
}
