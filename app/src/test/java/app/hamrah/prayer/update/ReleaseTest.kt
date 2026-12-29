// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.update

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    @Test
    fun `versions are compared number by number`() {
        assertTrue(Release.isNewer("1.0.1", "1.0.0"))
        assertTrue("ten is more than nine", Release.isNewer("1.10.0", "1.9.9"))
        assertTrue(Release.isNewer("2.0", "1.9.9"))
        assertFalse(Release.isNewer("1.0", "1.0.0"))
        assertFalse(Release.isNewer("1.0.0", "1.0.1"))
        assertFalse("no version at all", Release.isNewer("nightly", "1.0.0"))
    }

    @Test
    fun `the answer of GitHub and an announcement of the moon are understood`() {
        val json = Json { ignoreUnknownKeys = true }
        val release = json.decodeFromString<Release>("""{"tag_name":"v1.2.0","body":"New","draft":false,"prerelease":false,"id":5}""")
        assertEquals("1.2.0", release.versionName)
        val moon = json.decodeFromString<Map<String, MoonSighting>>("""{"PK":{"from":"2027-02-08","offset":-1}}""")
        assertEquals(MoonSighting("2027-02-08", -1), moon["PK"])
    }
}
