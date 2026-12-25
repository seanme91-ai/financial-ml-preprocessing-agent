package com.seananalytics.app.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.ui.theme.ChartPalette
import com.seananalytics.app.ui.theme.NavySurfaceHigh
import com.seananalytics.app.ui.theme.SubtleBorder
import com.seananalytics.app.ui.theme.TextPrimary
import com.seananalytics.app.ui.theme.TextSecondary
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GenericMultiLineChart(
    dates: List<String>,
    series: List<ChartLineSeries>,
    valueFormatter: (Double) -> String,
    axisFormatter: (Double) -> String,
    referenceLineY: Double? = null,
    fixedMinY: Double? = null,
    fixedMaxY: Double? = null,
    chartHeight: Dp = 230.dp,
    resetKey: Any = Unit,
    modifier: Modifier = Modifier
) {
    val visibleSeries = remember(series) { series.filter { it.isVisible } }
    var inspectedIndex by remember(dates.size, resetKey) { mutableStateOf<Int?>(null) }

    Column(modifier = modifier.fillMaxWidth()) {
        if (dates.isEmpty() || visibleSeries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(NavySurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (visibleSeries.isEmpty()) {
                        "All series are excluded. Tap a chip to display."
                    } else {
                        "No data available for this selection."
                    },
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            return
        }

        val (minY, maxY) = remember(visibleSeries, fixedMinY, fixedMaxY) {
            if (fixedMinY != null && fixedMaxY != null) {
                fixedMinY to fixedMaxY
            } else {
                var lo = Double.POSITIVE_INFINITY
                var hi = Double.NEGATIVE_INFINITY
                for (s in visibleSeries) {
                    for (v in s.values) {
                        if (v != null && v.isFinite()) {
                            if (v < lo) lo = v
                            if (v > hi) hi = v
                        }
                    }
                }
                if (!lo.isFinite() || !hi.isFinite()) {
                    -1.0 to 1.0
                } else if (hi - lo < 1e-6) {
                    (lo - 1.0) to (hi + 1.0)
                } else {
                    val pad = (hi - lo) * 0.08
                    val finalLo = fixedMinY ?: (lo - pad)
                    val finalHi = fixedMaxY ?: (hi + pad)
                    finalLo to finalHi
                }
            }
        }

        val activeIdx = (inspectedIndex ?: dates.lastIndex).coerceIn(0, dates.lastIndex)
        val activeDate = dates[activeIdx]

        // Compact readout bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(NavySurfaceHigh)
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (inspectedIndex != null) "Inspecting: $activeDate" else "Latest: $activeDate",
                    color = TextPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (inspectedIndex != null) "Tap to reset" else "Drag to inspect",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Spacer(modifier = Modifier.height(5.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                visibleSeries.forEach { s ->
                    val color = ChartPalette[s.colorIndex % ChartPalette.size]
                    val v = s.values.getOrNull(activeIdx)
                    val formatted = if (v != null && v.isFinite()) valueFormatter(v) else "—"
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(color)
                        )
                        Text(
                            text = "${s.label}: $formatted",
                            color = TextPrimary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        val stride = remember(dates.size) { max(1, dates.size / 260) }
        val yTextPx = with(androidx.compose.ui.platform.LocalDensity.current) { 9.5.sp.toPx() }
        val xTextPx = with(androidx.compose.ui.platform.LocalDensity.current) { 9.sp.toPx() }
        val yAxisPaint = remember(yTextPx) {
            Paint().apply {
                color = android.graphics.Color.parseColor("#94A3B8")
                textSize = yTextPx
                isAntiAlias = true
                textAlign = Paint.Align.RIGHT
            }
        }
        val xAxisPaint = remember(xTextPx) {
            Paint().apply {
                color = android.graphics.Color.parseColor("#94A3B8")
                textSize = xTextPx
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .clip(RoundedCornerShape(12.dp))
                .background(NavySurfaceHigh)
                .padding(top = 8.dp, bottom = 6.dp, end = 8.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(dates.size) {
                        val leftPadPx = 50.dp.toPx()
                        val rightPadPx = 8.dp.toPx()
                        fun xToIndex(x: Float): Int {
                            val pw = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f)
                            val frac = ((x - leftPadPx) / pw).coerceIn(0f, 1f)
                            return (frac * dates.lastIndex).roundToInt().coerceIn(0, dates.lastIndex)
                        }
                        detectTapGestures { offset ->
                            inspectedIndex = if (inspectedIndex != null) null else xToIndex(offset.x)
                        }
                    }
                    .pointerInput(dates.size) {
                        val leftPadPx = 50.dp.toPx()
                        val rightPadPx = 8.dp.toPx()
                        fun xToIndex(x: Float): Int {
                            val pw = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f)
                            val frac = ((x - leftPadPx) / pw).coerceIn(0f, 1f)
                            return (frac * dates.lastIndex).roundToInt().coerceIn(0, dates.lastIndex)
                        }
                        detectHorizontalDragGestures(
                            onDragStart = { offset -> inspectedIndex = xToIndex(offset.x) },
                            onHorizontalDrag = { change, _ -> inspectedIndex = xToIndex(change.position.x) }
                        )
                    }
            ) {
                val leftPad = 50.dp.toPx()
                val rightPad = 8.dp.toPx()
                val topPad = 8.dp.toPx()
                val bottomPad = 24.dp.toPx()

                val plotWidth = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val ySpan = (maxY - minY).coerceAtLeast(1e-6)
                val maxIdx = max(1, dates.lastIndex)

                fun indexToX(i: Int): Float = leftPad + (i.toFloat() / maxIdx.toFloat()) * plotWidth
                fun valueToY(v: Double): Float = topPad + ((maxY - v) / ySpan).toFloat() * plotHeight

                // Grid lines + Y-axis labels
                val ySteps = 4
                for (step in 0..ySteps) {
                    val frac = step.toFloat() / ySteps
                    val y = topPad + frac * plotHeight
                    val tickVal = maxY - frac * ySpan
                    drawLine(
                        color = SubtleBorder,
                        start = Offset(leftPad, y),
                        end = Offset(size.width - rightPad, y),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        axisFormatter(tickVal),
                        leftPad - 7.dp.toPx(),
                        y + 8f,
                        yAxisPaint
                    )
                }

                // Optional dashed reference line (e.g., 0.0 for loadings & scores)
                if (referenceLineY != null && referenceLineY in minY..maxY) {
                    val yRef = valueToY(referenceLineY)
                    drawLine(
                        color = Color(0xFF94A3B8),
                        start = Offset(leftPad, yRef),
                        end = Offset(size.width - rightPad, yRef),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f), 0f)
                    )
                }

                // X-axis date labels
                val xTicks = listOf(0, dates.lastIndex / 3, (dates.lastIndex * 2) / 3, dates.lastIndex).distinct()
                for (tIdx in xTicks) {
                    val x = indexToX(tIdx).coerceIn(leftPad + 24f, size.width - rightPad - 24f)
                    drawContext.canvas.nativeCanvas.drawText(
                        formatChartMonthYear(dates[tIdx]),
                        x,
                        size.height - 4.dp.toPx(),
                        xAxisPaint
                    )
                }

                // Plot lines
                val strokeWidthPx = if (visibleSeries.size > 6) 1.6.dp.toPx() else 2.0.dp.toPx()
                for (s in visibleSeries) {
                    val color = ChartPalette[s.colorIndex % ChartPalette.size]
                    val path = Path()
                    var started = false
                    var i = 0
                    while (i < dates.size) {
                        val v = s.values[i]
                        if (v != null && v.isFinite()) {
                            val x = indexToX(i)
                            val y = valueToY(v).coerceIn(topPad, topPad + plotHeight)
                            if (!started) {
                                path.moveTo(x, y)
                                started = true
                            } else {
                                path.lineTo(x, y)
                            }
                        } else {
                            started = false
                        }
                        if (i == dates.lastIndex) break
                        i = min(dates.lastIndex, i + stride)
                    }
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(
                            width = strokeWidthPx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                // Crosshair
                inspectedIndex?.let { idx ->
                    val x = indexToX(idx)
                    drawLine(
                        color = Color(0xAAFFFFFF),
                        start = Offset(x, topPad),
                        end = Offset(x, topPad + plotHeight),
                        strokeWidth = 1.1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    )
                    for (s in visibleSeries) {
                        val v = s.values.getOrNull(idx)
                        if (v != null && v.isFinite()) {
                            val color = ChartPalette[s.colorIndex % ChartPalette.size]
                            drawCircle(
                                color = color,
                                radius = 4.dp.toPx(),
                                center = Offset(x, valueToY(v).coerceIn(topPad, topPad + plotHeight))
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatChartMonthYear(isoDate: String): String {
    if (isoDate.length < 7) return isoDate
    val yr = isoDate.substring(2, 4)
    val mo = when (isoDate.substring(5, 7)) {
        "01" -> "Jan"
        "02" -> "Feb"
        "03" -> "Mar"
        "04" -> "Apr"
        "05" -> "May"
        "06" -> "Jun"
        "07" -> "Jul"
        "08" -> "Aug"
        "09" -> "Sep"
        "10" -> "Oct"
        "11" -> "Nov"
        "12" -> "Dec"
        else -> isoDate.substring(5, 7)
    }
    return "$mo '$yr"
}
