package fi.bundo.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Two related actions share a line in equal halves. When their words do not fit, they stack at full width. */
@Composable
internal fun ActionPair(modifier: Modifier = Modifier, gap: Dp = 12.dp, height: Dp = 44.dp, secondary: @Composable (Modifier) -> Unit, primary: @Composable (Modifier) -> Unit) =
    Layout({ secondary(Modifier.heightIn(min = height)); primary(Modifier.heightIn(min = height)) }, modifier.fillMaxWidth()) { items, limits ->
        val space = gap.roundToPx()
        val half = (limits.maxWidth - space) / 2
        if (items.all { it.maxIntrinsicWidth(Constraints.Infinity) <= half }) {
            val placed = items.map { it.measure(Constraints.fixedWidth(half)) }
            layout(limits.maxWidth, placed.maxOf { it.height }) { placed.forEachIndexed { index, item -> item.placeRelative(index * (half + space), 0) } }
        } else {
            val placed = items.map { it.measure(Constraints.fixedWidth(limits.maxWidth)) }
            val between = 8.dp.roundToPx()
            layout(limits.maxWidth, placed.sumOf { it.height } + between) {
                var y = 0
                placed.forEach { it.placeRelative(0, y); y += it.height + between }
            }
        }
    }
