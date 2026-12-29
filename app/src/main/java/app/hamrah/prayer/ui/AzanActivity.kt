// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.MainActivity
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Comfort
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.diagnostics.CrashLog
import app.hamrah.prayer.reminder.AzanService
import app.hamrah.prayer.reminder.ReminderReceiver
import app.hamrah.prayer.reminder.putSlot
import app.hamrah.prayer.reminder.slot
import app.hamrah.prayer.ui.theme.LocalReduceMotion
import app.hamrah.prayer.ui.theme.HamrahTheme
import java.time.Instant
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * What a call of the Azan fills the screen with, also over the lock screen: which prayer it is, a slider that stops it, and
 * the choice to let it go on. It shows nothing private, as anybody who picks the phone up can see it.
 */
class AzanActivity : ComponentActivity() {
    private var called by mutableStateOf<Pair<LocalDate, Prayer>?>(null)

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Language.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        called = intent.slot()
        if (called == null || CrashLog.isTroubled(this)) {
            finish()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // The keys at the side change how loud the Azan is, not the ringing.
        volumeControlStream = AudioManager.STREAM_ALARM
        val bars = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            val settings by produceState<Settings?>(null) { value = container.settingsNow() }
            HamrahTheme(true, settings?.comfort ?: Comfort()) {
                val slot = called
                val chosen = settings
                if (slot != null && chosen != null) AzanCall(slot.first, slot.second, chosen, ::finish, { prayed(slot) })
                else Box(Modifier.fillMaxSize().background(Color(0xFF07231B)))
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.slot()?.let { called = it }
    }

    /** With the app lock on, entries need the PIN: the app is opened for it. */
    private fun prayed(slot: Pair<LocalDate, Prayer>) {
        if (!container.lock.state.value.enabled) {
            sendBroadcast(Intent(this, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_PRAYED).putSlot(slot.first, slot.second))
            finish()
            return
        }
        AzanService.stop(this)
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, null)
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}

/** How long the page stays when the Azan is over before, as with the short one. */
private const val AT_LEAST = 60_000L

@Composable
private fun AzanCall(date: LocalDate, prayer: Prayer, settings: Settings, onClose: () -> Unit, onPrayed: () -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val window = remember(date, prayer, settings) { container.schedule.let { it.minutes = settings.minutes; it.window(prayer, it.times(date, settings.place)) } }
    val playing by AzanService.playing.collectAsStateWithLifecycle()
    val now by produceState<Instant>(container.clock.instant()) {
        while (true) {
            value = container.clock.instant()
            delay(1_000L - value.toEpochMilli() % 1_000)
        }
    }
    val opened = remember { container.clock.instant().toEpochMilli() }
    LaunchedEffect(playing) {
        if (playing) return@LaunchedEffect
        // Stopped by hand, there is nothing left to say; at its own end it leaves time to look.
        if (AzanService.endedByItself) delay((AT_LEAST - (container.clock.instant().toEpochMilli() - opened)).coerceIn(0, AT_LEAST))
        onClose()
    }
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(
            Modifier.fillMaxSize().background(Brush.verticalGradient(skyOf(prayer).map { it.darker() })).safeDrawingPadding().padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(context.formatTime(now), style = MaterialTheme.typography.headlineLarge, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.padding(top = 12.dp))
            // The words of the Azan itself, "come to prayer".
            Text(COME, style = SayingStyle.copy(textAlign = TextAlign.Center), color = Color(0xFFF6DD9A), modifier = Modifier.padding(top = 8.dp))
            Text(
                context.prayerLabel(prayer, date), style = MaterialTheme.typography.displayLarge, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                autoSize = TextAutoSize.StepBased(minFontSize = 30.sp, maxFontSize = MaterialTheme.typography.displayLarge.fontSize * 1.2f),
            )
            Text(stringResource(R.string.until_time, context.formatTime(window.end)), style = MaterialTheme.typography.titleLarge, color = Color.White.copy(alpha = 0.85f))
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val side = minOf(maxWidth, maxHeight)
                if (playing) Waves(Modifier.size(side))
                Art(R.drawable.art_mosque_large, side * 0.86f)
            }
            Column(Modifier.fillMaxWidth().widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (playing) SlideToStop(stringResource(R.string.fs_slide)) { AzanService.stop(context) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.weight(1f).pressable(CircleShape, onClick = onClose).background(Color(0x33FFFFFF)).heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(stringResource(if (playing) R.string.fs_let else R.string.done), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
                    // Trying it out before the time of the prayer, there is nothing to record.
                    if (now in window) GoldButton(stringResource(R.string.mark_prayed), onPrayed, Modifier.weight(1f).heightIn(min = 54.dp))
                }
            }
        }
    }
}

private const val COME = "حَيَّ عَلَى الصَّلَاةِ"

/** White letters stand on it from edge to edge, so the sky is deeper than on the card of Home. */
private fun Color.darker() = Color(red * 0.72f, green * 0.72f, blue * 0.72f)

/** Rings that spread like the voice from the minaret. */
@Composable
private fun Waves(modifier: Modifier) {
    if (LocalReduceMotion.current) return
    val move by rememberInfiniteTransition(label = "waves").animateFloat(0f, 1f, infiniteRepeatable(tween(4_200, easing = LinearEasing)), label = "wave")
    Canvas(modifier) {
        repeat(3) { ring ->
            val far = (move + ring / 3f) % 1f
            drawCircle(Color(0xFFF6DD9A).copy(alpha = 0.34f * (1 - far)), size.minDimension * (0.28f + 0.22f * far), style = Stroke(2.dp.toPx()))
        }
    }
}

/** A tap in the pocket must not stop the Azan; a slide to the other end does. Screen readers get a plain button. */
@Composable
private fun SlideToStop(label: String, onStop: () -> Unit) = BoxWithConstraints(
    Modifier.fillMaxWidth().height(74.dp).clip(CircleShape).background(Color(0x47000000)).border(1.dp, Color(0x40FFFFFF), CircleShape).clearAndSetSemantics {
        role = Role.Button
        contentDescription = label
        onClick(label) { onStop(); true }
    },
) {
    val knob = 62.dp
    val way = with(LocalDensity.current) { (maxWidth - knob - 12.dp).toPx() }
    var at by remember { mutableFloatStateOf(0f) }
    Text(
        label, Modifier.align(Alignment.Center).padding(start = knob + 8.dp, end = 16.dp).alpha((1f - at / way * 1.6f).coerceIn(0f, 1f)),
        style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = MaterialTheme.typography.titleMedium.fontSize),
    )
    Box(
        Modifier.align(Alignment.CenterStart).padding(6.dp).offset { IntOffset(at.roundToInt(), 0) }.size(knob).clip(CircleShape).background(GoldBrush).draggable(
            rememberDraggableState { at = (at + it).coerceIn(0f, way) }, Orientation.Horizontal, reverseDirection = LocalLayoutDirection.current == LayoutDirection.Rtl,
            onDragStopped = { if (at > way * 0.75f) onStop() else animate(at, 0f) { value, _ -> at = value } },
        ),
        contentAlignment = Alignment.Center,
    ) { Icon(Glyphs.Stop, null, Modifier.size(28.dp), tint = OnGold) }
}
