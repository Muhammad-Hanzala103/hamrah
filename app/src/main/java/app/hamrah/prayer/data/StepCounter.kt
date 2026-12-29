// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.PrayerSchedule
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reads the step counter that most phones have, a few times a day: when the health page opens and
 * when the widget changes to the next prayer. The sensor is released at once after each reading.
 */
class StepCounter(
    private val context: Context,
    suffix: String,
    private val clock: Clock,
    private val schedule: PrayerSchedule,
    private val settings: SettingsStore,
    private val modules: ModuleRepository,
) {
    private val store = context.getSharedPreferences("steps$suffix", Context.MODE_PRIVATE)
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val sensor = sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

    val isAvailable get() = sensor != null
    val isAllowed
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    /** Off until the owner turns it on. */
    var isOn: Boolean
        get() = store.getBoolean(ON, false) && isAvailable && isAllowed
        set(value) = store.edit {
            putBoolean(ON, value)
            remove(COUNTER)
        }

    suspend fun update() {
        if (!isOn) return
        val counter = withTimeoutOrNull(3_000) { read() } ?: return
        val today = clock.instant().atZone(schedule.zone).toLocalDate()
        val last = if (store.contains(COUNTER)) {
            StepReading(store.getLong(COUNTER, 0), LocalDate.parse(store.getString(DATE, "$today")))
        } else {
            null
        }
        val steps = stepsSince(last, counter)
        store.edit {
            putLong(COUNTER, counter)
            putString(DATE, "$today")
        }
        val owner = settings.settings.first().owner ?: return
        if (steps > 0) modules.updateHealth(owner.id, today) { it.copy(steps = it.steps + steps) }
    }

    private suspend fun read(): Long = suspendCancellableCoroutine { waiting ->
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                sensors.unregisterListener(this)
                if (waiting.isActive) waiting.resume(event.values[0].toLong())
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        waiting.invokeOnCancellation { sensors.unregisterListener(listener) }
        sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_FASTEST)
    }

    private companion object {
        const val ON = "on"
        const val COUNTER = "counter"
        const val DATE = "date"
    }
}