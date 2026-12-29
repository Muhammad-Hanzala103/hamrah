// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core.sky

import app.hamrah.prayer.core.Native
import app.hamrah.prayer.core.time.GeoPoint

object Qibla {
    /** The shortest way over the ground. */
    fun distanceKm(from: GeoPoint): Double = Native.qiblaDistance(from.latitude, from.longitude)

    /** Great-circle direction to the Kaaba in degrees clockwise from true north. */
    fun bearing(from: GeoPoint): Double = Native.qiblaBearing(from.latitude, from.longitude)
}
