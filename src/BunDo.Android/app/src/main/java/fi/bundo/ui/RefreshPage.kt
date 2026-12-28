package fi.bundo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import fi.bundo.R

/** Automatic reads stay quiet. Only an explicit pull shows refresh progress. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RefreshPage(label: String, refreshing: Boolean, enabled: Boolean, onRefresh: () -> Unit,
    modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    var manual by remember { mutableStateOf(false) }
    LaunchedEffect(manual, refreshing) { if (!refreshing) manual = false }
    val refresh = { if (enabled && !refreshing) { manual = true; onRefresh() } }
    PullToRefreshBox(isRefreshing = manual && refreshing, onRefresh = refresh,
        modifier = modifier.fillMaxSize().semantics {
            customActions = listOf(CustomAccessibilityAction(label) {
                if (enabled && !refreshing) { refresh(); true } else false
            })
        }, content = content)
}

@Composable
internal fun RefreshHeading(title: String, refreshLabel: String, enabled: Boolean, onRefresh: () -> Unit, onBack: (() -> Unit)? = null) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // The arrow stands where it does on every other page, a little left of the text below it.
        if (onBack != null) BackAction(onBack, Modifier.offset(x = (-12).dp).testTag("back"))
        Text(title, style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.weight(1f).offset(x = if (onBack == null) 0.dp else (-4).dp).semantics { heading() })
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.testTag("page-options")) {
                Icon(lineIcon(R.drawable.ic_ellipsis_vertical), stringResource(R.string.queue_tools))
            }
            DropdownMenu(menu, { menu = false }) {
                MenuAction(refreshLabel, R.drawable.ic_refresh_cw, "page-refresh", enabled) { menu = false; onRefresh() }
            }
        }
    }
}
