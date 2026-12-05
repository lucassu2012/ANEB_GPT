package com.aneb.probe.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The same 24-unit outline paths as the approved offline design. No icon font or emoji fallback. */
internal enum class ClassicMark(val path: String) {
    Brand("M2 17l6-11 4 7 3-5 6 10 M6 15h5"),
    Meter("M4 18a10 10 0 1 1 16 0 M12 13l4.5-6 M12 13h.01"),
    Record("M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0 M7 12l3 3 7-7"),
    Pin("M20 9c0 5-8 13-8 13S4 14 4 9a8 8 0 1 1 16 0z M14 9a2 2 0 1 1-4 0 2 2 0 1 1 4 0"),
    Settings("M9 3l1-2h4l1 2 2 1 2-.3 2 3-1.2 2v2l1.3 2-2 3-2-.3-2 1-1 2h-4l-1-2-2-1-2 .3-2-3 1.2-2v-2L3 7l2-3 2 .3z M15 10a3 3 0 1 1-6 0 3 3 0 1 1 6 0"),
    Globe("M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0 M2 12h20 M12 2c5 5 5 15 0 20-5-5-5-15 0-20"),
    Wifi("M2 8q10-8 20 0 M5 12q7-6 14 0 M8.5 16q3.5-3 7 0 M12 19h.01"),
    Config("M3 7h16l-3-3 M21 16H5l3 3"),
    Bars("M4 6h16 M4 12h16 M4 18h16"),
    Document("M6 4h9l4 4v12H6z M14 4v5h5 M9 13h7 M9 16h5"),
    Voice("M3 10v4 M7 6v12 M12 3v18 M17 7v10 M21 10v4"),
    Pulse("M2 12h5l3-7 4 14 3-7h5"),
    Check("M5 12l4 4L19 6"),
    Back("M14.5 5l-7 7 7 7"),
    Next("M9.5 5l7 7-7 7"),
}

@Composable
internal fun ClassicNavIcon(mark: ClassicMark, tint: Color, side: Dp = 20.dp) {
    val shape = remember(mark) { PathParser().parsePathString(mark.path).toPath() }
    Canvas(Modifier.size(side)) {
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            drawPath(shape, tint, style = Stroke(width = 1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
