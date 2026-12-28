package fi.bundo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.nullableString
import org.json.JSONObject
import java.time.Instant

/** Everything about a task's time in one place: its day, hiding it for a while, and repeating it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharedWhenSheet(task: JSONObject, details: String, membership: JSONObject?, enabled: Boolean, onDetails: (String, Boolean) -> Unit,
    onAction: (SharedTaskAction) -> Unit, onRepeat: (String, String?) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.semantics { testTagsAsResourceId = true }.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).testTag("when-sheet"),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(task.getString("title"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            DetailSection(R.string.when_due) {
                var chosen by remember { mutableStateOf(false) }
                TaskDateFields(details, creating = false, enabled = enabled, placement = false, onDate = { chosen = true }) { onDetails(it, chosen) }
            }
            DetailSection(R.string.when_hide) {
                val hidden = task.nullableString("snoozedUntil")?.let { Instant.parse(it) > Instant.now() } == true
                Text(stringResource(R.string.when_hide_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (hidden) OutlinedButton(enabled = enabled, modifier = Modifier.testTag("task-unsnooze"),
                    onClick = { onAction(SharedTaskAction("ClearSnooze", task.toString())) }) { Text(stringResource(R.string.when_show_now)) }
                SharedSnoozePresets(task, membership, enabled, onAction)
            }
            if (task.isNull("parentId")) DetailSection(R.string.when_repeat) { SharedRepeatControls(task, membership, enabled, onRepeat) }
        }
    }
}
