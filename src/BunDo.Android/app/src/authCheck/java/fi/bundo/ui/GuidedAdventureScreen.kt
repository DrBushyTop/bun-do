package fi.bundo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.*
import fi.bundo.speech.VoiceController
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GuidedAdventureScreen(creation: GuidedCreation?, remote: JSONObject?, busy: Boolean, failed: Boolean,
    tasks: Map<String, JSONObject>, canStart: Boolean, onPlan: (String, Int?) -> Unit, onApprove: (GuidedDraft) -> Unit,
    onResume: () -> Unit, onDiscard: () -> Unit, onCancel: () -> Unit, onBack: () -> Unit,
    voice: VoiceController? = null, voiceTarget: VoiceTarget? = null,
    ideas: List<String> = emptyList(), onIdeas: (() -> Unit)? = null) {
    BackHandler(onBack = onBack)
    var outcome by rememberSaveable { mutableStateOf("") }
    var minutes by rememberSaveable { mutableStateOf("") }
    var draft by remember(creation?.id) { mutableStateOf(creation?.draft) }
    var confirmCancel by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var recording by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize().widthIn(max = 640.dp)) {
    PageHeader(stringResource(R.string.guided_title), onBack, label = R.string.guided_back)
    Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 16.dp, vertical = 8.dp)
        .testTag("adventure-creator"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed) ConnectionNote(stringResource(R.string.guided_error), Modifier.testTag("guided-error"))
        if (creation?.stage == "ENDED") {
            Text(stringResource(R.string.guided_ended), modifier = Modifier.testTag("guided-ended"))
            Button(onClick = onDiscard) { Text(stringResource(R.string.guided_acknowledge)) }
        } else if (creation?.stage in listOf("APPROVED", "QUEUED") || remote != null) {
            AdventureArtwork("dojo-garden")
            Text(stringResource(R.string.guided_pending))
            if (creation?.stage in listOf("APPROVED", "QUEUED")) Button(onClick = onResume, enabled = !busy,
                modifier = Modifier.testTag("guided-resume")) { Text(stringResource(R.string.continue_action)) }
            else Text(stringResource(R.string.guided_other_device))
            if (remote != null) TextButton(onClick = { confirmCancel = true }, enabled = !busy, danger = true) { Text(stringResource(R.string.guided_cancel)) }
        } else if (draft != null) {
            Text(stringResource(R.string.guided_review_hint))
            OutlinedTextField(draft!!.title, { draft = draft!!.copy(title = it) }, label = { Text(stringResource(R.string.guided_name)) },
                modifier = Modifier.fillMaxWidth().testTag("guided-name"))
            draft!!.phases.forEachIndexed { index, phase ->
                fun update(p: GuidedPhase) { draft = draft!!.copy(phases = draft!!.phases.toMutableList().apply { set(index, p) }) }
                SectionLabel(stringResource(if (phase.rootId == null) R.string.guided_new_task else R.string.guided_existing_task))
                if (phase.rootId == null) OutlinedTextField(phase.taskTitle.orEmpty(), { update(phase.copy(taskTitle = it)) },
                    label = { Text(stringResource(R.string.guided_task)) }, modifier = Modifier.fillMaxWidth().testTag("guided-task-$index"))
                else Text(tasks[phase.rootId]?.optString("title") ?: stringResource(R.string.adventure_source_unavailable))
                OutlinedTextField(phase.name, { update(phase.copy(name = it)) }, label = { Text(stringResource(R.string.adventure_phase_name)) }, modifier = Modifier.fillMaxWidth())
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(stringResource(R.string.guided_difficulty))
                    ChoiceRow(Modifier.selectableGroup()) { (1..3).forEach { stars ->
                        val label = stringResource(R.string.guided_stars, stars)
                        Choice(stars.toString(), { update(phase.copy(stars = stars)) }, Modifier.semantics { contentDescription = label }, phase.stars == stars) } }
                }
                OutlinedTextField(phase.minutes.takeIf { it > 0 }?.toString().orEmpty(), { update(phase.copy(minutes = it.toIntOrNull() ?: 0)) },
                    label = { Text(stringResource(R.string.adventure_minutes)) }, keyboardOptions = NumberKeys, modifier = Modifier.fillMaxWidth(), singleLine = true)
                TextButton(onClick = {
                    keyboard?.hide(); focus.clearFocus(force = true)
                    draft = draft!!.copy(phases = draft!!.phases.filterIndexed { i, _ -> i != index })
                },
                    modifier = Modifier.offset(x = (-10).dp).testTag("guided-remove-$index")) { Text(stringResource(R.string.guided_remove)) }
                HorizontalDivider()
            }
            Text(stringResource(R.string.adventure_estimate_hint), style = MaterialTheme.typography.bodySmall)
            val valid = runCatching { GuidedDraft.read(draft!!.json()) }.isSuccess
            if (!valid) Text(stringResource(R.string.guided_invalid), color = MaterialTheme.colorScheme.error)
            Button(onClick = { focus.clearFocus(); keyboard?.hide(); onApprove(draft!!) }, enabled = !busy && canStart && valid,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("guided-approve")) { Text(stringResource(R.string.guided_approve)) }
            TextButton(onClick = { confirmDiscard = true }, modifier = Modifier.fillMaxWidth().testTag("guided-discard"), enabled = !busy, danger = true) { Text(stringResource(R.string.guided_discard)) }
        } else {
            val invalidOutcome = outcome.isNotEmpty() && (outcome.isBlank() || outcome.length > 1000 || outcome.any(Char::isISOControl))
            val invalidTime = minutes.isNotEmpty() && minutes.toIntOrNull() !in 1..1440
            OutlinedTextField(outcome, { outcome = it }, label = { Text(stringResource(R.string.guided_outcome)) },
                modifier = Modifier.fillMaxWidth().testTag("guided-outcome"), isError = invalidOutcome,
                supportingText = { if (invalidOutcome) Text(stringResource(R.string.guided_outcome_invalid), Modifier.testTag("guided-outcome-error")) })
            if (voice != null) OutlinedButton(onClick = {
                focus.clearFocus(); keyboard?.hide()
                voice.closeReview(); voice.acknowledgeSaved(); recording = true
            }, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("guided-record")) {
                Text(stringResource(R.string.guided_record))
            }
            if (onIdeas != null) {
                FilledTonalButton(onClick = onIdeas, enabled = !busy && canStart, modifier = Modifier.testTag("guided-ideas")) {
                    Text(stringResource(if (ideas.isEmpty()) R.string.guided_ideas else R.string.guided_ideas_refresh))
                }
                Text(stringResource(R.string.guided_ideas_hint), style = MaterialTheme.typography.bodySmall)
                Column(Modifier.selectableGroup()) { ideas.forEachIndexed { index, idea ->
                    SettingChoiceRow(idea, outcome == idea, { outcome = idea }, Modifier.testTag("guided-idea-$index"), enabled = !busy)
                } }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel(stringResource(R.string.guided_time))
                ChoiceRow(Modifier.selectableGroup()) {
                    for (preset in listOf("15", "30", "60", "")) Choice(
                        if (preset.isEmpty()) stringResource(R.string.guided_no_limit) else stringResource(R.string.guided_minutes_preset, preset),
                        { minutes = preset }, Modifier.testTag("guided-time-$preset"), minutes == preset)
                }
            }
            OutlinedTextField(minutes, { minutes = it }, label = { Text(stringResource(R.string.guided_custom_minutes)) }, keyboardOptions = NumberKeys, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("guided-time"), isError = invalidTime,
                supportingText = { if (invalidTime) Text(stringResource(R.string.guided_time_invalid), Modifier.testTag("guided-time-error")) })
            Text(stringResource(R.string.guided_preview_hint), style = MaterialTheme.typography.bodySmall)
            Button(onClick = { focus.clearFocus(); keyboard?.hide(); onPlan(outcome.trim(), minutes.toIntOrNull()) },
                enabled = !busy && canStart && outcome.isNotBlank() && outcome.length <= 1000 && outcome.none(Char::isISOControl) &&
                    (minutes.isEmpty() || minutes.toIntOrNull() in 1..1440), modifier = Modifier.fillMaxWidth().testTag("guided-plan")) {
                Text(stringResource(R.string.guided_plan))
            }
        }
    }
    }
    if (recording && voice != null) VoiceSheet(voice,
        onDismiss = { recording = false }, onType = { recording = false }, onSaved = {},
        target = voiceTarget, autoStart = true, useDraftLabel = stringResource(R.string.guided_use_recording),
        onUseDraft = { reviewed ->
            outcome = (listOf(reviewed.title, reviewed.description) + reviewed.items).filter(String::isNotBlank)
                .joinToString(". ").replace(Regex("\\s+"), " ").trim()
            recording = false
        })
    if (confirmDiscard) BunDialog(stringResource(R.string.guided_discard), { confirmDiscard = false }, action = stringResource(R.string.guided_discard), danger = true,
        actionTag = "guided-confirm-discard", onAction = { confirmDiscard = false; onDiscard() }) { Text(stringResource(R.string.voice_discard_confirm)) }
    if (confirmCancel) BunDialog(stringResource(R.string.guided_cancel), { confirmCancel = false }, action = stringResource(R.string.guided_cancel), danger = true,
        actionTag = "guided-confirm-cancel", onAction = { confirmCancel = false; onCancel() }) { Text(stringResource(R.string.guided_cancel_hint)) }
}
