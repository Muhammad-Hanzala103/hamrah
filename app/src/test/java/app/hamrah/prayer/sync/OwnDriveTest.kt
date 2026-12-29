// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The folder of the app in a Drive that is invented here. */
class OwnDriveTest {
    private val files = linkedMapOf<String, Pair<String, String>>()
    private val calls = mutableListOf<OwnDrive.Call>()
    private var breaksAt: String? = null
    private var next = 1

    private val drive = OwnDrive { call ->
        calls += call
        if (call.method == breaksAt) throw IOException("gone")
        assertEquals("ya29.token", call.token)
        when (call.method) {
            "GET" -> if ("alt=media" in call.url) files.getValue(call.url.substringAfter("files/").substringBefore('?')).second + "\n" else {
                assertTrue("only the hidden folder is looked at", "spaces=appDataFolder" in call.url)
                files.entries.reversed().joinToString(",", """{"files":[""", "]}") { """{"id":"${it.key}","name":"${it.value.first}"}""" }
            }
            "POST" -> {
                val (about, content) = checkNotNull(call.body).split("--hamrah-7c1e0a").drop(1).map { it.substringAfter("\r\n\r\n").trim() }
                assertTrue("\"appDataFolder\"" in about)
                files["f${next++}"] = about.substringAfter("\"name\":\"").substringBefore('"') to content
                "{}"
            }
            "DELETE" -> "".also { files.remove(call.url.substringAfter("files/")) }
            else -> error(call.method)
        }
    }

    @Test
    fun `a new phone finds the key of its own account`() = runTest {
        drive.keep("ya29.token", "amina", "AAAA-BBBB")
        drive.keep("ya29.token", "bilal", "CCCC-DDDD")
        assertEquals(listOf("AAAA-BBBB"), drive.find("ya29.token", "amina"))
        assertEquals(emptyList<String>(), drive.find("ya29.token", "sara"))
    }

    @Test
    fun `a new key takes the place of the old one, and the same one is not written again`() = runTest {
        drive.keep("ya29.token", "amina", "OLD")
        drive.keep("ya29.token", "amina", "NEW")
        assertEquals(listOf("NEW"), drive.find("ya29.token", "amina"))
        calls.clear()
        drive.keep("ya29.token", "amina", "NEW")
        assertTrue(calls.all { it.method == "GET" })
    }

    @Test
    fun `there is never a moment without a key`() = runTest {
        drive.keep("ya29.token", "amina", "OLD")
        breaksAt = "DELETE"
        try {
            drive.keep("ya29.token", "amina", "NEW")
            fail()
        } catch (_: IOException) {
            breaksAt = null
        }
        assertEquals(listOf("NEW", "OLD"), drive.find("ya29.token", "amina"))
    }

    @Test
    fun `nothing but the hidden folder is asked for`() = assertEquals("https://www.googleapis.com/auth/drive.appdata", OwnDrive.SCOPE)
}
