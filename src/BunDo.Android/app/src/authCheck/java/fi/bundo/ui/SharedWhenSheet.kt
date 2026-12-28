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
import java.time.Instant
import org.json.JSONObject

/** Everything about a task's time in one place: its day, hiding it for a while, and repeating it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharedWhenSheet(task: JSONObject, details: String, membership: JSONObject?, enabled: Boolean, onDetails: (String, Boolean) -> Unit,
    onAction: (SharedTaskAction) -> Unit, onRepeat: (String, String?) -> Unit, failed: Boolean = false, repeatFailed: Boolean = false, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (darkTheme()) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surface) {
        Column(Modifier.semantics { testTagsAsResourceId = true }.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp).testTag("when-sheet"),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(task.getString("title"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            // A repeat is saved on its own. Until then the rest waits, so that one tap cannot lose what was written.
            var repeating by remember { mutableStateOf(false) }
            val ready = enabled && !repeating
            Column {
                TaskDateFields(R.string.when_due, details, ready, onChange = onDetails)
                if (failed) Text(stringResource(R.string.task_changed_retry), Modifier.testTag("when-failed"), color = MaterialTheme.colorScheme.error)
            }
            DetailSection(R.string.when_hide) {
                val today = java.time.LocalDate.now(java.time.ZoneId.of(membership?.optString("timeZoneId", "Europe/Helsinki") ?: "Europe/Helsinki"))
                val hidden = task.nullableString("snoozedUntil")?.let { Instant.parse(it) > Instant.now() } == true
                Text(listOfNotNull(stringResource(if (nextMonday(today) == null) R.string.when_hide_hint_sunday else R.string.when_hide_hint, timeText(MORNING)),
                    if (task.isNull("due")) null else stringResource(R.string.when_hide_due)).joinToString(" "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (hidden) OutlinedButton(enabled = ready, modifier = Modifier.testTag("task-unsnooze"),
                    onClick = { onAction(SharedTaskAction("ClearSnooze", task.toString())) }) { Text(stringResource(R.string.when_show_now)) }
                SharedSnoozePresets(task, membership, ready, onAction)
            }
            if (task.isNull("parentId")) DetailSection(R.string.when_repeat) { SharedRepeatControls(task, membership, enabled, repeatFailed, { repeating = it }, onRepeat) }
        }
    }
}
