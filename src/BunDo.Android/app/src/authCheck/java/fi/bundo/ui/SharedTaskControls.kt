package fi.bundo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.nullableString
import fi.bundo.reminders.DECISION_MOVES
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject

internal data class SharedTaskAction(val kind: String, val displayed: String,
    val confirmedClaimant: String? = null, val after: String? = null, val before: String? = null, val until: String? = null,
    val expectedOrder: List<String>? = null)

internal fun taskActionLabel(kind: String) = when (kind) {
    "ConfigureRepeat" -> R.string.repeat_save
    "StopRepeat" -> R.string.repeat_stop
    "RequestCleanup" -> R.string.cleanup_request
    "RequestSplit" -> R.string.split_generate
    "CancelCleanup" -> R.string.cleanup_cancel
    "ApplyCleanup" -> R.string.cleanup_apply
    "ClaimTask" -> R.string.task_claim
    "UnclaimTask" -> R.string.task_unclaim
    "CompleteTask" -> R.string.task_complete
    "ReopenTask" -> R.string.task_reopen
    "CancelTask" -> R.string.task_cancel
    "DeleteTask" -> R.string.task_delete
    "RestoreTask" -> R.string.task_restore
    "SplitTask", "AddChildren" -> R.string.checklist_add
    "SetSnooze", "ClearSnooze" -> R.string.task_snooze
    else -> R.string.task_move
}

private fun member(membership: JSONObject?, id: String?): JSONObject? {
    val members = membership?.optJSONArray("members") ?: return null
    return (0 until members.length()).map(members::getJSONObject).find { it.getString("id") == id }
}

internal fun taskClaimant(task: JSONObject, membership: JSONObject?): String? =
    task.nullableString("claimantId")?.takeIf { member(membership, it)?.optBoolean("active") == true }

@Composable
internal fun memberName(membership: JSONObject?, id: String?): String {
    val person = member(membership, id)
    return if (person == null || !person.optBoolean("active")) stringResource(R.string.task_former_member)
        else person.optString("displayName").ifBlank { stringResource(R.string.task_household_member) }
}

/** Who finished or dropped a task, and when. */
@Composable
internal fun SharedClosedSummary(task: JSONObject, membership: JSONObject?, short: Boolean = false) {
    // The list of deleted tasks has said it once for all of them.
    if (!task.isNull("deletion")) { if (!short) Badge(stringResource(R.string.task_deleted)); return }
    val lifecycle = task.optString("lifecycle", "OPEN")
    if (lifecycle == "OPEN") return
    val actor = memberName(membership, task.nullableString("lifecycleActorId"))
    val instant = task.nullableString("lifecycleAt")?.let { runCatching { Instant.parse(it) }.getOrNull() }
    val time = instant?.let { if (short) dateText(it.atZone(ZoneId.systemDefault()).toLocalDate(), LocalDate.now()) else momentText(it) }
    if (short) Text(time ?: actor, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    else Text(listOfNotNull(stringResource(if (lifecycle == "COMPLETED") R.string.task_completed_by else R.string.task_cancelled_by, actor), time)
        .joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The facts under a title: when, how often it has slipped and who has it. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SharedTaskSummary(task: JSONObject, membership: JSONObject?, moves: Int = 0) {
    if (!task.isNull("deletion") || task.optString("lifecycle", "OPEN") != "OPEN") { SharedClosedSummary(task, membership); return }
    val claimant = taskClaimant(task, membership)
    val repeat = task.optJSONObject("repeat")?.takeIf { it.optBoolean("active") }?.optJSONObject("rule")
    if (task.isNull("due") && !task.optBoolean("urgent") && claimant == null && repeat == null && moves < 2) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SharedDueSummary(task)
        if (repeat != null) Badge(repeatLabel(repeat), icon = R.drawable.ic_repeat)
        if (moves > 1) Badge(pluralStringResource(R.plurals.task_moved, moves, moves), Modifier.testTag("task-moved"), Tone.WARN)
        if (claimant != null) memberName(membership, claimant).let { name ->
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Avatar(name, stringResource(R.string.task_claimed_by, name))
                Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun SharedTaskControls(task: JSONObject, ordered: List<JSONObject>, membership: JSONObject?,
    enabled: Boolean, failed: Boolean, onAction: (SharedTaskAction) -> Unit, section: TaskDetailSection,
    moves: Int = 0, onWhen: () -> Unit = {}, onSplit: () -> Unit = {}, onOpen: (String) -> Unit = {}) {
    val id = task.getString("id")
    val open = task.optString("lifecycle", "OPEN") == "OPEN"
    val deleted = !task.isNull("deletion")
    val me = membership?.optString("me")
    val claimant = taskClaimant(task, membership)
    var confirmation by remember(id) { mutableStateOf<SharedTaskAction?>(null) }
    var deleting by remember(id) { mutableStateOf(false) }
    val tasks = ordered.associateBy { it.getString("id") }
    val parentId = task.nullableString("parentId")
    val isChecklist = task.optBoolean("isChecklist")
    val snoozed = fi.bundo.data.SharedChecklistActions.snoozed(task, tasks)
    val canAct = enabled && me != null
    fun act(kind: String) = onAction(SharedTaskAction(kind, task.toString()))
    // Restoring a task brings it back, but not the repeat that ended with it. An older finished task leaves the repeat alone.
    val repeat = task.optJSONObject("repeat")?.takeIf { it.optBoolean("active") }?.optString("id")
    val stopsRepeat = repeat != null && (open || ordered.none { it.getString("id") != id && it.isNull("deletion") &&
        it.optString("lifecycle", "OPEN") == "OPEN" && it.optJSONObject("repeat")?.optString("id") == repeat })
    when (section) {
        TaskDetailSection.STATUS -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (parentId != null) tasks[parentId]?.let { parent ->
                AddRow(parent.getString("title"), { onOpen(parentId) }, Modifier.testTag("checklist-parent"), icon = R.drawable.ic_list_checks)
            }
            SharedTaskSummary(task, membership, moves)
            if (failed) Text(stringResource(R.string.task_changed_retry), color = MaterialTheme.colorScheme.error)
            if (!deleted && snoozed) SharedSnoozeUntil(task, membership)
            if (!deleted && open && !isChecklist && claimant == null && !snoozed && (membership?.optJSONArray("members")?.length() ?: 0) > 1)
                OutlinedButton(enabled = canAct, modifier = Modifier.testTag("task-claim"), onClick = { act("ClaimTask") }) {
                    Text(stringResource(R.string.task_claim))
                }
            if (!deleted && open && moves >= DECISION_MOVES) MovedOften(canAct, onSplit.takeIf { parentId == null && !isChecklist }) { act("CancelTask") }
            SharedCleanupControls(task, canAct, onAction)
        }
        TaskDetailSection.FOOTER -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val button = Modifier.weight(1f).heightIn(min = 44.dp)
            if (deleted) {
                val purging = task.getJSONObject("deletion").optBoolean("purging")
                if (purging) Text(stringResource(R.string.task_purging))
                else OutlinedButton(enabled = canAct && (parentId == null || tasks[parentId]?.isNull("deletion") == true),
                    modifier = button.testTag("task-restore"), onClick = { act("RestoreTask") }) { Text(stringResource(R.string.task_restore)) }
            } else if (open) {
                OutlinedButton(enabled = canAct, modifier = button.testTag("task-when"), onClick = onWhen) { Text(stringResource(R.string.task_move_when)) }
                if (!isChecklist) Button(enabled = canAct && !snoozed, modifier = button.testTag("task-complete"), onClick = {
                    val action = SharedTaskAction("CompleteTask", task.toString(), claimant?.takeIf { it != me })
                    if (claimant != null && claimant != me) confirmation = action else onAction(action)
                }) { Text(stringResource(R.string.task_done)) }
            } else if (!isChecklist || !task.isNull("cancellationGroupId")) OutlinedButton(enabled = canAct, modifier = button.testTag("task-reopen"),
                onClick = { act("ReopenTask") }) { Text(stringResource(R.string.task_reopen)) }
        }
        TaskDetailSection.MENU -> if (!deleted) {
            val siblings = if (parentId != null) tasks[parentId]?.let(fi.bundo.data.SharedChecklistActions::childIds).orEmpty().mapNotNull(tasks::get) else ordered
            val active = siblings.filter { it.nullableString("parentId") == parentId && it.isNull("deletion") &&
                (parentId != null || it.optString("lifecycle", "OPEN") == "OPEN") }.map { it.getString("id") }
            val index = active.indexOf(id)
            if (open) {
                if (!isChecklist && claimant != null && (claimant == me || membership?.optString("ownerId") == me))
                    MenuAction(R.string.task_unclaim, R.drawable.ic_users, "task-unclaim", canAct) { act("UnclaimTask") }
                MenuAction(R.string.task_earlier, R.drawable.ic_arrow_up, "task-earlier", canAct && index > 0) {
                    onAction(SharedTaskAction("MoveTask", task.toString(), after = active.getOrNull(index - 2), before = active[index - 1]))
                }
                MenuAction(R.string.task_later, R.drawable.ic_arrow_down, "task-later", canAct && index >= 0 && index < active.lastIndex) {
                    onAction(SharedTaskAction("MoveTask", task.toString(), after = active[index + 1], before = active.getOrNull(index + 2)))
                }
                val cleanup = task.optJSONObject("cleanup")
                if (cleanup?.optString("status") !in listOf("PENDING", "RUNNING") &&
                    (cleanup?.optString("mode") != "SPLIT" || cleanup.optString("status") in listOf("APPLIED", "SUPERSEDED")))
                    MenuAction(R.string.cleanup_request, R.drawable.ic_sparkles, "cleanup-request", canAct) { act("RequestCleanup") }
            }
        }
        TaskDetailSection.MENU_END -> if (!deleted) {
            MenuDivider()
            // After several moves the page itself offers this.
            if (open && moves < DECISION_MOVES) MenuAction(R.string.task_cancel, R.drawable.ic_circle_x, "task-cancel", canAct) { act("CancelTask") }
            MenuAction(R.string.task_delete, R.drawable.ic_trash_2, "task-delete", canAct, danger = true) { if (stopsRepeat) deleting = true else act("DeleteTask") }
        }
        else -> Unit
    }
    if (deleting) BunDialog(stringResource(R.string.task_delete), { deleting = false }, action = stringResource(R.string.delete), enabled = canAct, danger = true,
        actionTag = "task-confirm-delete", onAction = { deleting = false; act("DeleteTask") }) { Text(stringResource(R.string.task_delete_repeat_warning)) }
    confirmation?.let { action ->
        BunDialog(stringResource(R.string.task_confirm_other, memberName(membership, action.confirmedClaimant)), { confirmation = null }, action = stringResource(R.string.task_done), enabled = canAct,
            actionTag = "task-confirm-complete", onAction = { confirmation = null; onAction(action) }) {
            Text(stringResource(R.string.task_confirm_done))
        }
    }
}

/** Another delay is the easy answer, so after several of them the task asks what is really going on. */
@Composable
private fun MovedOften(enabled: Boolean, onSplit: (() -> Unit)?, onDrop: () -> Unit) {
    BunCard(Modifier.fillMaxWidth().testTag("task-decide")) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.decide_title), style = MaterialTheme.typography.titleMedium)
            ChoiceRow {
                if (onSplit != null) OutlinedButton(onClick = onSplit, enabled = enabled) { Text(stringResource(R.string.task_split)) }
                OutlinedButton(onClick = onDrop, enabled = enabled, modifier = Modifier.testTag("decide-drop")) { Text(stringResource(R.string.task_cancel)) }
            }
        }
    }
}

/** What has happened to a task, newest first, from the household's shared activity and the task itself. */
@Composable
internal fun SharedTaskHistory(task: JSONObject, membership: JSONObject?, progress: String?) {
    val id = task.getString("id")
    val events = remember(progress, id) {
        progress?.let { JSONObject(it).getJSONArray("activity") }?.let { all -> (0 until all.length()).map(all::getJSONObject) }.orEmpty()
            .filter { it.optString("taskId") == id && it.optString("action") != "CreateTask" }.take(6)
    }
    if (events.isEmpty() && task.isNull("creation") && task.isNull("lastChange")) return
    DetailSection(R.string.task_history) {
        Column(Modifier.testTag("task-history"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            events.forEach { event ->
                val actor = event.nullableString("actorId")?.let { memberName(membership, it) } ?: stringResource(R.string.app_name)
                val at = momentText(Instant.parse(event.getString("acceptedAt")))
                Text(stringResource(activityLabel(event.getString("action")), actor) + " · " + at, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SharedTaskAttribution(task, membership, showChange = events.isEmpty() || task.optJSONObject("lastChange")?.optString("source") == "LOCAL")
        }
    }
}
