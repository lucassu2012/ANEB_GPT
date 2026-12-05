package com.aneb.probe.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aneb.probe.ui.theme.AnebTheme

internal enum class LiveMark { Back, Close, Download, Upload }

/** Classic 24-unit line artwork; never delegates controls to the emoji or text font. */
@Composable
internal fun LiveMarkIcon(mark: LiveMark, tint: Color, size: Dp = 20.dp) {
    Canvas(Modifier.size(size)) {
        val step = this.size.minDimension / 24f
        fun line(x1: Int, y1: Int, x2: Int, y2: Int) =
            drawLine(tint, Offset(x1 * step, y1 * step), Offset(x2 * step, y2 * step),
                strokeWidth = 1.7f * step, cap = StrokeCap.Round)
        when (mark) {
            LiveMark.Back -> { line(15, 5, 8, 12); line(8, 12, 15, 19) }
            LiveMark.Close -> { line(6, 6, 18, 18); line(18, 6, 6, 18) }
            LiveMark.Download -> { line(12, 4, 12, 20); line(6, 14, 12, 20); line(18, 14, 12, 20) }
            LiveMark.Upload -> { line(12, 20, 12, 4); line(6, 10, 12, 4); line(18, 10, 12, 4) }
        }
    }
}

@Composable
internal fun LiveNavControl(mark: LiveMark, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.size(48.dp).semantics { contentDescription = label }.clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) { LiveMarkIcon(mark, AnebTheme.colors.ink) }
}
