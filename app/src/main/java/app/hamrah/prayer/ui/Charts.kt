// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** One bar. A null [value] is "not known" and leaves a gap, which is not the same as zero. */
data class Bar(val label: String, val value: Int?, /** The full sentence for a screen reader. */ val spoken: String)

private val BAR_HEIGHT = 104.dp

/** Bars from zero with their exact numbers. With many bars the labels thin out. */
@Composable
fun BarChart(bars: List<Bar>, highest: Int = bars.maxOfOrNull { it.value ?: 0 } ?: 0) {
    val top = highest.coerceAtLeast(1)
    val few = bars.size <= 12
    val step = if (few) 1 else (bars.size + 5) / 6
    Row(
        Modifier.fillMaxWidth().height(BAR_HEIGHT + 46.dp)
            .semantics(mergeDescendants = true) { contentDescription = bars.joinToString(". ") { it.spoken } },
        horizontalArrangement = Arrangement.spacedBy(if (few) 6.dp else 2.dp), verticalAlignment = Alignment.Bottom,
    ) {
        bars.forEachIndexed { index, bar ->
            Column(Modifier.weight(1f).clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
                if (few) Text(bar.value?.toString() ?: "–", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                Box(
                    Modifier.fillMaxWidth().height(((bar.value ?: 0) * BAR_HEIGHT.value / top).coerceAtLeast(2f).dp).background(
                        if (bar.value == null) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.primary,
                        RoundedCornerShape(topStart = if (few) 7.dp else 2.dp, topEnd = if (few) 7.dp else 2.dp),
                    ),
                )
                Text(
                    if (index % step == 0) bar.label else "", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

/** The course of a value, for things that never come near zero. The exact numbers belong in a list below. */
@Composable
fun LineChart(values: List<Double>, spoken: String) {
    if (values.size < 2) return
    val line = MaterialTheme.colorScheme.primary
    val dot = MaterialTheme.colorScheme.secondary
    Canvas(Modifier.fillMaxWidth().height(96.dp).semantics { contentDescription = spoken }) {
        val low = values.min()
        val span = (values.max() - low).coerceAtLeast(0.5)
        val inset = 8.dp.toPx()
        val points = values.mapIndexed { index, value ->
            Offset(
                inset + (size.width - 2 * inset) * index / (values.size - 1),
                size.height - inset - ((size.height - 2 * inset) * (value - low) / span).toFloat(),
            )
        }
        val path = Path().apply { points.forEachIndexed { index, at -> if (index == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y) } }
        drawPath(path, line, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        points.forEach { drawCircle(dot, 3.5.dp.toPx(), it) }
    }
}