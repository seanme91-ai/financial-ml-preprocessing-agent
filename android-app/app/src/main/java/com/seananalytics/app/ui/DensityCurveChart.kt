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
import com.seananalytics.app.data.AssetDistributionItem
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

private val AmberGold = Color(0xFFF59E0B)

@Composable
fun DensityCurveChart(
    item: AssetDistributionItem,
    chartHeight: Dp = 205.dp,
    modifier: Modifier = Modifier
) {
    val xs = item.densityX
    val ys = item.densityY
    var inspectedIdx by remember(item.asset, item.medianP50, item.condVol1y) { mutableStateOf<Int?>(null) }

    Column(modifier = modifier.fillMaxWidth()) {
        if (xs.size < 3 || xs.size != ys.size) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavySurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Text("Density curve unavailable", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            return
        }

        val unitSuffix = if (item.unit == "bps") " bp" else "%"
        val idxVal = inspectedIdx
        if (idxVal != null && idxVal in xs.indices) {
            val xSel = xs[idxVal]
            val ySel = ys[idxVal]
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
                    text = "1Y Return: ${formatSigned(xSel, item.unit)}$unitSuffix",
                    color = if (xSel >= 0.0) EmeraldUp else CoralDown,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Rel. Density: ${String.format(Locale.US, "%.0f%%", ySel * 100.0)} of peak",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .clip(RoundedCornerShape(12.dp))
                .background(NavySurfaceHigh)
                .pointerInput(xs.size, item.asset, item.medianP50) {
                    detectTapGestures { offset ->
                        val padL = 16.dp.toPx()
                        val padR = 16.dp.toPx()
                        val w = max(1f, size.width - padL - padR)
                        val frac = ((offset.x - padL) / w).coerceIn(0f, 1f)
                        inspectedIdx = (frac * (xs.size - 1)).roundToInt().coerceIn(0, xs.size - 1)
                    }
                }
                .pointerInput(xs.size, item.asset, item.medianP50) {
                    detectHorizontalDragGestures(
                        onDragEnd = { inspectedIdx = null },
                        onDragCancel = { inspectedIdx = null }
                    ) { change, _ ->
                        val padL = 16.dp.toPx()
                        val padR = 16.dp.toPx()
                        val w = max(1f, size.width - padL - padR)
                        val frac = ((change.position.x - padL) / w).coerceIn(0f, 1f)
                        inspectedIdx = (frac * (xs.size - 1)).roundToInt().coerceIn(0, xs.size - 1)
                    }
                }
        ) {
            val padL = 16.dp.toPx()
            val padR = 16.dp.toPx()
            val padT = 18.dp.toPx()
            val padB = 30.dp.toPx()
            val plotW = max(1f, size.width - padL - padR)
            val plotH = max(1f, size.height - padT - padB)
            val baseY = padT + plotH

            val minX = xs.first()
            val maxX = xs.last()
            val spanX = max(1e-6, maxX - minX)
            val maxY = max(1e-6, ys.maxOrNull() ?: 1.0)

            fun xToPx(v: Double): Float = (padL + ((v - minX) / spanX) * plotW).toFloat()
            fun yToPx(v: Double): Float = (baseY - (v / (maxY * 1.12)) * plotH).toFloat()

            fun interpY(xTarget: Double): Double {
                if (xTarget <= minX) return ys.first()
                if (xTarget >= maxX) return ys.last()
                for (i in 0 until xs.size - 1) {
                    if (xTarget >= xs[i] && xTarget <= xs[i + 1]) {
                        val f = (xTarget - xs[i]) / max(1e-9, xs[i + 1] - xs[i])
                        return ys[i] + f * (ys[i + 1] - ys[i])
                    }
                }
                return 0.0
            }

            fun buildBandPath(loVal: Double, hiVal: Double): Path {
                val lo = loVal.coerceIn(minX, maxX)
                val hi = hiVal.coerceIn(minX, maxX)
                val p = Path()
                if (hi <= lo) return p
                p.moveTo(xToPx(lo), baseY)
                p.lineTo(xToPx(lo), yToPx(interpY(lo)))
                for (i in xs.indices) {
                    if (xs[i] > lo && xs[i] < hi) {
                        p.lineTo(xToPx(xs[i]), yToPx(ys[i]))
                    }
                }
                p.lineTo(xToPx(hi), yToPx(interpY(hi)))
                p.lineTo(xToPx(hi), baseY)
                p.close()
                return p
            }

            // Horizontal baseline
            drawLine(
                color = SubtleBorder,
                start = Offset(padL, baseY),
                end = Offset(padL + plotW, baseY),
                strokeWidth = 1.dp.toPx()
            )

            // 1. Shaded full 90% band [P5, P95]
            drawPath(buildBandPath(item.p5, item.p95), color = ElectricBlue.copy(alpha = 0.14f), style = Fill)

            // 2. Shaded 50% IQR [P25, P75]
            drawPath(buildBandPath(item.p25, item.p75), color = ElectricBlue.copy(alpha = 0.28f), style = Fill)

            // 3. Shaded 5% left tail (CVaR danger zone: <= P5)
            drawPath(buildBandPath(minX, item.p5), color = CoralDown.copy(alpha = 0.42f), style = Fill)

            // 4. Shaded 5% right tail (>= P95)
            drawPath(buildBandPath(item.p95, maxX), color = EmeraldUp.copy(alpha = 0.28f), style = Fill)

            // 5. Smooth density outline stroke
            val curvePath = Path()
            for (i in xs.indices) {
                val px = xToPx(xs[i])
                val py = yToPx(ys[i])
                if (i == 0) curvePath.moveTo(px, py) else curvePath.lineTo(px, py)
            }
            drawPath(
                path = curvePath,
                color = ElectricBlue,
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // 6. Zero reference line (dashed)
            if (0.0 in minX..maxX) {
                val zPx = xToPx(0.0)
                drawLine(
                    color = TextSecondary.copy(alpha = 0.65f),
                    start = Offset(zPx, padT),
                    end = Offset(zPx, baseY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                )
            }

            // 7. Median (P50) vertical line + dot
            val medX = xToPx(item.medianP50.coerceIn(minX, maxX))
            val medY = yToPx(interpY(item.medianP50))
            drawLine(
                color = EmeraldUp,
                start = Offset(medX, medY),
                end = Offset(medX, baseY),
                strokeWidth = 2.dp.toPx()
            )
            drawCircle(color = EmeraldUp, radius = 3.5.dp.toPx(), center = Offset(medX, medY))

            // 8. Expected Mean vertical dashed line + amber dot
            val meanX = xToPx(item.expected1y.coerceIn(minX, maxX))
            val meanY = yToPx(interpY(item.expected1y))
            drawLine(
                color = AmberGold.copy(alpha = 0.85f),
                start = Offset(meanX, meanY),
                end = Offset(meanX, baseY),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
            )
            drawCircle(color = AmberGold, radius = 3.5.dp.toPx(), center = Offset(meanX, meanY))

            // 9. Touch cursor
            if (idxVal != null && idxVal in xs.indices) {
                val cx = xToPx(xs[idxVal])
                val cy = yToPx(ys[idxVal])
                drawLine(
                    color = TextPrimary.copy(alpha = 0.55f),
                    start = Offset(cx, padT),
                    end = Offset(cx, baseY),
                    strokeWidth = 1.dp.toPx()
                )
                drawCircle(color = TextPrimary, radius = 4.5.dp.toPx(), center = Offset(cx, cy))
            }

            // 10. Clean axis labels (P5, 0 if inside, P50, P95)
            val labelPaint = Paint().apply {
                isAntiAlias = true
                textSize = 10.sp.toPx()
                color = android.graphics.Color.parseColor("#94A3B8")
                textAlign = Paint.Align.CENTER
            }
            val p5Px = xToPx(item.p5.coerceIn(minX, maxX)).coerceIn(padL + 22f, padL + plotW - 22f)
            val p95Px = xToPx(item.p95.coerceIn(minX, maxX)).coerceIn(padL + 22f, padL + plotW - 22f)
            val lblY = size.height - 8.dp.toPx()

            labelPaint.color = android.graphics.Color.parseColor("#F43F5E")
            drawContext.canvas.nativeCanvas.drawText("P5 ${formatCompact(item.p5, item.unit)}", p5Px, lblY, labelPaint)

            labelPaint.color = android.graphics.Color.parseColor("#22C55E")
            val medLblX = medX.coerceIn(p5Px + 42f, max(p5Px + 42f, p95Px - 42f))
            drawContext.canvas.nativeCanvas.drawText("P50 ${formatCompact(item.medianP50, item.unit)}", medLblX, lblY, labelPaint)

            labelPaint.color = android.graphics.Color.parseColor("#38BDF8")
            drawContext.canvas.nativeCanvas.drawText("P95 ${formatCompact(item.p95, item.unit)}", p95Px, lblY, labelPaint)
        }

        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendDot(CoralDown, "5% Tail (CVaR)")
            LegendDot(ElectricBlue, "IQR [P25–P75]")
            LegendDot(EmeraldUp, "Median P50")
            LegendDot(AmberGold, "Mean")
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(text = label, color = TextSecondary, fontSize = 10.sp)
    }
}

private fun formatSigned(v: Double, unit: String): String {
    return if (unit == "bps") {
        String.format(Locale.US, "%+.0f", v)
    } else {
        String.format(Locale.US, "%+.1f", v)
    }
}

private fun formatCompact(v: Double, unit: String): String {
    return if (unit == "bps") {
        String.format(Locale.US, "%+.0fbp", v)
    } else {
        String.format(Locale.US, "%+.0f%%", v)
    }
}
