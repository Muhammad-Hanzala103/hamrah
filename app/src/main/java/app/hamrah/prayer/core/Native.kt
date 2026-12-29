// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core

/**
 * The part of the app that is written in Rust, see the folder core/ of the project: prayer times, Qibla, moon, Hijri
 * calendar, Zakat, search in texts and encryption. A result of null means that it failed, for instance with a wrong key.
 */
internal object Native {
    init {
        // Tests on a computer name the library that was built for it.
        System.getProperty("hamrah.core")?.let(System::load) ?: System.loadLibrary("hamrah_core")
    }

    /** Seconds since 1970, see sun.rs for the order. [highLatitude]: 0 middle of the night, 1 a seventh, 2 by the angle. */
    external fun prayerTimes(
        epochDay: Long, latitude: Double, longitude: Double, fajrAngle: Double, ishaAngle: Double, ishaMinutes: Double, maghribAngle: Double,
        shadow: Double, highLatitude: Int,
    ): LongArray

    external fun kilometres(latitude: Double, longitude: Double, toLatitude: Double, toLongitude: Double): Double
    external fun qiblaDistance(latitude: Double, longitude: Double): Double
    external fun qiblaBearing(latitude: Double, longitude: Double): Double

    external fun moonElongation(at: Long): Double
    external fun moonIllumination(at: Long): Double
    external fun moonAltitude(at: Long, latitude: Double, longitude: Double): Double
    external fun moonNext(after: Long, elongation: Double): Long
    external fun moonVisible(from: Long, to: Long, latitude: Double, longitude: Double): LongArray?
    external fun moonRiseAndSet(from: Long, to: Long, latitude: Double, longitude: Double): LongArray

    external fun hijriOf(epochDay: Long): IntArray?
    external fun hijriDay(year: Int, month: Int, day: Int): Long
    external fun hijriMonthLength(year: Int, month: Int): Int

    external fun zakat(wealth: DoubleArray): DoubleArray
    external fun goats(count: Int): Int
    external fun cows(count: Int): IntArray
    external fun camels(count: Int): IntArray

    external fun normal(text: String): String
    external fun words(query: String): Array<String>
    external fun distance(a: String, b: String, most: Int): Int
    external fun holding(lines: ByteArray, words: Array<String>): IntArray

    external fun stretch(password: ByteArray, salt: ByteArray, memoryKb: Int, passes: Int): ByteArray?
    external fun seal(key: ByteArray, id: ByteArray, plain: ByteArray): ByteArray?
    external fun open(key: ByteArray, id: ByteArray, sealed: ByteArray): ByteArray?
    external fun sealChunk(key: ByteArray, number: Long, last: Boolean, plain: ByteArray): ByteArray?
    external fun openChunk(key: ByteArray, number: Long, last: Boolean, sealed: ByteArray): ByteArray?
    external fun disguise(key: ByteArray, id: ByteArray): ByteArray?
    external fun expand(secret: ByteArray, label: ByteArray): ByteArray?
    external fun keyPair(): ByteArray?
    external fun publicKey(secret: ByteArray): ByteArray?
    external fun sealFor(sender: ByteArray, recipient: ByteArray, context: ByteArray, plain: ByteArray): ByteArray?
    external fun openFrom(recipient: ByteArray, sender: ByteArray, context: ByteArray, sealed: ByteArray): ByteArray?
}
