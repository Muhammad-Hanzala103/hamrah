// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.debug

import android.content.Context
import androidx.compose.runtime.Composable
import app.hamrah.prayer.AppContainer
import app.hamrah.prayer.sync.FamilyView

/** The preview exists only in debug builds. This is all that a release build has of it. */
@Suppress("UNUSED_PARAMETER")
object PreviewTools {
    const val AVAILABLE = false

    fun family(context: Context, container: AppContainer): FamilyView? = null
    fun start(container: AppContainer) = Unit

    @Composable
    fun Banner() = Unit

    @Composable
    fun PreviewCard() = Unit
}
