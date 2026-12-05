package com.aneb.probe.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aneb.probe.ui.theme.AnebTheme

internal data class SampleBarGeometry(val left: Float, val width: Float) {
    val center: Float get() = left + width / 2f
}

internal fun observedChartSamples(samples: List<Double>): List<Double> =
    samples.filter { it.isFinite() && it >= 0.0 }

/** No implied timestamps. Spread real samples, not fictitious slots, across the measured plot width. */
internal fun sampleBarGeometry(width: Float, count: Int, index: Int, maxBarWidth: Float): SampleBarGeometry {
    require(width.isFinite() && width >= 0f && maxBarWidth.isFinite() && maxBarWidth > 0f)
    require(count > 0 && index in 0 until count)
    val bar = minOf(maxBarWidth, width / count * .68f)
    val left = if (count == 1) (width - bar) / 2f else (width - bar) * (index.toFloat() / (count - 1))
    return SampleBarGeometry(left, bar)
}

/** Independent, ordinal plots: different units, sample counts and sources never share a time axis. */
@Composable
internal fun ActualSampleChart(
    bars: List<Double>, line: List<Double>, barsLabel: String, lineLabel: String,
    modifier: Modifier = Modifier, reference: Double? = null,
) {
    val c = AnebTheme.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(bars to barsLabel, line to lineLabel).forEachIndexed { row, (samples, label) ->
            if (label.isBlank()) return@forEachIndexed
            val valid = observedChartSamples(samples)
            val ref = reference?.takeIf { row == 1 && it.isFinite() && it >= 0.0 }
            Text("$label  ·  " + if (valid.isEmpty()) "暂无样本" else "${valid.size} 个样本",
                fontSize = 12.sp, lineHeight = 16.sp, color = c.muted)
            if (valid.isNotEmpty()) Canvas(Modifier.fillMaxWidth().height(if (row == 0) 36.dp else 43.dp)) {
                val w = size.width
                val h = size.height
                val top = 3.dp.toPx()
                val bottom = (h - top).coerceAtLeast(top)
                val ceiling = maxOf(valid.maxOrNull() ?: 0.0, ref ?: 0.0).takeIf { it > 0 } ?: 1.0
                fun y(value: Double) = bottom - (value / ceiling).toFloat() * (bottom - top)
                drawLine(c.hairline, Offset(0f, bottom), Offset(w, bottom), 1.dp.toPx())
                if (ref != null) drawLine(c.muted, Offset(0f, y(ref)), Offset(w, y(ref)), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
                val path = Path()
                valid.forEachIndexed { i, value ->
                    val g = sampleBarGeometry(w, valid.size, i, 5.dp.toPx())
                    val pos = Offset(g.center, y(value))
                    if (row == 0) {
                        if (value == 0.0) drawLine(c.brand, Offset(g.left, bottom), Offset(g.left + g.width, bottom), 1.dp.toPx())
                        else drawRect(c.brand.copy(alpha = .72f), Offset(g.left, pos.y), Size(g.width, bottom - pos.y))
                    } else {
                        if (i == 0) path.moveTo(pos.x, pos.y) else path.lineTo(pos.x, pos.y)
                        if (i == valid.lastIndex) drawCircle(c.ink, minOf(2.dp.toPx(), g.width / 2), pos)
                    }
                }
                if (row == 1 && valid.size > 1) drawPath(path, c.ink, style = Stroke(1.6.dp.toPx()))
            }
        }
        Text(if (lineLabel.isBlank() || barsLabel.isBlank()) "横向按采样顺序排列，不表示等时间间隔。" else
            "横向按各自采样顺序排列，不表示相同时刻。", fontSize = 11.sp, lineHeight = 15.sp, color = c.muted)
    }
}
