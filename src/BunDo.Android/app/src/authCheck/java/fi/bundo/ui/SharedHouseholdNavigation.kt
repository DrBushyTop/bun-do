package fi.bundo.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fi.bundo.R

/**
 * Four labels share the width in equal parts, so they grow with the text size only as far as the longest still fits on one line.
 * All stay equal, and none is cut.
 */
@Composable
private fun labelScale(labels: List<String>, room: Dp): Float {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium
    val plain = Density(density.density, 1f)
    val widest = remember(labels, style, plain) { labels.maxOf { measurer.measure(it, style, softWrap = false, density = plain).size.width } }
    return minOf(density.fontScale, maxOf(1.2f, with(plain) { room.toPx() } / widest))
}

@Composable
private fun Label(text: String, scale: Float) {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) { Text(text, maxLines = 1, softWrap = false) }
}

@Composable
internal fun SharedHouseholdNavigation(selected: String, rail: Boolean = false, onSelect: (String) -> Unit) {
    val destinations = listOf(
        Triple("queue", R.string.task_active_view, R.drawable.ic_list),
        Triple("lists", R.string.lists_title, R.drawable.ic_list_checks),
        Triple("together", R.string.progress_together, R.drawable.ic_users),
        Triple("activity", R.string.progress_activity, R.drawable.ic_activity))
    val surface = MaterialTheme.colorScheme.surface
    val labels = destinations.map { stringResource(it.second) }
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    // The bar keeps 4 dp at both sides and 8 dp between its items, and labels as large as fits still need air between them.
    val scale = labelScale(labels, if (rail) 76.dp else (width - 32.dp) / 4 - 8.dp)
    if (rail) NavigationRail(Modifier.fillMaxHeight(), containerColor = surface, windowInsets = WindowInsets(0, 0, 0, 0)) {
        destinations.forEachIndexed { index, (id, _, icon) -> NavigationRailItem(selected = selected == id, onClick = { onSelect(id) },
            modifier = Modifier.testTag("household-$id"), icon = { Icon(painterResource(icon), null, Modifier.size(20.dp)) }, label = { Label(labels[index], scale) }) }
    } else Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        NavigationBar(Modifier.padding(horizontal = 4.dp), containerColor = surface) {
            destinations.forEachIndexed { index, (id, _, icon) -> NavigationBarItem(selected = selected == id, onClick = { onSelect(id) },
                modifier = Modifier.testTag("household-$id"),
                icon = { Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp)) }, label = { Label(labels[index], scale) }) }
        }
    }
}
