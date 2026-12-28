package fi.bundo.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fi.bundo.R
import fi.bundo.data.*
import org.json.JSONObject

@Composable
internal fun ChecklistProgress(task: JSONObject, tasks: Map<String, JSONObject>) {
    if (!task.optBoolean("isChecklist")) return
    val eligible = SharedChecklistActions.childIds(task).mapNotNull(tasks::get)
        .filter { it.isNull("deletion") && it.optString("lifecycle", "OPEN") != "CANCELLED" }
    val done = eligible.count { it.optString("lifecycle") == "COMPLETED" }
    val description = stringResource(R.string.checklist_progress, done, eligible.size)
    Text("$done/${eligible.size}", Modifier.testTag("checklist-progress").semantics { contentDescription = description },
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Steps are ticked right on the task's page. */
@Composable
internal fun SharedChecklist(task: JSONObject, tasks: Map<String, JSONObject>, membership: JSONObject?, enabled: Boolean,
    onOpen: (String) -> Unit, onAdd: () -> Unit, onAction: (SharedTaskAction) -> Unit, offerSplit: Boolean = true) {
    var confirmation by remember(task.getString("id")) { mutableStateOf<SharedTaskAction?>(null) }
    val checklist = task.optBoolean("isChecklist")
    val aiSplit = task.optJSONObject("cleanup")?.takeIf { it.optString("mode") == "SPLIT" }?.optString("status")
    val canAdd = task.isNull("parentId") && task.isNull("deletion") && (task.optString("lifecycle", "OPEN") == "OPEN" || task.optBoolean("emptyChecklist"))
    if (!checklist && !canAdd) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (checklist) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.checklist_title))
                ChecklistProgress(task, tasks)
            }
            if (task.optBoolean("emptyChecklist")) Text(stringResource(R.string.checklist_empty), style = MaterialTheme.typography.bodyMedium)
            for (child in SharedChecklistActions.childIds(task).mapNotNull(tasks::get).filter { it.isNull("deletion") }) {
                val id = child.getString("id")
                val completed = child.optString("lifecycle", "OPEN") == "COMPLETED"
                val dropped = child.optString("lifecycle", "OPEN") == "CANCELLED"
                val claimant = taskClaimant(child, membership)?.takeIf { !completed && !dropped }
                Row(Modifier.fillMaxWidth().offset(x = (-15).dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    if (dropped) Box(Modifier.size(48.dp).testTag("checklist-dropped-$id"), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_circle_x), stringResource(R.string.visibility_cancelled), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else TaskCheckbox(completed, child.getString("title"), { checked ->
                        val other = child.nullableString("claimantId")?.takeIf { it != membership?.optString("me") }
                        val action = SharedTaskAction(if (checked) "CompleteTask" else "ReopenTask", child.toString(), other)
                        if (checked && other != null) confirmation = action else onAction(action)
                    }, Modifier.testTag("checklist-check-$id"), enabled = enabled && task.isNull("deletion") &&
                        !SharedChecklistActions.snoozed(child, tasks))
                    Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button) { onOpen(id) }.padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.Center) {
                        Text(child.getString("title"), style = MaterialTheme.typography.bodyLarge,
                            color = if (completed || dropped) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            textDecoration = if (completed || dropped) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                        // A step that cannot be ticked says when it can.
                        if (!completed && !dropped && SharedChecklistActions.snoozed(child, emptyMap())) SharedSnoozeUntil(child, membership)
                        else if (!completed) SharedDueSummary(child)
                    }
                    if (claimant != null) memberName(membership, claimant).let { Avatar(it, stringResource(R.string.task_claimed_by, it)) }
                }
            }
        }
        if (aiSplit != null && aiSplit in listOf("PENDING", "RUNNING", "READY", "FAILED")) Text(stringResource(when (aiSplit) {
            "READY" -> R.string.split_review; "FAILED" -> R.string.split_failed; else -> R.string.split_pending
        }), style = MaterialTheme.typography.bodyMedium)
        if (canAdd && (checklist || offerSplit)) AddRow(stringResource(if (checklist) R.string.checklist_add else R.string.task_split), { if (enabled) onAdd() },
            Modifier.testTag("checklist-add"), icon = if (checklist) R.drawable.ic_plus else R.drawable.ic_list_checks)
    }
    confirmation?.let { action -> BunDialog(stringResource(R.string.task_confirm_other, memberName(membership, action.confirmedClaimant)), { confirmation = null }, action = stringResource(R.string.task_done), enabled = enabled,
        actionTag = "checklist-confirm-complete", onAction = { confirmation = null; onAction(action) }) {
        Text(stringResource(R.string.task_confirm_done))
    } }
}

@Composable
internal fun ChecklistEditor(draft: ChecklistDraft, busy: Boolean, failed: Boolean,
    onSaveDraft: suspend (ChecklistDraft) -> Unit, onSave: (ChecklistDraft) -> Unit, onClose: (ChecklistDraft) -> Unit,
    request: JSONObject? = null, canGenerate: Boolean = false, onGenerate: (ChecklistDraft) -> Unit = {},
    onAdopt: () -> Unit = {}, onManual: (ChecklistDraft) -> Unit = {}, onCancel: (ChecklistDraft) -> Unit = {}, onDictate: (ChecklistDraft) -> Unit = {}) {
    val loadedId = draft.details?.let(::JSONObject)?.optString("proposalId")
    val loadedPreview = draft.details?.let(::JSONObject)?.has("rows") == true
    var text by rememberSaveable(draft.taskId, loadedId, loadedPreview) { mutableStateOf(draft.text) }
    var details by rememberSaveable(draft.taskId, loadedId, loadedPreview, draft.details?.let(::JSONObject)?.optString("instructions")) {
        mutableStateOf(draft.details ?: "{}")
    }
    var writeFailed by remember { mutableStateOf(false) }
    fun latest() = draft.copy(text = text, details = details)
    fun change(block: (JSONObject) -> Unit) { details = JSONObject(details).also(block).toString() }
    LaunchedEffect(text, details) {
        try { onSaveDraft(latest()); writeFailed = false }
        catch (error: kotlinx.coroutines.CancellationException) { throw error }
        catch (_: Exception) { writeFailed = true }
    }
    val value = JSONObject(details)
    val rows = value.optJSONArray("rows")
    val instructions = value.optString("instructions")
    val items = SharedSplitPreview.items(latest())
    val valid = SharedSplitPreview.valid(items)
    val splitRequest = request?.takeIf { it.optString("mode") == "SPLIT" }
    val pending = splitRequest?.optString("status") in listOf("PENDING", "RUNNING")
    val density = androidx.compose.ui.platform.LocalDensity.current
    Dialog(onDismissRequest = { if (!busy) onClose(latest()) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides density) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                PageHeader(stringResource(if (rows != null) R.string.split_preview_title else if (canGenerate) R.string.task_split else R.string.checklist_add),
                    { onClose(latest()) }, enabled = !busy)
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(draft.title, style = MaterialTheme.typography.titleMedium)
            value.nullableString("sourceDescription")?.let { Text(it) }
            if (rows == null)
                OutlinedTextField(value = text, onValueChange = { if (it.length <= 16000) text = it }, minLines = 4,
                    enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("checklist-draft"), label = { Text(stringResource(R.string.checklist_items)) })
            else {
                Text(stringResource(R.string.split_review_help))
                for (index in 0 until rows.length()) {
                    val row = rows.getJSONObject(index)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val label = stringResource(R.string.split_select, row.getString("text"))
                        Checkbox(checked = row.optBoolean("selected", true), enabled = !busy,
                            modifier = Modifier.testTag("split-select-$index").semantics { contentDescription = label }, onCheckedChange = { selected ->
                                change { it.getJSONArray("rows").getJSONObject(index).put("selected", selected) }
                            })
                        OutlinedTextField(value = row.getString("text"), onValueChange = { edited ->
                            if (InboxLimits.length(edited) <= InboxLimits.TITLE) change { it.getJSONArray("rows").getJSONObject(index).put("text", edited) }
                        }, enabled = !busy, modifier = Modifier.weight(1f).testTag("split-item-$index"),
                            label = { Text(stringResource(R.string.split_step, index + 1)) })
                    }
                }
                TextButton(enabled = !busy, onClick = { onManual(latest()) }) { Text(stringResource(R.string.split_manual)) }
            }
            if (!valid && (text.isNotBlank() || rows != null)) Text(stringResource(R.string.split_invalid), color = MaterialTheme.colorScheme.error)
            if (failed || writeFailed) Text(stringResource(R.string.checklist_save_failed), color = MaterialTheme.colorScheme.error)
            // Writing the steps is the page's job. A suggestion is help with it, so it stands below.
            if (canGenerate || splitRequest != null) {
                Text(stringResource(R.string.split_online_notice), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = instructions, onValueChange = { if (InboxLimits.length(it) <= 2000) change { value -> value.put("instructions", it) } },
                    enabled = !busy && !pending, minLines = 2, modifier = Modifier.fillMaxWidth().testTag("split-instructions"),
                    label = { Text(stringResource(R.string.split_instructions)) })
                val dictate: @Composable (Modifier) -> Unit = { buttonModifier ->
                    OutlinedButton(enabled = !busy && !pending, onClick = { onDictate(latest()) }, modifier = buttonModifier.testTag("split-dictate")) {
                        Text(stringResource(R.string.split_dictate), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                if (canGenerate || pending) ActionPair(Modifier.testTag("split-actions"), secondary = dictate, primary = { buttonModifier ->
                    if (pending) OutlinedButton(enabled = !busy, onClick = { onCancel(latest()) }, modifier = buttonModifier.testTag("split-cancel")) {
                        Text(stringResource(R.string.split_cancel), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    } else FilledTonalButton(enabled = !busy, onClick = { onGenerate(latest()) }, modifier = buttonModifier.testTag("split-generate")) {
                        Text(stringResource(if (splitRequest?.optString("status") == "FAILED") R.string.retry else R.string.split_generate),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }) else dictate(Modifier.heightIn(min = 48.dp))
                if (pending) {
                    Text(stringResource(R.string.split_pending))
                }
                if (splitRequest?.optString("status") == "FAILED") Text(stringResource(R.string.split_failed), color = MaterialTheme.colorScheme.error)
                if (splitRequest?.optString("status") == "READY" && splitRequest.optString("id") != value.optString("proposalId"))
                    FilledTonalButton(enabled = !busy, onClick = onAdopt, modifier = Modifier.testTag("split-review")) { Text(stringResource(R.string.split_review)) }
            }
                }
                HorizontalDivider()
                Button(enabled = valid && !busy, modifier = Modifier.padding(16.dp).fillMaxWidth().heightIn(min = 44.dp).testTag("checklist-save"),
                    onClick = { onSave(latest()) }) { Text(stringResource(R.string.save)) }
            }
            }
        }
        }
    }
}
