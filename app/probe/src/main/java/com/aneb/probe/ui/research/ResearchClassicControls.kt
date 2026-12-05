package com.aneb.probe.ui.research

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.aneb.probe.ui.components.AnebDetailSection
import com.aneb.probe.ui.theme.AnebTheme

/** Reader layout only: no file, permission, export or destructive action is handled here. */
@Composable
internal fun ResearchSection(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    AnebDetailSection(modifier) { Column(Modifier.fillMaxWidth(), content = content) }
}

@Composable
internal fun ResearchPrimary(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    Button(onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(8.dp), content = content)
}

@Composable
internal fun ResearchSecondary(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val c = AnebTheme.colors
    OutlinedButton(onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, c.hairline), colors = ButtonDefaults.outlinedButtonColors(contentColor = c.ink), content = content)
}

/** This is an interactive filter, unlike a passive green capability badge. */
@Composable
internal fun ResearchFilter(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = AnebTheme.colors
    FilterChip(selected = selected, onClick = onClick, label = label, modifier = modifier, enabled = enabled,
        shape = RoundedCornerShape(8.dp), colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent, labelColor = c.muted,
            selectedContainerColor = c.brand.copy(alpha = .10f), selectedLabelColor = c.brand))
}
