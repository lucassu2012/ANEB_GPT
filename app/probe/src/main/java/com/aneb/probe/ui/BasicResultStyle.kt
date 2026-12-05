package com.aneb.probe.ui
import com.aneb.probe.ui.theme.AnebPalette
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Result-specific names; values come from the same palette as the rest of the app. */
internal object BasicResultStyle {
    val background = AnebPalette.Dark.Background
    val panel = AnebPalette.Dark.Card
    val line = AnebPalette.Dark.Hairline
    val ink = AnebPalette.Dark.Ink
    val secondary = AnebPalette.Dark.Muted
    val missing = AnebPalette.Neutral
    val mint = AnebPalette.Brand.Base
    val upload = AnebPalette.Brand.Upload
    val good = AnebPalette.Semantic.Excellent
    val caution = AnebPalette.Semantic.Fair
    val poor = AnebPalette.Semantic.Poor
}

@Composable
internal fun ResultText(value: String, size: Int, line: Int, color: Color = BasicResultStyle.ink,
                        weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier) {
    Text(value, modifier = modifier, color = color, fontFamily = FontFamily.SansSerif,
        fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = 0.sp)
}

@Composable
internal fun ResultSectionTitle(value: String, narrow: Boolean) {
    ResultText(value, 15, 23, weight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = if (narrow) 19.dp else 23.dp, bottom = 7.dp).semantics { heading() })
}

@Composable
internal fun ResultRule() { Spacer(Modifier.fillMaxWidth().height(1.dp).background(BasicResultStyle.line)) }

internal fun Modifier.resultSeparators(columns: Int): Modifier = drawBehind {
    for (i in 1 until columns) {
        val x = size.width * i / columns
        drawLine(BasicResultStyle.line, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
    }
}

@Composable
internal fun ResultSpeed(label: String, value: String, mark: LiveMark, accent: Color, narrow: Boolean, modifier: Modifier) {
    Column(modifier.padding(horizontal = if (narrow) 11.dp else 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Canvas(Modifier.size(17.dp)) {
                val d = size.minDimension
                val stroke = d * .08f
                val cy = if (mark == LiveMark.Download) 1f else -1f
                fun pt(x: Float, y: Float) = Offset(d * (.5f + x), d * (.5f + cy * y))
                drawCircle(accent, radius = d * .42f, style = Stroke(stroke))
                drawLine(accent, pt(0f, -.22f), pt(0f, .18f), stroke, StrokeCap.Round)
                drawLine(accent, pt(-.16f, .04f), pt(0f, .20f), stroke, StrokeCap.Round)
                drawLine(accent, pt(0f, .20f), pt(.16f, .04f), stroke, StrokeCap.Round)
            }
            ResultText(label, 13, 18, BasicResultStyle.secondary, FontWeight.Medium)
        }
        Spacer(Modifier.height(4.dp))
        ResultReading(value, "Mbps", if (narrow) 39 else 46, false)
    }
}

@Composable
internal fun ResultMini(label: String, value: String, unit: String, modifier: Modifier) {
    Column(modifier.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ResultText(label, 12, 17, BasicResultStyle.secondary)
        Spacer(Modifier.height(4.dp))
        ResultReading(value, unit, 23, true)
    }
}

/** Use the system-scaled, measured glyph widths. If a long value cannot share a line
 * with its unit, move the unit below; never ellipsize a real reading or turn NA into zero. */
@Composable
private fun ResultReading(value: String, unit: String, digitSp: Int, centered: Boolean) {
    val ink = if (value == "—") BasicResultStyle.missing else BasicResultStyle.ink
    val gap = if (centered) 3.dp else 4.dp
    val numberStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Light,
        fontSize = digitSp.sp, lineHeight = (digitSp * 1.08f).sp,
        letterSpacing = (-digitSp * .042f).sp, fontFeatureSettings = "tnum")
    val unitStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        fontSize = (if (centered) 11 else 12).sp, letterSpacing = 0.sp)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = if (centered) Alignment.TopCenter else Alignment.TopStart) {
        val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
        val gapPx = with(LocalDensity.current) { gap.roundToPx() }
        val digitsPx = measurer.measure(value, numberStyle, softWrap = false).size.width
        val unitPx = measurer.measure(unit, unitStyle, softWrap = false).size.width
        if (digitsPx + unitPx + gapPx <= widthPx) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                Text(value, Modifier.alignByBaseline(), style = numberStyle, color = ink)
                Text(unit, Modifier.alignByBaseline(), style = unitStyle, color = BasicResultStyle.secondary)
            }
        } else {
            Column(horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start) {
                Text(value, style = numberStyle, color = ink)
                Text(unit, style = unitStyle, color = BasicResultStyle.secondary)
            }
        }
    }
}
