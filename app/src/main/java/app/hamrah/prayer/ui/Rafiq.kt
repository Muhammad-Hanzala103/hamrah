// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import kotlin.math.roundToInt

/** Rafiq on the main pages: a tap opens the chat, a drag moves the bubble, which then rests at the nearer side. It never goes lower than [lift]. */
@Composable
fun RafiqBubble(size: Dp = 64.dp, lift: Dp = 0.dp, onOpen: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp).padding(bottom = LocalBottomSpace.current + lift)) {
    val store = LocalContext.current.container.assistant
    var place by remember { mutableStateOf(store.bubblePlace) }
    val label = stringResource(R.string.ask_hani)
    val free = with(LocalDensity.current) { (maxWidth - size).toPx().coerceAtLeast(1f) to (maxHeight - size).toPx().coerceAtLeast(1f) }
    // Kept as a distance from the left, also where the page runs from right to left.
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier.offset {
            val x = (place.first * free.first).roundToInt()
            IntOffset(if (mirrored) free.first.roundToInt() - x else x, (place.second * free.second).roundToInt())
        }.size(size).shadow(8.dp, CircleShape).clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFF12705A), Color(0xFF0A3B30))))
            .border(1.5.dp, MaterialTheme.colorScheme.secondary, CircleShape)
            .pointerInput(free) {
                detectDragGestures(
                    onDragEnd = {
                        place = (if (place.first < 0.5f) 0f else 1f) to place.second
                        store.bubblePlace = place
                    },
                ) { change, moved ->
                    change.consume()
                    place = (place.first + moved.x / free.first).coerceIn(0f, 1f) to (place.second + moved.y / free.second).coerceIn(0f, 1f)
                }
            }
            .clickable(role = Role.Button, onClick = onOpen).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        // A drop is heavier below its tip: a little higher it looks to be in the middle.
        Box(Modifier.offset(y = -size * 0.054f)) { Art(R.drawable.rafiq, size) }
    }
}
