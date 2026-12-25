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
import com.seananalytics.app.data.YieldCurveCalculator
import com.seananalytics.app.data.YieldCurveLine
import com.seananalytics.app.data.YieldMaturity
import com.seananalytics.app.ui.theme.ChartPalette
import com.seananalytics.app.ui.theme.ElectricBlue
import com.seananalytics.app.ui.theme.NavySurface
import com.seananalytics.app.ui.theme.NavySurfaceHigh
import com.seananalytics.app.ui.theme.SubtleBorder
import com.seananalytics.app.ui.theme.TextPrimary
import com.seananalytics.app.ui.theme.TextSecondary
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YieldCurveChart(
    curves: List<YieldCurveLine>,
    chartHeight: Dp = 270.dp,
    resetKey: Any = Unit,
    modifier: Modifier = Modifier
) {
    var inspectedMaturity by remember(resetKey) { mutableStateOf<YieldMaturity?>(null) }

    val availableMaturities = remember(curves) {
        YieldMaturity.entries.filter { m ->
            curves.any { it.points[m]?.isFinite() == true }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (curves.isEmpty() || availableMaturities.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(NavySurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (curves.isEmpty()) {
                        "Select at least one country or horizon above to plot."
                    } else {
                        "No yield curve data available for this date."
                    },
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            return
        }

        val (minY, maxY) = remember(curves) {
            var lo = Double.POSITIVE_INFINITY
            var hi = Double.NEGATIVE_INFINITY
            for (c in curves) {
                for (v in c.points.values) {
                    if (v != null && v.isFinite()) {
                        if (v < lo) lo = v
                        if (v > hi) hi = v
                    }
                }
            }
            if (!lo.isFinite() || !hi.isFinite()) {
                0.0 to 5.0
            } else if (hi - lo < 0.2) {
                (lo - 0.5) to (hi + 0.5)
            } else {
                val pad = (hi - lo) * 0.12
                (lo - pad) to (hi + pad)
            }
        }

        val activeMat = inspectedMaturity ?: if (YieldMaturity.Y10 in availableMaturities) {
            YieldMaturity.Y10
        } else {
            availableMaturities.last()
        }

        // Interactive maturity readout strip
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
                val dateTag = remember(curves) {
                    val distinctDates = curves.map { it.dateLabel }.filter { it.isNotBlank() }.distinct()
                    when {
                        distinctDates.isEmpty() -> ""
                        distinctDates.size == 1 -> " (${distinctDates.first()})"
                        else -> " (Multi-date)"
                    }
                }
                Text(
                    text = if (inspectedMaturity != null) {
                        "Tenor: ${activeMat.label}$dateTag"
                    } else {
                        "Benchmark Tenor: ${activeMat.label}"
                    },
                    color = TextPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (inspectedMaturity != null) "Tap to reset" else "Drag across tenors",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                curves.forEach { curve ->
                    val color = ChartPalette[curve.colorIndex % ChartPalette.size]
                    val v = curve.points[activeMat]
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
                            text = "${curve.label}: ${YieldCurveCalculator.formatYield(v)}",
                            color = TextPrimary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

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
        val xAxisHighlightPaint = remember(yTextPx) {
            Paint().apply {
                color = android.graphics.Color.parseColor("#38BDF8")
                textSize = yTextPx
                isFakeBoldText = true
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }
        }

        val allTenors = YieldMaturity.entries

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .clip(RoundedCornerShape(12.dp))
                .background(NavySurfaceHigh)
                .padding(top = 10.dp, bottom = 6.dp, end = 12.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(availableMaturities) {
                        val leftPadPx = 54.dp.toPx()
                        val rightPadPx = 14.dp.toPx()
                        fun xToNearestMaturity(x: Float): YieldMaturity {
                            val pw = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f)
                            val frac = ((x - leftPadPx) / pw).coerceIn(0f, 1f)
                            return availableMaturities.minByOrNull { abs(it.axisPosition - frac) }
                                ?: availableMaturities.first()
                        }
                        detectTapGestures { offset ->
                            inspectedMaturity = if (inspectedMaturity != null) null else xToNearestMaturity(offset.x)
                        }
                    }
                    .pointerInput(availableMaturities) {
                        val leftPadPx = 54.dp.toPx()
                        val rightPadPx = 14.dp.toPx()
                        fun xToNearestMaturity(x: Float): YieldMaturity {
                            val pw = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f)
                            val frac = ((x - leftPadPx) / pw).coerceIn(0f, 1f)
                            return availableMaturities.minByOrNull { abs(it.axisPosition - frac) }
                                ?: availableMaturities.first()
                        }
                        detectHorizontalDragGestures(
                            onDragStart = { offset -> inspectedMaturity = xToNearestMaturity(offset.x) },
                            onHorizontalDrag = { change, _ -> inspectedMaturity = xToNearestMaturity(change.position.x) }
                        )
                    }
            ) {
                val leftPad = 54.dp.toPx()
                val rightPad = 14.dp.toPx()
                val topPad = 12.dp.toPx()
                val bottomPad = 28.dp.toPx()

                val plotWidth = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val ySpan = (maxY - minY).coerceAtLeast(1e-6)

                fun maturityToX(m: YieldMaturity): Float = leftPad + m.axisPosition * plotWidth
                fun valueToY(v: Double): Float = topPad + ((maxY - v) / ySpan).toFloat() * plotHeight

                // Horizontal grid lines + Y-axis labels
                val ySteps = 4
                for (step in 0..ySteps) {
                    val frac = step.toFloat() / ySteps
                    val y = topPad + frac * plotHeight
                    val tickVal = maxY - frac * ySpan
                    drawLine(
                        color = SubtleBorder.copy(alpha = 0.7f),
                        start = Offset(leftPad, y),
                        end = Offset(size.width - rightPad, y),
                        strokeWidth = 1f
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        YieldCurveCalculator.formatAxisPct(tickVal),
                        leftPad - 8.dp.toPx(),
                        y + 8f,
                        yAxisPaint
                    )
                }

                // Zero-yield dashed reference line (highlights NIRP regimes cleanly)
                if (minY < 0.0 && maxY > 0.0) {
                    val y0 = valueToY(0.0)
                    drawLine(
                        color = TextSecondary.copy(alpha = 0.75f),
                        start = Offset(leftPad, y0),
                        end = Offset(size.width - rightPad, y0),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                }

                // Vertical maturity grid lines + X-axis tenor labels
                for (mat in allTenors) {
                    val x = maturityToX(mat)
                    val isInspected = inspectedMaturity == mat
                    drawLine(
                        color = if (isInspected) ElectricBlue.copy(alpha = 0.65f) else SubtleBorder.copy(alpha = 0.35f),
                        start = Offset(x, topPad),
                        end = Offset(x, topPad + plotHeight),
                        strokeWidth = if (isInspected) 2.2f else 1f,
                        pathEffect = if (isInspected) {
                            PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                        } else {
                            null
                        }
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        mat.label,
                        x,
                        size.height - 4.dp.toPx(),
                        if (isInspected) xAxisHighlightPaint else xAxisPaint
                    )
                }

                // Draw each yield curve (dashed historical curves first, solid primary curves on top)
                val sortedCurves = curves.sortedByDescending { it.dashed }
                for (curve in sortedCurves) {
                    val color = ChartPalette[curve.colorIndex % ChartPalette.size]
                    val validPts = allTenors.mapNotNull { mat ->
                        val v = curve.points[mat]
                        if (v != null && v.isFinite()) {
                            mat to Offset(maturityToX(mat), valueToY(v))
                        } else {
                            null
                        }
                    }
                    if (validPts.isEmpty()) continue

                    if (validPts.size >= 2) {
                        val path = Path()
                        path.moveTo(validPts.first().second.x, validPts.first().second.y)
                        for (i in 1 until validPts.size) {
                            path.lineTo(validPts[i].second.x, validPts[i].second.y)
                        }
                        drawPath(
                            path = path,
                            color = if (curve.dashed) color.copy(alpha = 0.80f) else color,
                            style = Stroke(
                                width = if (curve.dashed) 2.2.dp.toPx() else 2.8.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                                pathEffect = if (curve.dashed) {
                                    PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                                } else {
                                    null
                                }
                            )
                        )
                    }

                    // Draw crisp tenor nodes
                    for ((mat, pt) in validPts) {
                        val isActive = inspectedMaturity == mat
                        val outerR = if (isActive) 6.dp.toPx() else if (curve.dashed) 3.5.dp.toPx() else 4.5.dp.toPx()
                        val innerR = if (isActive) 4.dp.toPx() else if (curve.dashed) 2.2.dp.toPx() else 3.dp.toPx()
                        drawCircle(color = NavySurface, radius = outerR, center = pt)
                        drawCircle(color = color, radius = innerR, center = pt)
                    }
                }
            }
        }
    }
}
