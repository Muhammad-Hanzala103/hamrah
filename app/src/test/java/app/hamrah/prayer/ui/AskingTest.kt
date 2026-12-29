// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.fragment.app.FragmentActivity
import org.junit.Assert.assertTrue
import org.junit.Test

class AskingTest {
    /** Before fragment 1.3 the activity refused the request codes of Compose, and every question for a permission ended the app. */
    @Test
    fun `the activity takes the requests of Compose`() {
        assertTrue(FragmentActivity::class.java.declaredMethods.none { it.name == "checkForValidRequestCode" })
    }
}
