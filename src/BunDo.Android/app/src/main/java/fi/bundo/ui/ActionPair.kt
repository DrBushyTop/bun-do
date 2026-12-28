package fi.bundo.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/** Two related actions share a line in equal halves. When their words do not fit, they stack at full width. */
@Composable
internal fun ActionPair(modifier: Modifier = Modifier, secondary: @Composable (Modifier) -> Unit, primary: @Composable (Modifier) -> Unit) =
    Layout({ secondary(Modifier.heightIn(min = 44.dp)); primary(Modifier.heightIn(min = 44.dp)) }, modifier.fillMaxWidth()) { items, limits ->
        val gap = 12.dp.roundToPx()
        val half = (limits.maxWidth - gap) / 2
        if (items.all { it.maxIntrinsicWidth(Constraints.Infinity) <= half }) {
            val placed = items.map { it.measure(Constraints.fixedWidth(half)) }
            layout(limits.maxWidth, placed.maxOf { it.height }) { placed.forEachIndexed { index, item -> item.placeRelative(index * (half + gap), 0) } }
        } else {
            val placed = items.map { it.measure(Constraints.fixedWidth(limits.maxWidth)) }
            layout(limits.maxWidth, placed.sumOf { it.height } + 4.dp.roundToPx()) {
                var y = 0
                placed.forEach { it.placeRelative(0, y); y += it.height + 4.dp.roundToPx() }
            }
        }
    }
