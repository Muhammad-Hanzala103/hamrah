// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.sky.Compass
import app.hamrah.prayer.core.sky.Qibla
import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.data.Settings
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the sensors say; [heading] is from true north and null without a usable compass. */
private data class Direction(
    val heading: Double? = null,
    val unreliable: Boolean = false,
    val disturbed: Boolean = false,
    val tilted: Boolean = false,
    /** What the phone itself says about its error in degrees; most phones do not know it. */
    val error: Int? = null,
    /** True when gyroscope, gravity and field are read together by the phone. */
    val fused: Boolean = false,
)

private const val OLD_PLACE_DAYS = 30L

@Composable
fun QiblaScreen(settings: Settings, now: Instant) {
    val place = settings.place
    val context = LocalContext.current
    val open = LocalOpen.current
    val bearing = remember(place) { Qibla.bearing(place) }
    val direction by rememberDirection(place)
    val heading = direction.heading
    val turn = heading?.let { Compass.turn(bearing, it) }
    val aligned = turn != null && Compass.isAligned(turn)
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(aligned) { if (aligned) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }

    PageColumn {
        // Without a compass the dial shows north at the top.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Dial((turn ?: bearing).toFloat(), heading ?: 0.0, aligned) }
        Text(
            when {
                turn == null -> stringResource(R.string.qibla_no_compass, bearing.roundToInt())
                aligned -> stringResource(R.string.facing_qibla)
                turn > 0 -> stringResource(R.string.qibla_right, abs(turn).roundToInt())
                else -> stringResource(R.string.qibla_left, abs(turn).roundToInt())
            },
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
            color = if (aligned) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
        )
        val warning = when {
            direction.disturbed -> R.string.qibla_disturbed
            direction.unreliable -> R.string.compass_hint
            direction.tilted -> R.string.qibla_flat
            else -> null
        }
        warning?.let { HamrahCard(padding = 14.dp) { Text(stringResource(it), color = MaterialTheme.colorScheme.secondary) } }
        HamrahCard {
            InfoRow(R.string.qibla_direction, ltr("${bearing.roundToInt()}°"))
            if (heading != null) {
                InfoRow(R.string.qibla_heading, ltr("${heading.roundToInt() % 360}°"))
                InfoRow(R.string.qibla_sensor, stringResource(if (direction.fused) R.string.qibla_fused else R.string.qibla_simple))
            }
            direction.error?.let { InfoRow(R.string.qibla_error, ltr("± $it°")) }
            InfoRow(R.string.qibla_distance, ltr("${Qibla.distanceKm(place).roundToInt()} km"))
            InfoRow(
                R.string.place,
                placeName(place),
            )
            settings.placeFix?.let { fix ->
                val at = Instant.ofEpochMilli(fix.at)
                InfoRow(R.string.place_measured, context.formatDate(at.atZone(context.container.schedule.zone).toLocalDate()))
                if (fix.accuracyMetres > 0) InfoRow(R.string.place_accuracy, ltr("± ${fix.accuracyMetres} m"))
                if (ChronoUnit.DAYS.between(at, now) >= OLD_PLACE_DAYS) {
                    Text(stringResource(R.string.place_old), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (settings.placeFix == null) Text(stringResource(R.string.place_chosen), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { open(Page.PLACE, null) }) { Text(stringResource(R.string.place_change)) }
        }
        // Asks again after a refusal and reads the present position; the bearing above follows it at once.
        FollowPlace(settings, onlyWhenOff = settings.placeFix != null)
        Text(stringResource(R.string.qibla_note), style = MaterialTheme.typography.bodySmall)
    }
}

/** The scale turns with the phone, its longest line is north; the arrow points to the Qibla. */
@Composable
private fun Dial(turn: Float, heading: Double, aligned: Boolean) {
    val ring = MaterialTheme.colorScheme.outline
    val north = MaterialTheme.colorScheme.error
    val arrow = if (aligned) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    Box(Modifier.size(300.dp).glass(CircleShape), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(14.dp)) {
            repeat(72) { step ->
                rotate(step * 5f - heading.toFloat()) {
                    val long = step % 18 == 0
                    drawLine(
                        if (step == 0) north else ring, Offset(center.x, 0f), Offset(center.x, (if (long) 16.dp else 8.dp).toPx()),
                        strokeWidth = (if (long) 3.dp else 1.5.dp).toPx(),
                    )
                }
            }
            drawCircle(ring, radius = size.minDimension / 2 - 26.dp.toPx(), style = Stroke(1.dp.toPx()))
            rotate(turn) {
                val path = Path().apply {
                    moveTo(center.x, 2.dp.toPx())
                    lineTo(center.x + 17.dp.toPx(), 44.dp.toPx())
                    lineTo(center.x, 35.dp.toPx())
                    lineTo(center.x - 17.dp.toPx(), 44.dp.toPx())
                    close()
                }
                drawPath(path, arrow)
            }
        }
        Art(R.drawable.art_kaaba, 158.dp)
    }
}

/** The rotation sensor where there is one, otherwise gravity and magnetic field together. */
@Composable
private fun rememberDirection(place: GeoPoint): State<Direction> {
    val context = LocalContext.current
    val view = LocalView.current
    val state = remember { mutableStateOf(Direction()) }
    DisposableEffect(place) {
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val declination = GeomagneticField(
            place.latitude.toFloat(), place.longitude.toFloat(), 500f, System.currentTimeMillis(),
        ).declination.toDouble()
        val listener = CompassListener(declination, { view.display?.rotation ?: Surface.ROTATION_0 }) { state.value = it }
        val rotation = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val gravity = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val field = sensors.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        state.value = Direction()
        if (field != null && (rotation != null || gravity != null)) {
            listOfNotNull(rotation, gravity, field).forEach { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        }
        onDispose { sensors.unregisterListener(listener) }
    }
    return state
}

private class CompassListener(
    private val declination: Double,
    private val screenRotation: () -> Int,
    private val onChange: (Direction) -> Unit,
) : SensorEventListener {
    /** Only from its first value on: a sensor that is there but stays silent is the same as none. */
    private var hasRotation = false
    private val raw = FloatArray(9)
    private var gravity: FloatArray? = null
    private var field: FloatArray? = null
    private var current = Direction()

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                // Some phones deliver five values where the function accepts four.
                SensorManager.getRotationMatrixFromVector(raw, event.values.copyOf(4))
                val error = event.values.getOrNull(4)?.takeIf { it > 0 }?.let { Math.toDegrees(it.toDouble()).roundToInt() }
                hasRotation = true
                current = current.copy(error = error, fused = true)
                turnTo()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                val (x, y, z) = event.values
                field = event.values.clone()
                current = current.copy(disturbed = Compass.isDisturbed(x, y, z))
                fromGravity()
            }
            else -> {
                val (x, y, z) = event.values
                gravity = event.values.clone()
                current = current.copy(tilted = Compass.tilt(x, y, z) > 45)
                fromGravity()
            }
        }
        onChange(current)
    }

    private fun fromGravity() {
        if (hasRotation) return
        if (SensorManager.getRotationMatrix(raw, null, gravity ?: return, field ?: return)) turnTo()
    }

    private fun turnTo() {
        // Surface.ROTATION_0 to ROTATION_270 are the numbers 0 to 3.
        val magnetic = Compass.heading(raw, screenRotation()) ?: return
        val heading = Compass.trueHeading(magnetic, declination)
        current = current.copy(heading = Compass.smooth(current.heading, heading))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type != Sensor.TYPE_MAGNETIC_FIELD) return
        current = current.copy(unreliable = accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW)
        onChange(current)
    }
}