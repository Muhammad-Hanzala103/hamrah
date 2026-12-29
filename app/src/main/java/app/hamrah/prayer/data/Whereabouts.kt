// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import app.hamrah.prayer.core.time.GeoPoint
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Where the phone is, so that prayer times, Qibla and weather move along on a journey. */
class Whereabouts(private val context: Context, private val settings: SettingsStore, private val clock: Clock) {
    private var triedAt = Instant.EPOCH

    val isAllowed: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** For opening the app. Never in the background, and only while the person wants to be followed. */
    suspend fun refresh() {
        val current = settings.settings.first()
        val now = clock.instant()
        if (!current.followPlace || !isAllowed || Duration.between(triedAt, now) < PAUSE) return
        triedAt = now
        val (place, fix) = read() ?: return
        val age = Duration.between(Instant.ofEpochMilli(current.placeFix?.at ?: 0), now)
        // Small steps change nothing that is shown.
        if (Cities.kilometres(current.place, place) >= NOTICED_KM || age > Duration.ofDays(1)) settings.setPlace(place, fix)
    }

    /** One approximate position; null without permission, or when the phone does not know. */
    @SuppressLint("MissingPermission") // Checked in the first line.
    suspend fun read(): Pair<GeoPoint, PlaceFix>? {
        if (!isAllowed) return null
        val manager = context.getSystemService(LocationManager::class.java)
        // Before Android 12 the satellites are closed to an app that may only know the approximate place.
        val provider = listOfNotNull(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S })
            .firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) } ?: return null
        return withTimeoutOrNull(20_000) {
            suspendCancellableCoroutine { continuation ->
                LocationManagerCompat.getCurrentLocation(
                    manager, provider, null as android.os.CancellationSignal?, ContextCompat.getMainExecutor(context),
                ) { location ->
                    if (continuation.isActive) {
                        continuation.resume(location?.let {
                            GeoPoint(it.latitude, it.longitude) to PlaceFix(it.time, if (it.hasAccuracy()) it.accuracy.toInt() else 0)
                        })
                    }
                }
            }
        }
    }

    private companion object {
        val PAUSE: Duration = Duration.ofMinutes(20)
        const val NOTICED_KM = 1.5
    }
}
