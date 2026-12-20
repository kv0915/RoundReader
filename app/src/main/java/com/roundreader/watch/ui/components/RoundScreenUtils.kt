package com.roundreader.watch.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.roundreader.watch.ui.theme.RoundColors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

object RoundScreenGeometry {
    /**
     * Computes horizontal chord inset (in px) for a given vertical center Y on a circular screen.
     * Ensures text lines near the top or bottom bezel curve inward instead of clipping.
     */
    fun dynamicHorizontalInsetPx(
        itemCenterY: Float,
        viewportHeight: Float,
        viewportWidth: Float,
        minPaddingPx: Float
    ): Float {
        if (viewportHeight <= 0f || viewportWidth <= 0f) return minPaddingPx
        val radius = minOf(viewportWidth, viewportHeight) / 2f
        val dy = abs(itemCenterY - viewportHeight / 2f)
        if (dy >= radius) {
            return (viewportWidth * 0.28f).coerceAtLeast(minPaddingPx)
        }
        val chordHalfWidth = sqrt((radius * radius - dy * dy).coerceAtLeast(0f))
        val circularInset = (radius - chordHalfWidth) + minPaddingPx * 0.65f
        return max(minPaddingPx, circularInset).coerceAtMost(viewportWidth * 0.30f)
    }

    /**
     * Safe top/bottom vertical padding in Dp for a circular screen so first/last items
     * can scroll into the wide central band.
     */
    fun safeVerticalPadding(screenHeight: Dp): Dp {
        return (screenHeight * 0.13f).coerceIn(24.dp, 48.dp)
    }

    /**
     * Safe baseline horizontal padding in Dp for standard list items.
     */
    fun safeHorizontalPadding(screenWidth: Dp): Dp {
        return (screenWidth * 0.11f).coerceIn(18.dp, 36.dp)
    }
}

/**
 * Global left-edge swipe-to-back container.
 * Swiping from the left edge (within 18% of screen width) toward the right triggers [onBack].
 */
@Composable
fun EdgeSwipeBackContainer(
    enabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val edgeThresholdPx = with(density) { 44.dp.toPx() }
    val triggerDistancePx = with(density) { 56.dp.toPx() }

    var isTrackingEdge by remember { mutableStateOf(false) }
    var dragDistancePx by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val dynamicEdge = max(edgeThresholdPx, size.width * 0.16f)
                        isTrackingEdge = offset.x <= dynamicEdge
                        dragDistancePx = 0f
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        if (isTrackingEdge) {
                            dragDistancePx = (dragDistancePx + dragAmount).coerceAtLeast(0f)
                        }
                    },
                    onDragEnd = {
                        if (isTrackingEdge && dragDistancePx >= triggerDistancePx) {
                            onBack()
                        }
                        isTrackingEdge = false
                        dragDistancePx = 0f
                    },
                    onDragCancel = {
                        isTrackingEdge = false
                        dragDistancePx = 0f
                    }
                )
            }
    ) {
        content()

        if (isTrackingEdge && dragDistancePx > 8f) {
            val progress = (dragDistancePx / triggerDistancePx).coerceIn(0f, 1f)
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 3.dp.toPx()
                val inset = 6.dp.toPx()
                drawArc(
                    color = RoundColors.AccentCyan.copy(alpha = 0.35f + 0.55f * progress),
                    startAngle = 145f,
                    sweepAngle = 70f * progress,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2, size.height - inset * 2),
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
            }
        }
    }
}
