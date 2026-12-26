package com.catenarymaps.catenary

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.Instant

/** One clock per visible journey screen/list. Drawing reads it without remeasuring the cards. */
@Composable
internal fun rememberJourneyClock(): State<Instant> = produceState(Instant.now()) {
    while (true) {
        value = Instant.now()
        delay(1_000)
    }
}

/** Shared marker with a surface-coloured halo so it stands out from the route line. */
internal fun DrawScope.drawTransitProgressDot(
    color: Color,
    surface: Color,
    center: Offset,
    radius: Float = 4.dp.toPx()
) {
    drawCircle(surface, radius + 1.5.dp.toPx(), center)
    drawCircle(color, radius, center)
}

@Composable
internal fun JourneySegmentProgress(
    leg: DirectionsLeg,
    color: Color,
    surface: Color,
    clock: State<Instant>,
    modifier: Modifier = Modifier,
    markerVisible: Boolean = true
) {
    val timing = remember(leg) { leg.journeySegmentTiming() }
    Canvas(modifier.then(if (markerVisible && timing != null) Modifier.semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(timing.progressAt(clock.value), 0f..1f)
    } else Modifier)) {
        val y = size.height / 2
        drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx())
        if (markerVisible && timing != null && size.width > 0f && size.height > 0f) {
            val halo = 1.5.dp.toPx()
            val radius = minOf(4.dp.toPx(), (minOf(size.width, size.height) / 2 - halo).coerceAtLeast(0f))
            if (radius > 0f) {
                val inset = radius + halo
                val progress = timing.progressAt(clock.value)
                val fraction = if (layoutDirection == LayoutDirection.Rtl) 1f - progress else progress
                val x = inset + (size.width - 2 * inset) * fraction
                drawTransitProgressDot(color, surface, Offset(x, y), radius)
            }
        }
    }
}
