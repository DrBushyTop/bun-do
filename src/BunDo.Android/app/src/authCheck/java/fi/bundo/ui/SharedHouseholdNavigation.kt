package fi.bundo.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.bundo.R

/** One line at every text size: a long Finnish word shrinks a little before it would break. */
@Composable
private fun Label(text: Int) = Text(stringResource(text), maxLines = 1, softWrap = false,
    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = LocalTextStyle.current.fontSize, stepSize = .5.sp))

@Composable
internal fun SharedHouseholdNavigation(selected: String, rail: Boolean = false, onSelect: (String) -> Unit) {
    val destinations = listOf(
        Triple("queue", R.string.task_active_view, R.drawable.ic_list),
        Triple("lists", R.string.lists_title, R.drawable.ic_list_checks),
        Triple("together", R.string.progress_together, R.drawable.ic_users),
        Triple("activity", R.string.progress_activity, R.drawable.ic_activity))
    val surface = MaterialTheme.colorScheme.surface
    if (rail) NavigationRail(Modifier.fillMaxHeight(), containerColor = surface, windowInsets = WindowInsets(0, 0, 0, 0)) {
        for ((id, label, icon) in destinations) NavigationRailItem(selected = selected == id, onClick = { onSelect(id) },
            modifier = Modifier.testTag("household-$id"), icon = { Icon(painterResource(icon), null, Modifier.size(22.dp)) }, label = { Label(label) })
    } else Column {
        HorizontalDivider()
        NavigationBar(containerColor = surface) {
            for ((id, label, icon) in destinations) NavigationBarItem(selected = selected == id, onClick = { onSelect(id) },
                modifier = Modifier.testTag("household-$id"),
                icon = { Icon(painterResource(icon), contentDescription = null, Modifier.size(22.dp)) }, label = { Label(label) })
        }
    }
}
