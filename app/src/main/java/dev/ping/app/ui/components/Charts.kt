package dev.ping.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import dev.ping.app.ui.theme.Mono
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

data class ChartSeries(
    val values: List<Float>,
    val color: Color = Mono.White,
    val fill: Boolean = true,
    val dashed: Boolean = false,
    val strokeWidth: Float = 2.5f,
)

/**
 * Smooth line chart with soft gradient fill and a faint grid. Values are plotted left-to-right;
 * [capacity] fixes the x-axis length so live charts scroll instead of stretching.
 */
@Composable
fun LineChart(
    series: List<ChartSeries>,
    modifier: Modifier = Modifier,
    capacity: Int? = null,
    minY: Float? = 0f,
    maxY: Float? = null,
    gridLines: Int = 3,
) {
    Canvas(modifier) {
        val all = series.flatMap { it.values }
        if (all.isEmpty()) {
            drawGrid(gridLines)
            return@Canvas
        }
        val lo = minY ?: all.min()
        var hi = maxY ?: all.max()
        if (hi - lo < 1e-3f) hi = lo + 1f
        hi += (hi - lo) * 0.12f
        drawGrid(gridLines)
        for (s in series) {
            if (s.values.isEmpty()) continue
            val n = max(capacity ?: s.values.size, 2)
            val stepX = size.width / (n - 1)
            val offset = (n - s.values.size).coerceAtLeast(0)
            val pts = s.values.mapIndexed { i, v ->
                Offset((i + offset) * stepX, size.height - ((v - lo) / (hi - lo)).coerceIn(0f, 1f) * size.height)
            }
            val line = smoothPath(pts)
            if (s.fill && pts.size > 1) {
                val area = Path().apply {
                    addPath(line)
                    lineTo(pts.last().x, size.height)
                    lineTo(pts.first().x, size.height)
                    close()
                }
                drawPath(area, Brush.verticalGradient(listOf(s.color.copy(alpha = 0.22f), s.color.copy(alpha = 0f))))
            }
            drawPath(
                line, s.color,
                style = Stroke(
                    width = s.strokeWidth.dp.toPx(), cap = StrokeCap.Round,
                    pathEffect = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 10f)) else null,
                ),
            )
            if (pts.size == 1 || capacity != null) {
                drawCircle(s.color, 3.5.dp.toPx(), pts.last())
                drawCircle(s.color.copy(alpha = 0.18f), 8.dp.toPx(), pts.last())
            }
        }
    }
}

private fun DrawScope.drawGrid(lines: Int) {
    for (i in 0..lines) {
        val y = size.height * i / lines
        drawLine(
            Mono.Smoke, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 8f)),
        )
    }
}

private fun smoothPath(pts: List<Offset>): Path = Path().apply {
    if (pts.isEmpty()) return@apply
    moveTo(pts[0].x, pts[0].y)
    for (i in 1 until pts.size) {
        val p0 = pts[i - 1]
        val p1 = pts[i]
        val cx = (p0.x + p1.x) / 2
        cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
    }
}

/** Bars for history charts. */
@Composable
fun BarChart(values: List<Float>, modifier: Modifier = Modifier, highlightLast: Boolean = true) {
    Canvas(modifier) {
        drawGrid(3)
        if (values.isEmpty()) return@Canvas
        val hi = (values.max() * 1.15f).coerceAtLeast(1f)
        val slot = size.width / values.size
        val w = (slot * 0.56f).coerceAtMost(18.dp.toPx())
        values.forEachIndexed { i, v ->
            val h = (v / hi) * size.height
            val x = i * slot + (slot - w) / 2
            val last = highlightLast && i == values.lastIndex
            drawRoundRect(
                color = if (last) Mono.White else Mono.Ash,
                topLeft = Offset(x, size.height - h),
                size = Size(w, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2, w / 2),
            )
        }
    }
}

/** 270° speed gauge. */
@Composable
fun Gauge(value: Float, max: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    val animated by animateFloatAsState((value / max).coerceIn(0f, 1f), tween(450), label = "gauge")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 14.dp.toPx()
            val d = size.minDimension - stroke
            val topLeft = Offset((size.width - d) / 2, (size.height - d) / 2)
            val arcSize = Size(d, d)
            drawArc(Mono.Graphite, 135f, 270f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            // ticks
            val r = d / 2
            val c = center
            for (i in 0..27) {
                val a = Math.toRadians(135.0 + i * 10.0)
                val inner = r - stroke * 1.6f
                val outer = r - stroke * (if (i % 3 == 0) 2.4f else 2.0f)
                drawLine(
                    if (i / 27f <= animated) Mono.Fog else Mono.Ash,
                    Offset(c.x + cos(a).toFloat() * inner, c.y + sin(a).toFloat() * inner),
                    Offset(c.x + cos(a).toFloat() * outer, c.y + sin(a).toFloat() * outer),
                    strokeWidth = 2f,
                )
            }
            drawArc(
                Brush.sweepGradient(listOf(Mono.Steel, Mono.White, Mono.Steel), c),
                135f, 270f * animated, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        content()
    }
}

/** Sonar-like pulse used on the scan button. */
@Composable
fun RadarPulse(active: Boolean, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "radar")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    val sweep by t.animateFloat(0f, 360f, infiniteRepeatable(tween(3000, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    Canvas(modifier) {
        val r = size.minDimension / 2
        for (i in 1..3) drawCircle(Mono.Smoke, r * i / 3f, style = Stroke(1.dp.toPx()))
        drawLine(Mono.Smoke, Offset(center.x - r, center.y), Offset(center.x + r, center.y), 1f)
        drawLine(Mono.Smoke, Offset(center.x, center.y - r), Offset(center.x, center.y + r), 1f)
        if (active) {
            for (k in 0..2) {
                val p = (phase + k / 3f) % 1f
                drawCircle(Mono.White.copy(alpha = (1f - p) * 0.35f), r * p, style = Stroke(1.5.dp.toPx()))
            }
            rotate(sweep) {
                drawCircle(
                    Brush.sweepGradient(
                        0f to Color.Transparent, 0.75f to Color.Transparent, 1f to Mono.White.copy(alpha = 0.30f), center = center,
                    ),
                    radius = r,
                )
            }
        }
    }
}
