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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seananalytics.app.data.AssetClass
import com.seananalytics.app.data.ComputedAssetSeries
import com.seananalytics.app.data.MarketSeriesCalculator
import com.seananalytics.app.data.PriceMode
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
fun MultiLineTimeSeriesChart(
    dates: List<String>,
    series: List<ComputedAssetSeries>,
    assetClass: AssetClass,
    priceMode: PriceMode,
    modifier: Modifier = Modifier
) {
    val visibleSeries = remember(series) { series.filter { it.isVisible } }
    var inspectedIndex by remember(dates, assetClass, priceMode) { mutableStateOf<Int?>(null) }

    Column(modifier = modifier.fillMaxWidth()) {
        if (dates.isEmpty() || visibleSeries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(NavySurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (visibleSeries.isEmpty()) {
                        "All assets are excluded.\nTap an asset chip below to display it."
                    } else {
                        "No data available for this selection."
                    },
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            return
        }

        // Compute global Y bounds across all visible curves
        val (minY, maxY) = remember(visibleSeries) {
            var lo = Double.POSITIVE_INFINITY
            var hi = Double.NEGATIVE_INFINITY
            for (s in visibleSeries) {
                for (v in s.plotValues) {
                    if (v != null && v.isFinite()) {
                        if (v < lo) lo = v
                        if (v > hi) hi = v
                    }
                }
            }
            if (!lo.isFinite() || !hi.isFinite()) {
                0.0 to 100.0
            } else if (hi - lo < 1e-6) {
                (lo - 1.0) to (hi + 1.0)
            } else {
                val pad = (hi - lo) * 0.08
                (lo - pad) to (hi + pad)
            }
        }

        // Crosshair readout bar (either dragged date or latest date)
        val activeIdx = (inspectedIndex ?: (dates.lastIndex)).coerceIn(0, dates.lastIndex)
        val activeDate = dates[activeIdx]

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(NavySurfaceHigh)
                .padding(horizontal = 12.dp, vertical = 8.dp)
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
                    text = if (inspectedIndex != null) "Tap to reset" else "Drag chart to inspect",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                visibleSeries.forEach { s ->
                    val color = ChartPalette[s.colorIndex % ChartPalette.size]
                    val value = s.plotValues.getOrNull(activeIdx)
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
                            text = "${s.spec.shortName}: ${MarketSeriesCalculator.formatValue(value, s.spec, priceMode)}",
                            color = TextPrimary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Downsampling step for smooth 60fps rendering on long 20-year windows
        val stride = remember(dates.size) { max(1, dates.size / 260) }

        val yTextPx = with(androidx.compose.ui.platform.LocalDensity.current) { 10.sp.toPx() }
        val xTextPx = with(androidx.compose.ui.platform.LocalDensity.current) { 9.5.sp.toPx() }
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
                .height(280.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NavySurfaceHigh)
                .padding(top = 10.dp, bottom = 6.dp, end = 10.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(dates.size) {
                        val leftPadPx = 56.dp.toPx()
                        val rightPadPx = 10.dp.toPx()
                        fun xToIndex(x: Float): Int {
                            val plotWidth = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f)
                            val frac = ((x - leftPadPx) / plotWidth).coerceIn(0f, 1f)
                            return (frac * dates.lastIndex).roundToInt().coerceIn(0, dates.lastIndex)
                        }
                        detectTapGestures { offset ->
                            inspectedIndex = if (inspectedIndex != null) null else xToIndex(offset.x)
                        }
                    }
                    .pointerInput(dates.size) {
                        val leftPadPx = 56.dp.toPx()
                        val rightPadPx = 10.dp.toPx()
                        fun xToIndex(x: Float): Int {
                            val plotWidth = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f)
                            val frac = ((x - leftPadPx) / plotWidth).coerceIn(0f, 1f)
                            return (frac * dates.lastIndex).roundToInt().coerceIn(0, dates.lastIndex)
                        }
                        detectHorizontalDragGestures(
                            onDragStart = { offset -> inspectedIndex = xToIndex(offset.x) },
                            onHorizontalDrag = { change, _ ->
                                inspectedIndex = xToIndex(change.position.x)
                            }
                        )
                    }
            ) {
                val leftPad = 56.dp.toPx()
                val rightPad = 10.dp.toPx()
                val topPad = 10.dp.toPx()
                val bottomPad = 26.dp.toPx()

                val plotWidth = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val ySpan = (maxY - minY).coerceAtLeast(1e-6)
                val maxIdx = max(1, dates.lastIndex)

                fun indexToX(i: Int): Float = leftPad + (i.toFloat() / maxIdx.toFloat()) * plotWidth
                fun valueToY(v: Double): Float =
                    topPad + ((maxY - v) / ySpan).toFloat() * plotHeight

                // Horizontal grid lines + Y-axis labels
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
                        MarketSeriesCalculator.formatAxisTick(tickVal, assetClass, priceMode),
                        leftPad - 8.dp.toPx(),
                        y + 9f,
                        yAxisPaint
                    )
                }

                // Dashed reference line at 100.0 in Standardized mode
                if (priceMode == PriceMode.STANDARDIZED && 100.0 in minY..maxY) {
                    val y100 = valueToY(100.0)
                    drawLine(
                        color = Color(0xFF64748B),
                        start = Offset(leftPad, y100),
                        end = Offset(size.width - rightPad, y100),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                }

                // X-axis date labels (4 evenly spaced ticks)
                val xTicks = listOf(0, dates.lastIndex / 3, (dates.lastIndex * 2) / 3, dates.lastIndex).distinct()
                for (tIdx in xTicks) {
                    val x = indexToX(tIdx)
                    val label = formatShortDate(dates[tIdx])
                    val clampedX = x.coerceIn(leftPad + 24f, size.width - rightPad - 24f)
                    drawContext.canvas.nativeCanvas.drawText(
                        label,
                        clampedX,
                        size.height - 4.dp.toPx(),
                        xAxisPaint
                    )
                }

                // Plot every visible asset line
                val strokeWidthPx = if (visibleSeries.size > 7) 1.7.dp.toPx() else 2.2.dp.toPx()
                for (s in visibleSeries) {
                    val color = ChartPalette[s.colorIndex % ChartPalette.size]
                    val path = Path()
                    var started = false
                    var i = 0
                    while (i < dates.size) {
                        val v = s.plotValues[i]
                        if (v != null && v.isFinite()) {
                            val x = indexToX(i)
                            val y = valueToY(v)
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

                // Crosshair vertical line & active dots when user inspects
                inspectedIndex?.let { idx ->
                    val x = indexToX(idx)
                    drawLine(
                        color = Color(0xAAFFFFFF),
                        start = Offset(x, topPad),
                        end = Offset(x, topPad + plotHeight),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    )
                    for (s in visibleSeries) {
                        val v = s.plotValues.getOrNull(idx)
                        if (v != null && v.isFinite()) {
                            val color = ChartPalette[s.colorIndex % ChartPalette.size]
                            drawCircle(
                                color = color,
                                radius = 4.5.dp.toPx(),
                                center = Offset(x, valueToY(v))
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatShortDate(isoDate: String): String {
    // Convert YYYY-MM-DD -> YY-MM or MMM YY
    if (isoDate.length < 7) return isoDate
    val yr = isoDate.substring(2, 4)
    val mo = isoDate.substring(5, 7)
    val monthName = when (mo) {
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
        else -> mo
    }
    return "$monthName '$yr"
}
