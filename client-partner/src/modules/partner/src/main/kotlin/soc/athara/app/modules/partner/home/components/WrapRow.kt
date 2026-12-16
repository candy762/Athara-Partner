package soc.athara.app.modules.partner.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints

/**
 * Minimal wrapping row. Replaces foundation's FlowRow, whose binary signature differs
 * between Compose foundation versions and was crashing at runtime (NoSuchMethodError).
 * Only uses core ui Layout, so it is immune to foundation version drift.
 */
@Composable
fun WrapRow(
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val hSpace = horizontalArrangement.spacing.roundToPx()
        val vSpace = verticalArrangement.spacing.roundToPx()
        val maxWidth = constraints.maxWidth
        val itemConstraints = Constraints(maxWidth = maxWidth)
        val placeables = measurables.map { it.measure(itemConstraints) }

        val rows = mutableListOf<List<androidx.compose.ui.layout.Placeable>>()
        var current = mutableListOf<androidx.compose.ui.layout.Placeable>()
        var currentWidth = 0
        for (p in placeables) {
            val needed = if (current.isEmpty()) p.width else currentWidth + hSpace + p.width
            if (current.isNotEmpty() && needed > maxWidth) {
                rows += current
                current = mutableListOf()
                currentWidth = 0
            }
            currentWidth = if (current.isEmpty()) p.width else currentWidth + hSpace + p.width
            current += p
        }
        if (current.isNotEmpty()) rows += current

        val rowHeights = rows.map { r -> r.maxOf { it.height } }
        val totalHeight = rowHeights.sum() + vSpace * (rows.size - 1).coerceAtLeast(0)
        val width = if (constraints.hasBoundedWidth) maxWidth else rows.maxOfOrNull { r ->
            r.sumOf { it.width } + hSpace * (r.size - 1)
        } ?: 0

        layout(width.coerceIn(constraints.minWidth, constraints.maxWidth), totalHeight.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            var y = 0
            rows.forEachIndexed { i, r ->
                var x = 0
                r.forEach { p ->
                    p.placeRelative(x, y + (rowHeights[i] - p.height) / 2)
                    x += p.width + hSpace
                }
                y += rowHeights[i] + vSpace
            }
        }
    }
}
