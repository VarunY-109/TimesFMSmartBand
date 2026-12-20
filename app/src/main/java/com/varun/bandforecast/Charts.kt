package com.varun.bandforecast

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * Theme-aware charts with entrance animations (bars grow staggered,
 * the line draws left-to-right, the goal ring sweeps).
 */
@Composable
fun BarChart(
    values: List<Int>,
    modifier: Modifier = Modifier,
    barColor: Color = MaterialTheme.colorScheme.primary,
    highlightMax: Boolean = true
) {
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    val anim = remember(values) { Animatable(0f) }
    LaunchedEffect(values) {
        anim.snapTo(0f)
        anim.animateTo(1f, tween(durationMillis = 750))
    }
    Canvas(modifier = modifier.fillMaxWidth().height(140.dp)) {
        if (values.isEmpty()) return@Canvas
        val progress = anim.value
        val maxV = (values.maxOrNull() ?: 0).coerceAtLeast(1).toFloat()
        val n = values.size
        val gap = size.width * 0.02f
        val barW = (size.width - gap * (n - 1)) / n
        for (f in listOf(0.25f, 0.5f, 0.75f, 1f)) {
            val y = size.height - f * size.height
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5f)
        }
        values.forEachIndexed { i, v ->
            // staggered local progress per bar
            val local = ((progress * (n + 2f)) - i).coerceIn(0f, 1f)
            val eased = 1f - (1f - local) * (1f - local) // easeOutQuad-ish
            val h = (v / maxV) * (size.height - 8f) * eased
            val x = i * (barW + gap)
            val isMax = highlightMax && v == values.maxOrNull() && v > 0
            if (h > 1f) {
                drawRoundRect(
                    color = if (isMax) barColor else barColor.copy(alpha = 0.55f),
                    topLeft = Offset(x, size.height - h),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(6f, 6f)
                )
            }
        }
    }
}

@Composable
fun LineChart(
    values: List<Int?>,
    modifier: Modifier = Modifier,
    lineColor: Color = MaterialTheme.colorScheme.error,
    minY: Int? = null,
    maxY: Int? = null
) {
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    val anim = remember(values) { Animatable(0f) }
    LaunchedEffect(values) {
        anim.snapTo(0f)
        anim.animateTo(1f, tween(durationMillis = 900))
    }
    Canvas(modifier = modifier.fillMaxWidth().height(140.dp)) {
        val pts = values.withIndex().filter { it.value != null }
        if (pts.size < 2) {
            drawLine(grid, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 2f)
            return@Canvas
        }
        val lo = (minY ?: (pts.minOf { it.value!! } - 5)).toFloat()
        val hi = (maxY ?: (pts.maxOf { it.value!! } + 5)).toFloat()
        val range = max(1f, hi - lo)
        fun x(i: Int) = i.toFloat() / (values.size - 1).coerceAtLeast(1) * size.width
        fun y(v: Int) = size.height - ((v - lo) / range) * size.height

        for (f in listOf(0.25f, 0.5f, 0.75f)) {
            val gy = f * size.height
            drawLine(grid, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1.5f)
        }
        val revealed = (values.size * anim.value).toInt().coerceAtLeast(0)
        var prev: Offset? = null
        values.forEachIndexed { i, v ->
            if (v == null || i > revealed) {
                prev = null
            } else {
                val p = Offset(x(i), y(v))
                prev?.let { drawLine(lineColor, it, p, strokeWidth = 3f, cap = StrokeCap.Round) }
                prev = p
            }
        }
        if (anim.value >= 0.99f) {
            val peakIdx = pts.maxBy { it.value!! }
            drawCircle(lineColor, radius = 6f, center = Offset(x(peakIdx.index), y(peakIdx.value!!)))
        }
    }
}

@Composable
fun GoalRing(progress: Float, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    val anim = remember { Animatable(0f) }
    LaunchedEffect(progress) {
        anim.animateTo(progress.coerceIn(0f, 1f), tween(durationMillis = 900))
    }
    Canvas(modifier = modifier.size(118.dp)) {
        val stroke = size.minDimension * 0.09f
        val inset = stroke / 2 + 4f
        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
        drawArc(
            color = track,
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawArc(
            color = accent,
            startAngle = -90f,
            sweepAngle = 360f * anim.value,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
    }
}

/** Horizontal segmented timeline (sleep stages / activity kinds). */
@Composable
fun KindTimeline(kinds: List<Int>, modifier: Modifier = Modifier) {
    val deep = MaterialTheme.colorScheme.tertiary
    val light = MaterialTheme.colorScheme.secondary
    val primary = MaterialTheme.colorScheme.primary
    val notWorn = MaterialTheme.colorScheme.outline
    Canvas(modifier = modifier.fillMaxWidth().height(36.dp)) {
        if (kinds.isEmpty()) return@Canvas
        val w = size.width / kinds.size
        kinds.forEachIndexed { i, k ->
            val c = when (k) {
                Analytics.KIND_DEEP_SLEEP -> deep
                Analytics.KIND_LIGHT_SLEEP -> light
                Analytics.KIND_RUNNING -> Color(0xFFF59E0B)
                Analytics.KIND_CYCLING -> Color(0xFF65A30D)
                Analytics.KIND_ACTIVITY, Analytics.KIND_WAKE_UP -> primary
                Analytics.KIND_NONWEAR, Analytics.KIND_CHARGING -> notWorn
                else -> primary.copy(alpha = 0.4f)
            }
            drawRoundRect(
                color = c,
                topLeft = Offset(i * w, 4f),
                size = Size((w - 1.5f).coerceAtLeast(1f), size.height - 8f),
                cornerRadius = CornerRadius(4f, 4f)
            )
        }
    }
}
