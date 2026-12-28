package fi.bundo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import fi.bundo.R
import fi.bundo.data.*
import java.time.Instant
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

@Composable
internal fun SharedAdventureScreen(snapshot: AdventureSnapshot?, busy: Boolean, failed: Boolean, allowed: Boolean,
    tasks: Map<String, JSONObject>, onAction: (JSONObject) -> Unit, onOpen: (String) -> Unit, onBack: () -> Unit,
    onAcknowledge: suspend (String) -> Boolean = { false }, onCreate: (() -> Unit)? = null, onQueue: (() -> Unit)? = null,
    refreshing: Boolean = false, refreshFailed: Boolean = false, onRefresh: () -> Unit = { onAction(JSONObject().put("action", "visit").put("force", true)) }) {
    BackHandler(onBack = onBack)
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); now = Instant.now() } }
    var preview by remember(snapshot?.batchId) { mutableStateOf<AdventureChoice?>(null) }
    var edit by remember(snapshot?.active?.id, snapshot?.active?.version) { mutableStateOf(false) }
    var leave by remember(snapshot?.active?.id, snapshot?.active?.version) { mutableStateOf(false) }
    var finish by remember(snapshot?.active?.id, snapshot?.active?.version) { mutableStateOf(false) }
    val active = snapshot?.active
    val status = snapshot?.batchStatus(now)
    fun action(name: String) = JSONObject().put("action", name).put("adventureId", active!!.id).put("version", active.version)
    val refreshLabel = stringResource(R.string.refresh_adventures)
    RefreshPage(refreshLabel, refreshing, allowed && !busy, onRefresh, Modifier.testTag("adventure-page")) {
    Column(Modifier.fillMaxSize().widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp).testTag("adventure-screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        RefreshHeading(stringResource(R.string.adventure_title), refreshLabel, allowed && !busy && !refreshing, onRefresh, onBack)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("adventure-busy"))
        // An open dialog shows its own failure beside the button that failed.
        val covered = preview != null && active == null || edit
        val broken = (failed || refreshFailed) && !covered
        if (broken) ConnectionNote(stringResource(if (failed) R.string.adventure_failed else R.string.journey_failed), Modifier.testTag("adventure-error"))
        if (broken || status == "FAILED" || status == "EXPIRED") OutlinedButton(onClick = {
            if (status == "FAILED") onAction(JSONObject().put("action", "retry").put("batchId", snapshot?.batchId)) else onRefresh()
        }, enabled = allowed && !busy && !refreshing, modifier = Modifier.testTag("adventure-retry")) {
            Text(stringResource(R.string.adventure_retry))
        }
        if (!allowed) Text(stringResource(R.string.adventure_unavailable))
        if (active != null) {
            AdventureArtwork(active.artwork, active)
            Text(active.draft.title, style = MaterialTheme.typography.titleLarge)
            if (active.draft.flavor.isNotEmpty()) Text(active.draft.flavor)
            Text(pluralStringResource(R.plurals.adventure_progress, snapshot.total, snapshot.completed, snapshot.total), modifier = Modifier.testTag("adventure-progress"))
            LinearProgressIndicator(progress = { if (snapshot.total == 0) 0f else snapshot.completed.toFloat() / snapshot.total },
                modifier = Modifier.fillMaxWidth(), gapSize = 0.dp, drawStopIndicator = {})
            if (snapshot.complete) {
                AdventureBow(active.id, onAcknowledge)
                Text(stringResource(R.string.adventure_complete), style = MaterialTheme.typography.titleMedium)
            }
            AdventurePhases(active.draft, snapshot.tasks, tasks, onOpen)
            ActionPair(secondary = { modifier ->
                OutlinedButton(onClick = { edit = true }, enabled = allowed && !busy, modifier = modifier.testTag("adventure-edit")) { Text(stringResource(R.string.adventure_edit)) }
            }) { modifier ->
                if (snapshot.complete) Button(onClick = { onAction(action("dismiss")) }, enabled = allowed && !busy,
                    modifier = modifier.testTag("adventure-dismiss")) { Text(stringResource(R.string.adventure_dismiss)) }
                else Button(onClick = { finish = true }, enabled = allowed && !busy, modifier = modifier.testTag("adventure-finish")) { Text(stringResource(R.string.adventure_finish)) }
            }
            TextButton(onClick = { leave = true }, enabled = allowed && !busy, modifier = Modifier.fillMaxWidth().testTag("adventure-leave")) { Text(stringResource(R.string.adventure_leave)) }
        } else if (snapshot?.creation != null) {
            Text(stringResource(R.string.guided_pending))
        } else {
            if (status == "EMPTY" && !busy && !broken) {
                AdventureArtwork("dojo-garden")
                Text(stringResource(R.string.adventure_empty_heading), style = MaterialTheme.typography.titleLarge)
            }
            if (status == "READY") Text(stringResource(R.string.adventure_intro))
            if (status == "READY") for (choice in snapshot!!.proposals) {
                BunCard(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { preview = choice }.testTag("adventure-proposal-${choice.id}")) {
                    AdventureArtwork(choice.artwork, choice)
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(choice.draft.title, style = MaterialTheme.typography.titleMedium)
                        if (choice.draft.flavor.isNotEmpty()) Text(choice.draft.flavor)
                        Text(pluralStringResource(R.plurals.adventure_task_count, choice.draft.phases.size, choice.draft.phases.size))
                        Text(stringResource(R.string.adventure_preview), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            } else if (!busy && !(snapshot == null && (refreshing || broken))) Text(stringResource(when (status) {
                "EMPTY" -> R.string.adventure_empty; "RUNNING" -> R.string.adventure_generating
                "FAILED" -> R.string.adventure_generation_failed; "EXPIRED" -> R.string.adventure_expired
                else -> R.string.adventure_unavailable
            }), modifier = Modifier.testTag("adventure-status"))
        }
        if (active == null && onCreate != null) Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().testTag("adventure-create")) {
            Text(stringResource(if (snapshot?.creation != null) R.string.guided_resume else R.string.guided_title))
        }
        if (active == null && status == "EMPTY" && snapshot?.creation == null && onQueue != null) OutlinedButton(
            onClick = onQueue, modifier = Modifier.fillMaxWidth().testTag("adventure-add-tasks")) { Text(stringResource(R.string.adventure_add_tasks)) }
        HelpDisclosure(stringResource(R.string.adventure_how)) {
            Text(stringResource(R.string.adventure_how_body))
        }
    }
    }
    if (preview != null && active == null) BunDialog(preview!!.draft.title, { preview = null }, action = stringResource(if (failed) R.string.adventure_retry else R.string.adventure_accept),
        onAction = { onAction(JSONObject().put("action", "accept").put("batchId", snapshot!!.batchId).put("proposalId", preview!!.id)) },
        enabled = allowed && !busy && status == "READY", actionTag = "adventure-accept", closeTag = "adventure-preview-close", status = adventureRequestStatus(busy, failed)) {
        AdventurePhases(preview!!.draft, tasks, tasks, onOpen, preview = true)
        Text(stringResource(R.string.adventure_accept_hint), Modifier.testTag("adventure-preview"))
        if (status != "READY") Text(stringResource(R.string.adventure_expired))
    }
    if (edit && active != null) AdventureEditor(active, tasks, !busy && allowed, busy, failed, { edit = false }) { draft ->
        onAction(action("edit").put("draft", draft.json()))
    }
    if (finish && active != null) BunDialog(stringResource(R.string.adventure_finish), { finish = false }, action = stringResource(R.string.adventure_finish), enabled = !busy && allowed,
        actionTag = "adventure-confirm-finish", onAction = { onAction(action("finish").put("confirmed", true)); finish = false }) { Text(stringResource(R.string.adventure_finish_confirm)) }
    if (leave && active != null) BunDialog(stringResource(R.string.adventure_leave), { leave = false }, action = stringResource(R.string.adventure_leave), enabled = !busy && allowed,
        danger = true, actionTag = "adventure-confirm-leave", onAction = { onAction(action("leave").put("confirmed", true)); leave = false }) { Text(stringResource(R.string.adventure_leave_confirm)) }
}

internal val LocalAdventureArtwork = staticCompositionLocalOf<(suspend (AdventureChoice, Boolean) -> ArtworkResult)?> { null }

@Composable
internal fun AdventureArtwork(artwork: String, choice: AdventureChoice? = null) {
    val loader = LocalAdventureArtwork.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var result by remember(choice?.id, loader) { mutableStateOf<ArtworkResult?>(null) }
    var retry by remember(choice?.id, loader) { mutableIntStateOf(0) }
    var retried by remember(choice?.id, loader) { mutableIntStateOf(0) }
    LaunchedEffect(choice?.id, artwork, retry, loader) {
        if (choice != null && loader != null) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                val requestedRetry = retry > retried; retried = retry
                result = try { loader(choice, requestedRetry) } catch (e: CancellationException) { throw e }
                catch (_: Exception) { ArtworkResult("FAILED", result?.image) }
                if (result?.status in listOf("PENDING", "RUNNING")) kotlinx.coroutines.delay(15_000)
            } while (result?.status in listOf("PENDING", "RUNNING"))
        }
    }
    val modifier = Modifier.fillMaxWidth().height(144.dp).testTag("adventure-art-$artwork")
    val image = result?.image
    if (image != null) Image(image.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = modifier)
    else Image(painterResource(R.drawable.dojo_garden), null, contentScale = ContentScale.Crop, modifier = modifier)
    if (result?.status == "FAILED") TextButton(onClick = { retry++ }) { Text(stringResource(R.string.artwork_retry)) }
}

@Composable
private fun AdventurePhases(draft: AdventureDraft, projected: Map<String, JSONObject>, editable: Map<String, JSONObject>, onOpen: (String) -> Unit, preview: Boolean = false) {
    for (phase in draft.phases) {
        val task = projected[phase.rootId]
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(phase.name, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.adventure_estimate, phase.stars, phase.minutes), style = MaterialTheme.typography.bodySmall)
            if (!AdventureSnapshot.available(task)) Text(stringResource(if (preview) R.string.adventure_preview_unavailable else R.string.adventure_source_unavailable), modifier = Modifier.testTag("adventure-unavailable-${phase.rootId}"))
            else {
                if (AdventureSnapshot.available(editable[phase.rootId])) SettingsNavigationRow(task!!.getString("title"), { onOpen(phase.rootId) },
                    Modifier.testTag("adventure-task-${phase.rootId}"))
                else {
                    Text(task!!.getString("title"), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.adventure_task_sync), style = MaterialTheme.typography.bodySmall)
                }
                if (task!!.optString("lifecycle") == "COMPLETED") Text(stringResource(R.string.adventure_task_done), style = MaterialTheme.typography.bodySmall)
                val children = task.optJSONArray("childOrder")
                if (children != null) for (i in 0 until children.length()) projected[children.getString(i)]?.takeIf { it.isNull("deletion") }?.let { child ->
                    Row { Checkbox(child.optString("lifecycle") == "COMPLETED", onCheckedChange = null)
                        Text(child.getString("title"), Modifier.padding(start = 8.dp)) }
                }
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun AdventureEditor(active: AdventureChoice, tasks: Map<String, JSONObject>, allowed: Boolean, busy: Boolean, failed: Boolean, onBack: () -> Unit, onSave: (AdventureDraft) -> Unit) {
    var draft by remember(active.id, active.version) { mutableStateOf(active.draft) }
    var replacement by remember { mutableStateOf<Int?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val valid = runCatching { AdventureDraft.read(draft.json(), true) }.isSuccess
    // Choosing another task takes the editor's place, so two dialogs never lie on each other.
    replacement?.let { index -> BunDialog(stringResource(R.string.adventure_replace), { replacement = null }, close = R.string.voice_cancel) {
        val candidates = tasks.values.filter { AdventureSnapshot.available(it) && draft.phases.none { p -> p.rootId == it.getString("id") } }
        if (candidates.isEmpty()) Text(stringResource(R.string.adventure_no_replacements))
        Column { candidates.forEach { task -> SettingsNavigationRow(task.getString("title"), {
            draft = draft.copy(phases = draft.phases.toMutableList().apply { set(index, get(index).copy(rootId = task.getString("id"))) }); replacement = null
        }, arrow = false) } }
    } }
    if (replacement == null) BunDialog(stringResource(R.string.adventure_edit), onBack, enabled = allowed && valid, actionTag = "adventure-save",
        action = stringResource(if (failed) R.string.adventure_retry else R.string.adventure_save), onAction = { focus.clearFocus(); keyboard?.hide(); onSave(draft) }, status = adventureRequestStatus(busy, failed)) {
        Text(stringResource(R.string.adventure_estimate_hint), Modifier.testTag("adventure-editor"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        draft.phases.forEachIndexed { index, phase ->
            fun update(value: AdventurePhase) { draft = draft.copy(phases = draft.phases.toMutableList().apply { set(index, value) }) }
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            OutlinedTextField(phase.name, { update(phase.copy(name = it)) }, label = { Text(stringResource(R.string.adventure_phase_name)) },
                modifier = Modifier.fillMaxWidth().testTag("adventure-phase-name-$index"))
            Column {
                SectionLabel(stringResource(R.string.guided_difficulty))
                ChoiceRow(Modifier.selectableGroup()) { (1..3).forEach { stars ->
                    Choice(stars.toString(), { update(phase.copy(stars = stars)) }, Modifier.testTag("adventure-stars-$index-$stars"), phase.stars == stars) } }
            }
            OutlinedTextField(phase.minutes.takeIf { it > 0 }?.toString().orEmpty(), { update(phase.copy(minutes = it.toIntOrNull() ?: 0)) },
                label = { Text(stringResource(R.string.adventure_minutes)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Text(tasks[phase.rootId]?.getString("title") ?: stringResource(R.string.adventure_source_unavailable))
            ActionPair(secondary = { modifier ->
                OutlinedButton(onClick = { draft = draft.copy(phases = draft.phases.filterIndexed { i, _ -> i != index }) }, modifier = modifier.testTag("adventure-remove-$index")) { Text(stringResource(R.string.adventure_remove)) }
            }) { modifier -> OutlinedButton(onClick = { replacement = index }, modifier = modifier.testTag("adventure-replace-$index")) { Text(stringResource(R.string.adventure_replace)) } }
        }
        if (!valid) Text(stringResource(R.string.adventure_edit_invalid), color = MaterialTheme.colorScheme.error)
        if (draft.phases.isEmpty()) Text(stringResource(R.string.adventure_no_roots))
    }
}

@Composable
private fun AdventureBow(id: String, acknowledge: suspend (String) -> Boolean) {
    val motion = LocalHouseholdMotion.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val angle = remember(id) { Animatable(0f) }
    LaunchedEffect(id, motion.enabled) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            angle.snapTo(0f)
            if (acknowledge(id) && motion.enabled) { angle.animateTo(12f, tween(180)); angle.animateTo(0f, tween(180)) }
        }
    }
    Icon(painterResource(R.drawable.bun_do), null, tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(40.dp).graphicsLayer { rotationZ = angle.value })
}

private fun adventureRequestStatus(busy: Boolean, failed: Boolean): (@Composable () -> Unit)? = if (!busy && !failed) null else ({
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("adventure-dialog-busy"))
    else ConnectionNote(stringResource(R.string.adventure_failed), Modifier.testTag("adventure-dialog-error"))
})

@Composable
internal fun AdventureVisitRefresh(scope: String, pending: Boolean, onVisit: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val visit by rememberUpdatedState(onVisit)
    LaunchedEffect(owner, scope, pending) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                visit()
                kotlinx.coroutines.delay(if (pending) 5_000L else 30_000L)
            }
        }
    }
}
