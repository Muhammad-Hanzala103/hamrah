// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import java.io.IOException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
    private var onlyFolders = false

    private val drive = OwnDrive { call ->
        calls += call
        if (call.method == breaksAt) throw IOException("gone")
        assertEquals("ya29.token", call.token)
        when (call.method) {
            "GET" -> {
                assertTrue("only the hidden folder is looked at", "spaces=appDataFolder" in call.url)
                files.entries.reversed().joinToString(",", """{"files":[""", "]}") { """{"id":"${it.key}","name":"${it.value.first}","appProperties":{"key":"${it.value.second}"}}""" }
            }
            "POST" -> {
                val body = Json.parseToJsonElement(checkNotNull(call.body)).jsonObject
                assertTrue("no content, because the storage may be full", "upload" !in call.url)
                assertEquals("appDataFolder", body.getValue("parents").jsonArray.single().jsonPrimitive.content)
                if (onlyFolders && "folder" !in body.getValue("mimeType").jsonPrimitive.content) throw CloudDeniedException("full")
                files["f${next++}"] = body.getValue("name").jsonPrimitive.content to body.getValue("appProperties").jsonObject.getValue("key").jsonPrimitive.content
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
    fun `the key also finds a place when Google refuses files`() = runTest {
        onlyFolders = true
        drive.keep("ya29.token", "amina", "AAAA-BBBB")
        assertEquals(listOf("AAAA-BBBB"), drive.find("ya29.token", "amina"))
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
