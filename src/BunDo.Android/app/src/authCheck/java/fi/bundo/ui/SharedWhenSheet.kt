package fi.bundo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.nullableString
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private class Closing(val task: JSONObject, val details: String, val choice: String)

/** Everything about a task's time in one place: its day, hiding it for a while, and repeating it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharedWhenSheet(current: JSONObject, shown: String, membership: JSONObject?, enabled: Boolean, onDetails: (String, Boolean) -> Unit,
    onAction: (SharedTaskAction) -> Unit, onRepeat: (String, String?, () -> Unit) -> Unit, claimedSteps: Boolean = false, failed: Boolean = false, repeatFailed: Boolean = false,
    onClosed: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val motion = LocalHouseholdMotion.current.enabled
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // While the sheet closes it stays as it was tapped, so the choice is seen and nothing in it jumps.
    var closing by remember { mutableStateOf<Closing?>(null) }
    val task = closing?.task ?: current
    val details = closing?.details ?: shown
    fun close(picked: String = details, choice: String = "") {
        if (closing != null) return
        closing = Closing(task, picked, choice)
        scope.launch {
            delay(150)
            try { if (motion) sheet.hide() } finally { onClosed() }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet,
        containerColor = if (darkTheme()) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surface) {
        Column(Modifier.semantics { testTagsAsResourceId = true }.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp).testTag("when-sheet"),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(task.getString("title"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            // A repeat is saved on its own. Until then the rest waits, so that one tap cannot lose what was written.
            var repeating by remember { mutableStateOf(false) }
            val ready = enabled && !repeating
            Column {
                TaskDateFields(R.string.when_due, details, ready) { next, chosen ->
                    // Moving a task is one tap. A first day leaves the sheet open, where a time can still be added to it.
                    val moved = chosen && !task.isNull("due")
                    val same = chosen && JSONObject(next).opt("due")?.toString() == JSONObject(details).opt("due")?.toString()
                    if (closing == null && !same) { if (moved) close(next); onDetails(next, moved) }
                }
                if (failed) Text(stringResource(R.string.task_changed_retry), Modifier.testTag("when-failed"), color = MaterialTheme.colorScheme.error)
            }
            // Hiding is for everyone, which nobody would guess from a tap on their own phone.
            val family = (membership?.optJSONArray("members")?.length() ?: 0) > 1
            DetailSection(if (family) R.string.when_hide_family else R.string.when_hide, ready) {
                val today = java.time.LocalDate.now(java.time.ZoneId.of(membership?.optString("timeZoneId", "Europe/Helsinki") ?: "Europe/Helsinki"))
                val hidden = task.nullableString("snoozedUntil")?.let { Instant.parse(it) > Instant.now() } == true
                Text(listOfNotNull(stringResource(if (nextMonday(today) == null) R.string.when_hide_hint_sunday else R.string.when_hide_hint, timeText(MORNING)),
                    if (!family) null else if (taskClaimant(task, membership) != null) stringResource(R.string.when_hide_claimed)
                        else if (claimedSteps) stringResource(R.string.when_hide_claimed_steps) else null,
                    if (task.isNull("due")) null else stringResource(R.string.when_hide_due)).joinToString(" "), Modifier.alpha(if (ready) 1f else .38f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (hidden) OutlinedButton(enabled = ready, modifier = Modifier.testTag("task-unsnooze"),
                    onClick = { if (closing == null) { close(); onAction(SharedTaskAction("ClearSnooze", task.toString())) } }) { Text(stringResource(R.string.when_show_now)) }
                SharedSnoozePresets(task, membership, ready, closing?.choice.orEmpty()) { action, choice -> if (closing == null) { close(choice = choice); onAction(action) } }
            }
            // The choices above wait while a repeat is edited, so its own controls come into view.
            val view = remember { BringIntoViewRequester() }
            LaunchedEffect(repeating) { if (repeating) { withFrameNanos { }; view.bringIntoView() } }
            if (task.isNull("parentId")) Box(Modifier.bringIntoViewRequester(view)) { DetailSection(R.string.when_repeat) { SharedRepeatControls(task, membership, enabled, repeatFailed, { repeating = it }) { displayed, blueprint -> if (closing == null) onRepeat(displayed, blueprint) { close() } } } }
        }
    }
}
