package com.seananalytics.app.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seananalytics.app.data.HistoricalFanSeries
import com.seananalytics.app.data.MonthlyTimeRange
import com.seananalytics.app.ui.theme.CoralDown
import com.seananalytics.app.ui.theme.ElectricBlue
import com.seananalytics.app.ui.theme.EmeraldUp
import com.seananalytics.app.ui.theme.NavySurfaceHigh
import com.seananalytics.app.ui.theme.SubtleBorder
import com.seananalytics.app.ui.theme.TextPrimary
import com.seananalytics.app.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun ReturnDistFanChart(
    dates: List<String>,
    fan: HistoricalFanSeries,
    timeRange: MonthlyTimeRange,
    chartHeight: Dp = 220.dp,
    modifier: Modifier = Modifier
) {
    val total = min(dates.size, fan.p50.size)
    val startIdx = remember(total, timeRange) {
        if (total <= 0) 0
        else if (timeRange.months == null || timeRange.months >= total) 0
        else max(0, total - timeRange.months)
    }
    val subDates = remember(dates, startIdx, total) { if (total > 0) dates.subList(startIdx, total) else emptyList() }
    val p5 = remember(fan, startIdx, total) { if (total > 0) fan.p5.subList(startIdx, total) else emptyList() }
    val p25 = remember(fan, startIdx, total) { if (total > 0) fan.p25.subList(startIdx, total) else emptyList() }
    val p50 = remember(fan, startIdx, total) { if (total > 0) fan.p50.subList(startIdx, total) else emptyList() }
    val p75 = remember(fan, startIdx, total) { if (total > 0) fan.p75.subList(startIdx, total) else emptyList() }
    val p95 = remember(fan, startIdx, total) { if (total > 0) fan.p95.subList(startIdx, total) else emptyList() }
    val act = remember(fan, startIdx, total) { if (total > 0) fan.actual.subList(startIdx, total) else emptyList() }

    var inspectedIdx by remember(fan.key, timeRange, subDates.size) { mutableStateOf<Int?>(null) }

    Column(modifier = modifier.fillMaxWidth()) {
        if (subDates.size < 2) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavySurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Text("No historical fan data available", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            return
        }

        val unitSuffix = if (fan.unit == "bps") "bp" else "%"
        val idxSel = inspectedIdx
        if (idxSel != null && idxSel in subDates.indices) {
            val aVal = act[idxSel]
            val loVal = p5[idxSel]
            val midVal = p50[idxSel]
            val hiVal = p95[idxSel]
            val inside = aVal != null && loVal != null && hiVal != null && aVal in loVal..hiVal
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(NavySurfaceHigh)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${subDates[idxSel]} • Act ${fmtFan(aVal, fan.unit)}$unitSuffix",
                    color = if (inside) EmeraldUp else CoralDown,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "[${fmtFan(loVal, fan.unit)} | ${fmtFan(midVal, fan.unit)} | ${fmtFan(hiVal, fan.unit)}]",
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        val (minY, maxY) = remember(p5, p95, act) {
            var lo = Double.POSITIVE_INFINITY
            var hi = Double.NEGATIVE_INFINITY
            for (arr in listOf(p5, p95, act)) {
                for (v in arr) {
                    if (v != null && v.isFinite()) {
                        if (v < lo) lo = v
                        if (v > hi) hi = v
                    }
                }
            }
            if (!lo.isFinite() || !hi.isFinite() || hi - lo < 1e-6) -20.0 to 20.0
            else {
                val pad = (hi - lo) * 0.08
                (lo - pad) to (hi + pad)
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .clip(RoundedCornerShape(12.dp))
                .background(NavySurfaceHigh)
                .pointerInput(subDates.size, fan.key, timeRange) {
                    detectTapGestures { offset ->
                        val padL = 44.dp.toPx()
                        val padR = 12.dp.toPx()
                        val w = max(1f, size.width - padL - padR)
                        val frac = ((offset.x - padL) / w).coerceIn(0f, 1f)
                        inspectedIdx = (frac * (subDates.size - 1)).roundToInt().coerceIn(0, subDates.size - 1)
                    }
                }
                .pointerInput(subDates.size, fan.key, timeRange) {
                    detectHorizontalDragGestures(
                        onDragEnd = { inspectedIdx = null },
                        onDragCancel = { inspectedIdx = null }
                    ) { change, _ ->
                        val padL = 44.dp.toPx()
                        val padR = 12.dp.toPx()
                        val w = max(1f, size.width - padL - padR)
                        val frac = ((change.position.x - padL) / w).coerceIn(0f, 1f)
                        inspectedIdx = (frac * (subDates.size - 1)).roundToInt().coerceIn(0, subDates.size - 1)
                    }
                }
        ) {
            val padL = 44.dp.toPx()
            val padR = 12.dp.toPx()
            val padT = 14.dp.toPx()
            val padB = 26.dp.toPx()
            val plotW = max(1f, size.width - padL - padR)
            val plotH = max(1f, size.height - padT - padB)
            val spanY = max(1e-6, maxY - minY)
            val nPts = subDates.size

            fun xAt(i: Int): Float = padL + (i.toFloat() / max(1, nPts - 1)) * plotW
            fun yAt(v: Double): Float = (padT + ((maxY - v) / spanY) * plotH).toFloat()

            // Horizontal gridlines & y-axis labels
            val axisPaint = Paint().apply {
                isAntiAlias = true
                textSize = 9.5.sp.toPx()
                color = android.graphics.Color.parseColor("#94A3B8")
                textAlign = Paint.Align.RIGHT
            }
            val nGrid = 4
            for (g in 0..nGrid) {
                val v = minY + (maxY - minY) * (g.toDouble() / nGrid)
                val py = yAt(v)
                drawLine(
                    color = SubtleBorder.copy(alpha = 0.65f),
                    start = Offset(padL, py),
                    end = Offset(padL + plotW, py),
                    strokeWidth = 0.8.dp.toPx()
                )
                drawContext.canvas.nativeCanvas.drawText(
                    "${fmtFan(v, fan.unit)}$unitSuffix",
                    padL - 5.dp.toPx(),
                    py + 3.dp.toPx(),
                    axisPaint
                )
            }

            // Shaded ribbon helper
            fun drawRibbon(loArr: List<Double?>, hiArr: List<Double?>, fill: Color) {
                val path = Path()
                var started = false
                val validIndices = (0 until nPts).filter { loArr[it] != null && hiArr[it] != null }
                if (validIndices.size < 2) return
                for (i in validIndices) {
                    val x = xAt(i)
                    val y = yAt(hiArr[i]!!)
                    if (!started) {
                        path.moveTo(x, y)
                        started = true
                    } else {
                        path.lineTo(x, y)
                    }
                }
                for (i in validIndices.asReversed()) {
                    path.lineTo(xAt(i), yAt(loArr[i]!!))
                }
                path.close()
                drawPath(path, color = fill, style = Fill)
            }

            // 1. 90% Fan [P5, P95]
            drawRibbon(p5, p95, ElectricBlue.copy(alpha = 0.16f))
            // 2. 50% IQR Fan [P25, P75]
            drawRibbon(p25, p75, ElectricBlue.copy(alpha = 0.28f))

            // 3. Zero line
            if (0.0 in minY..maxY) {
                val zy = yAt(0.0)
                drawLine(
                    color = TextSecondary.copy(alpha = 0.55f),
                    start = Offset(padL, zy),
                    end = Offset(padL + plotW, zy),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                )
            }

            // 4. Median P50 dashed line
            val medPath = Path()
            var medStarted = false
            for (i in 0 until nPts) {
                val v = p50[i] ?: continue
                if (!medStarted) {
                    medPath.moveTo(xAt(i), yAt(v))
                    medStarted = true
                } else {
                    medPath.lineTo(xAt(i), yAt(v))
                }
            }
            drawPath(
                medPath,
                color = ElectricBlue,
                style = Stroke(
                    width = 1.6.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                )
            )

            // 5. Realized Actual 1Y Return solid line
            val actPath = Path()
            var actStarted = false
            for (i in 0 until nPts) {
                val v = act[i]
                if (v == null) {
                    actStarted = false
                    continue
                }
                if (!actStarted) {
                    actPath.moveTo(xAt(i), yAt(v))
                    actStarted = true
                } else {
                    actPath.lineTo(xAt(i), yAt(v))
                }
            }
            drawPath(
                actPath,
                color = EmeraldUp,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // 6. Inspected vertical cursor
            if (idxSel != null && idxSel in 0 until nPts) {
                val cx = xAt(idxSel)
                drawLine(
                    color = TextPrimary.copy(alpha = 0.6f),
                    start = Offset(cx, padT),
                    end = Offset(cx, padT + plotH),
                    strokeWidth = 1.dp.toPx()
                )
                act[idxSel]?.let { av ->
                    drawCircle(color = EmeraldUp, radius = 4.dp.toPx(), center = Offset(cx, yAt(av)))
                }
            }

            // 7. X-axis date ticks (start, mid, end)
            val datePaint = Paint().apply {
                isAntiAlias = true
                textSize = 9.5.sp.toPx()
                color = android.graphics.Color.parseColor("#94A3B8")
            }
            val yLbl = size.height - 6.dp.toPx()
            datePaint.textAlign = Paint.Align.LEFT
            drawContext.canvas.nativeCanvas.drawText(subDates.first(), padL, yLbl, datePaint)
            datePaint.textAlign = Paint.Align.CENTER
            drawContext.canvas.nativeCanvas.drawText(subDates[nPts / 2], padL + plotW / 2f, yLbl, datePaint)
            datePaint.textAlign = Paint.Align.RIGHT
            drawContext.canvas.nativeCanvas.drawText(subDates.last(), padL + plotW, yLbl, datePaint)
        }

        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FanLegendDot(EmeraldUp, "Realized 1Y")
            FanLegendDot(ElectricBlue, "Median P50")
            FanLegendDot(ElectricBlue.copy(alpha = 0.45f), "IQR / 90% Fan")
        }
    }
}

@Composable
private fun FanLegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(text = label, color = TextSecondary, fontSize = 10.sp)
    }
}

private fun fmtFan(v: Double?, unit: String): String {
    if (v == null || !v.isFinite()) return "--"
    return if (unit == "bps") String.format(Locale.US, "%+.0f", v) else String.format(Locale.US, "%+.0f", v)
}
