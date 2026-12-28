package fi.bundo.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.bundo.R
import fi.bundo.data.InboxLimits
import fi.bundo.data.TaskBrief
import fi.bundo.data.VoiceDraft
import fi.bundo.data.VoiceTarget
import fi.bundo.speech.VoiceController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceSheet(controller: VoiceController, onDismiss: () -> Unit, onType: () -> Unit,
    onSaved: (String) -> Unit, target: VoiceTarget? = null, autoStart: Boolean = false,
    onSettings: ((Boolean) -> Unit)? = null, onUseDraft: ((VoiceDraft) -> Unit)? = null,
    useDraftLabel: String? = null, place: String? = null, private: Boolean = false) {
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    var started by rememberSaveable { mutableStateOf(!autoStart) }
    var savedElsewhere by rememberSaveable { mutableStateOf(false) }
    var revisionRecording by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) {
            if (revisionRecording) state.reviewId?.let(controller::recordRevision)
            else controller.record(target, review = target?.taskId == null)
        } else controller.permissionDenied()
    }
    val record = {
        revisionRecording = false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            controller.record(target, review = target?.taskId == null)
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    val reviseByVoice: () -> Unit = {
        revisionRecording = true
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            state.reviewId?.let(controller::recordRevision)
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    LaunchedEffect(state.loaded) {
        if (state.loaded && !started) {
            started = true
            if (!state.busy && state.reviewId == null) { controller.clearMessage(); record() }
        }
    }
    LaunchedEffect(state.saved) {
        state.saved?.let {
            controller.acknowledgeSaved()
            if (it.target == target) onSaved(it.taskId) else savedElsewhere = true
        }
    }
    LaunchedEffect(state.reviewUse, state.busy, target) {
        val result = state.reviewUse
        if (!state.busy && result != null && result.target == target && onUseDraft != null) {
            onUseDraft(result.draft)
            controller.acknowledgeReviewUse(result.id)
        }
    }
    DisposableEffect(lifecycle, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) controller.interruptRecording()
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer); controller.interruptRecording() }
    }
    Dialog(onDismissRequest = { controller.interruptRecording(); controller.closeReview(); onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides density) {
        Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(), contentAlignment = Alignment.TopCenter) {
        val review = state.draft
        val reviewId = state.reviewId
        if (state.phase == "IDLE" && review != null && reviewId != null && (onUseDraft == null || state.reviewTarget == target)) {
            VoiceReview(reviewId, review, controller, allowItems = state.reviewTarget != null,
                useDraft = onUseDraft != null, useDraftLabel = useDraftLabel, place = place?.takeIf { state.reviewTarget == target }, private = private,
                onClose = { controller.closeReview(); onDismiss() }, onRecord = reviseByVoice)
        } else Column(Modifier.widthIn(max = 640.dp).fillMaxSize().semantics { testTagsAsResourceId = true }) {
            VoiceHeader(stringResource(if (target?.taskId != null) R.string.split_dictate else if (state.reviewId != null) R.string.voice_review else R.string.voice_capture),
                // While recording, Cancel below is the only way out, so that it is clear what happens to the recording.
                if (state.phase == "RECORDING") null else ({ controller.interruptRecording(); controller.closeReview(); onDismiss() }))
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp),
                Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                when (state.phase) {
                    "RECORDING" -> {
                        SoundLevel(state.level)
                        Text(stringResource(R.string.voice_recording, "${state.seconds / 60}:${(state.seconds % 60).toString().padStart(2, '0')}"),
                            style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("recording"))
                        Text(modifier = Modifier.offset(y = (-8).dp).widthIn(max = 296.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, text = stringResource(if (state.localOnly || !state.onlineConfigured) R.string.voice_recording_local else R.string.voice_recording_online),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    "IDLE" -> {
                        if (state.message.isNotEmpty() && state.message !in setOf("SAVED", "INSTALLED", "EXPORTED")) {
                            ConnectionNote(listOfNotNull(stringResource(voiceMessageResource(state.message, state.localOnly)),
                                stringResource(R.string.voice_failed_kept).takeIf { state.kept && onSettings == null }).joinToString(" "),
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                if (state.message in setOf("ONLINE_FAILED", "FAILED")) R.drawable.ic_refresh_cw else R.drawable.ic_mic)
                        }
                        if (savedElsewhere || state.reviewId != null && onUseDraft != null && state.reviewTarget != target) Text(stringResource(R.string.voice_saved_elsewhere))
                    }
                    else -> {
                        Text(stringResource(when (state.phase) { "REVISING" -> R.string.voice_revising; "ANALYZING" -> R.string.voice_analyzing; else -> R.string.voice_transcribing }),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        LinearProgressIndicator(Modifier.widthIn(max = 240.dp).fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceVariant)
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val wide = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                when (state.phase) {
                    "RECORDING" -> ActionPair(secondary = { modifier ->
                        OutlinedButton(onClick = { controller.cancel(); if (!state.recordingRevision) onDismiss() }, modifier = modifier) { Text(stringResource(R.string.voice_cancel)) }
                    }) { modifier -> Button(onClick = controller::stop, modifier = modifier.testTag("stop-recording")) { Text(stringResource(R.string.voice_stop)) } }
                    "TRANSCRIBING", "ANALYZING", "REVISING" -> OutlinedButton(onClick = controller::cancel, modifier = wide) {
                        Text(stringResource(if (state.phase == "ANALYZING") R.string.voice_use_transcript else R.string.voice_cancel))
                    }
                    "IDLE" -> if (state.reviewId == null) {
                        Button(onClick = record, modifier = wide.testTag("record")) { Text(stringResource(if (state.message.isEmpty() || state.message in setOf("SAVED", "INSTALLED", "EXPORTED", "PERMISSION", "OFFLINE_MODEL_REQUIRED"))
                            R.string.voice_record else R.string.voice_record_again)) }
                        // A recording that could not be used is waiting there, so the button leads straight to it.
                        if (onSettings != null) TextButton(onClick = { onSettings(state.kept) }, modifier = wide.testTag("voice-settings-link")) {
                            Text(stringResource(if (state.kept) R.string.voice_history else R.string.voice_settings)) }
                    }
                }
                // Typing instead throws away what has been said, so the button says so.
                if (state.reviewId == null) TextButton(onClick = { controller.discard(); onType() }, modifier = wide.testTag("voice-type"), danger = state.phase != "IDLE") {
                    Text(stringResource(if (state.phase == "IDLE") R.string.type_task else R.string.voice_discard_type))
                }
            }
        }
        }
        }
        }
    }
}

@Composable
private fun VoiceHeader(title: String, onClose: (() -> Unit)?, actions: @Composable () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onClose != null) IconAction(R.drawable.ic_x, stringResource(R.string.close), onClose)
        Text(title, Modifier.weight(1f).padding(start = if (onClose == null) 12.dp else 0.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        actions()
    }

/** The ring breathes with the voice. A bar would look like progress. */
@Composable
private fun SoundLevel(level: Float) {
    val colors = MaterialTheme.colorScheme
    val size by androidx.compose.animation.core.animateFloatAsState(level.coerceIn(0f, 1f), label = "level")
    Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().graphicsLayer { scaleX = .62f + .38f * size; scaleY = scaleX }.background(colors.errorContainer, CircleShape))
        Box(Modifier.size(64.dp).background(colors.error, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_mic), null, Modifier.size(24.dp), tint = colors.onError)
        }
    }
}

@Composable
private fun VoiceReview(id: String, initial: VoiceDraft, controller: VoiceController, allowItems: Boolean,
    useDraft: Boolean = false, useDraftLabel: String? = null, place: String? = null, private: Boolean = false, onClose: () -> Unit, onRecord: () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    var panel by rememberSaveable(id) { mutableStateOf("") }
    var instruction by rememberSaveable(id) { mutableStateOf(initial.revisionInstruction) }
    val scroll = rememberScrollState()
    val proposal = state.revision
    val draft = initial
    val dated = allowItems && !useDraft
    val spoken = state.spoken.toLocalDate()
    val today = java.time.LocalDate.now(state.spoken.zone)
    // The fields keep what is being typed. Only a change from elsewhere, such as an accepted revision, replaces it.
    var brief by remember(id) { mutableStateOf(TaskBrief.parse(draft.description)) }
    var written by remember(id) { mutableStateOf(draft.description) }
    if (written != draft.description) { brief = TaskBrief.parse(draft.description); written = draft.description }
    fun change(next: TaskBrief) { brief = next; written = next.compose(); controller.editReview(id, draft.copy(description = written)) }
    LaunchedEffect(id, proposal) { scroll.scrollTo(0) }
    val accepted = draft.normalized().let { if (dated) it.withDue(spoken) else it }
    Box(Modifier.widthIn(max = 840.dp).fillMaxSize().semantics { testTagsAsResourceId = true }) {
        Column(Modifier.fillMaxSize()) {
            VoiceHeader(stringResource(if (proposal == null) R.string.voice_review else R.string.voice_revision_preview), onClose) {
                Box {
                    IconAction(R.drawable.ic_ellipsis_vertical, stringResource(R.string.task_actions_menu), { menu = true }, Modifier.testTag("voice-review-menu"))
                    DropdownMenu(menu, { menu = false }) {
                        MenuAction(R.string.voice_original, R.drawable.ic_history, "voice-original") { menu = false; panel = "original" }
                        MenuAction(R.string.voice_discard_draft, R.drawable.ic_trash_2, "voice-discard", danger = true) { menu = false; panel = "discard" }
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).testTag("voice-review-content"), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (state.message.isNotEmpty()) Text(stringResource(voiceMessageResource(state.message)), color = MaterialTheme.colorScheme.error)
                    if (place != null && proposal == null) Row(Modifier.testTag("voice-review-place"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(painterResource(if (private) R.drawable.ic_lock else R.drawable.ic_users), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(place, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    if (proposal == null) {
                        OutlinedTextField(draft.title, { controller.editReview(id, draft.copy(title = it)) }, label = { Text(stringResource(R.string.task_title)) },
                            textStyle = MaterialTheme.typography.titleMedium, isError = InboxLimits.length(accepted.title) > InboxLimits.TITLE,
                            supportingText = fieldCount(accepted.title, InboxLimits.TITLE), modifier = Modifier.fillMaxWidth().testTag("voice-review-title"))
                        NextStepField(brief.next, { change(brief.copy(next = it)) }, Modifier.testTag("voice-review-next"))
                        OutlinedTextField(brief.why, { change(brief.copy(why = it)) }, label = { Text(stringResource(R.string.task_why)) },
                            modifier = Modifier.fillMaxWidth().testTag("voice-review-description"))
                        if (dated) Column(Modifier.testTag("voice-review-when"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val due = draft.due(spoken)
                            val date = due.substringBefore('T').ifEmpty { null }?.let(java.time.LocalDate::parse)
                            val time = due.substringAfter('T', "")
                            DayHeading(R.string.when_due, date, today, true, { controller.editReview(id, draft.copy(dueDate = "")) }, "voice-review-no-date")
                            DayChips(date, today, true) { day ->
                                controller.editReview(id, draft.copy(dueDate = listOf(day.toString(), time).filter(String::isNotEmpty).joinToString("T")))
                            }
                            if (date != null && time.isNotEmpty()) Badge(zoned(timeText(java.time.LocalTime.parse(time)), state.spoken.zone.id), tone = Tone.TONAL, icon = R.drawable.ic_calendar)
                        }
                        if (allowItems) OutlinedTextField(draft.items.joinToString("\n"), { controller.editReview(id, draft.copy(items = it.lines())) },
                            label = { Text(stringResource(R.string.checklist_items)) }, modifier = Modifier.fillMaxWidth().testTag("voice-review-items"))
                        LinksField(brief.links, { change(brief.copy(links = it)) }, Modifier.testTag("voice-review-links"))
                        BriefCount(accepted.description)
                    } else {
                        val after = proposal.after
                        if (draft.title != after.title) RevisionChange(stringResource(R.string.task_title), draft.title, after.title)
                        val told = TaskBrief.parse(after.description)
                        if (brief.next != told.next) RevisionChange(stringResource(R.string.task_next), brief.next, told.next)
                        if (brief.why != told.why) RevisionChange(stringResource(R.string.task_why), brief.why, told.why)
                        if (brief.links != told.links) RevisionChange(stringResource(R.string.task_links), brief.links, told.links)
                        if (draft.items != after.items) RevisionChange(stringResource(R.string.checklist_title),
                            draft.items.joinToString("\n"), after.items.joinToString("\n"))
                        val days = if (dated) listOf(draft.due(spoken), after.due(spoken)).map { dayText(it, today) } else listOf("", "")
                        if (days[0] != days[1]) RevisionChange(stringResource(R.string.when_due), days[0], days[1])
                        if (draft.title == after.title && brief == told && draft.items == after.items && days[0] == days[1])
                            Text(stringResource(R.string.voice_revision_unchanged))
                    }
                }
            }
        HorizontalDivider()
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().align(Alignment.CenterHorizontally).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (proposal != null) ActionPair(secondary = { modifier ->
                OutlinedButton(onClick = controller::rejectRevision, modifier = modifier.testTag("voice-revision-reject")) { Text(stringResource(R.string.voice_revision_keep)) }
            }) { modifier -> Button(onClick = controller::acceptRevision, modifier = modifier.testTag("voice-revision-accept")) { Text(stringResource(R.string.voice_revision_accept)) } }
            else {
                if (!accepted.itemsValid) Text(stringResource(R.string.voice_review_invalid), color = MaterialTheme.colorScheme.error)
                val save: @Composable (Modifier) -> Unit = { modifier ->
                    Button(onClick = { if (useDraft) controller.useReview(id, accepted) else controller.saveReview(id, accepted) }, enabled = accepted.valid,
                        modifier = modifier.testTag("voice-review-save")) { Text(useDraftLabel ?: stringResource(R.string.save)) }
                }
                if (allowItems && state.revisionConfigured) ActionPair(secondary = { modifier ->
                    OutlinedButton(onClick = { instruction = draft.revisionInstruction; panel = "revise" }, enabled = accepted.valid, modifier = modifier.testTag("voice-review-revise")) {
                        Icon(painterResource(R.drawable.ic_sparkles), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.voice_revision_action))
                    }
                }, primary = save) else save(Modifier.fillMaxWidth().heightIn(min = 44.dp))
            }
        }
        }
    }
    if (panel.isNotEmpty()) BunDialog(stringResource(when (panel) { "original" -> R.string.voice_original; "discard" -> R.string.voice_discard_draft; else -> R.string.voice_revision_question }),
        { panel = "" }, action = when (panel) { "discard" -> stringResource(R.string.delete); "revise" -> stringResource(R.string.voice_revision_preview); else -> null },
        onAction = {
            when (panel) { "discard" -> controller.delete(id); "revise" -> controller.reviseReview(id, instruction) }
            panel = ""
        }, enabled = panel != "revise" || instruction.isNotBlank() && InboxLimits.length(instruction) <= InboxLimits.DESCRIPTION,
        danger = panel == "discard", actionTag = "voice-panel-confirm", closeTag = "voice-panel-close") {
        when (panel) {
            "original" -> Text(draft.transcript)
            "discard" -> Text(stringResource(discardWarning(state.recordings.find { it.id == id })))
            else -> {
                Text(stringResource(R.string.voice_revision_hint))
                OutlinedTextField(instruction, { if (InboxLimits.length(it) <= InboxLimits.DESCRIPTION) { instruction = it; controller.editReview(id, draft.copy(revisionInstruction = it)) } },
                    label = { Text(stringResource(R.string.voice_revision_instruction)) }, modifier = Modifier.testTag("voice-revision-instruction"))
                OutlinedButton(onClick = { panel = ""; onRecord() }, modifier = Modifier.fillMaxWidth().testTag("voice-revision-record")) {
                    Text(stringResource(R.string.voice_record))
                }
            }
        }
    }
}

@Composable
private fun dayText(due: String, today: java.time.LocalDate) = if (due.isEmpty()) "" else
    listOfNotNull(dateText(java.time.LocalDate.parse(due.substringBefore('T')), today),
        due.substringAfter('T', "").ifEmpty { null }?.let { timeText(java.time.LocalTime.parse(it)) }).joinToString(" ")

@Composable
private fun RevisionChange(label: String, before: String, after: String) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        if (before.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.voice_revision_before), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(before, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.voice_revision_after), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(after.ifEmpty { stringResource(R.string.voice_revision_removed) })
        }
    }
}

/** Deleting a draft also deletes a recording that was kept with it, so the question says so. */
internal fun discardWarning(recording: fi.bundo.data.VoiceRecording?): Int =
    if (recording != null && recording.state == "REVIEW" && recording.keepAudio && recording.expiresAt > System.currentTimeMillis()) R.string.voice_discard_with_audio else R.string.voice_discard_confirm

internal fun voiceMessageResource(code: String, localOnly: Boolean = false): Int = when (code) {
    "PERMISSION" -> R.string.voice_permission
    "MODEL_SPACE" -> R.string.voice_model_space
    "AUDIO_SPACE" -> R.string.voice_audio_space
    "INTERRUPTED" -> R.string.voice_interrupted_short
    "CANCELED" -> R.string.voice_canceled_short
    "SILENCE" -> R.string.voice_silence
    "TOO_LONG" -> R.string.voice_too_long
    "INSTALLED" -> R.string.voice_installed
    "SAVED" -> R.string.voice_saved
    "EXPORTED" -> R.string.voice_exported
    "SIGN_IN_REQUIRED" -> R.string.voice_sign_in_required
    "ONLINE_FAILED" -> R.string.voice_online_failed
    "OFFLINE_MODEL_REQUIRED" -> if (localOnly) R.string.voice_setup_required_local else R.string.voice_setup_required
    "DRAFT_FAILED" -> R.string.voice_draft_failed
    "REVISION_FAILED" -> R.string.voice_revision_failed
    "REVISION_OFFLINE" -> R.string.voice_revision_offline
    "ANALYSIS_FAILED" -> R.string.voice_analysis_failed
    "INSTALL_FAILED" -> R.string.voice_install_failed
    "EXPORT_FAILED" -> R.string.voice_export_failed
    else -> R.string.voice_failed_short
}
