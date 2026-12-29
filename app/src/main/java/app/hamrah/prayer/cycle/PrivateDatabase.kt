// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import androidx.room.Database
import androidx.room.RoomDatabase

/** A file of its own, so that sync, backup and reports, which know only the other one, cannot reach it. */
@Database(entities = [PrivateRecord::class], version = 1, exportSchema = true)
abstract class PrivateDatabase : RoomDatabase() {
    abstract fun records(): PrivateDao
}