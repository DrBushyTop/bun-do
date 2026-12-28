package fi.bundo.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.bundo.R
import fi.bundo.speech.VoiceController

@Composable
fun VoiceSettings(controller: VoiceController, onReview: () -> Unit, modifier: Modifier = Modifier, initialHistory: Boolean = false, onBack: (() -> Unit)? = null) {
    val state by controller.state.collectAsStateWithLifecycle()
    var history by rememberSaveable { mutableStateOf(initialHistory) }
    var setup by rememberSaveable { mutableStateOf(false) }
    var choosingMode by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        val id = exportId; exportId = null
        if (id != null && uri != null) controller.export(id, uri)
    }
    LaunchedEffect(state.reviewId) { if (state.reviewId != null) onReview() }
    val pageScroll = key(history, setup) { rememberScrollState() }
    BackHandler(enabled = history || setup) { history = false; setup = false }
    deleting?.let { id ->
        val draft = state.recordings.find { it.id == id }?.state == "REVIEW"
        BunDialog(stringResource(if (draft) R.string.voice_discard_draft else R.string.voice_delete), { deleting = null },
            action = stringResource(R.string.delete), onAction = { deleting = null; controller.delete(id) },
            enabled = !state.busy, danger = true, actionTag = "voice-confirm-delete") {
            Text(stringResource(discardWarning(state.recordings.find { it.id == id })))
        }
    }
    if (choosingMode) BunDialog(stringResource(R.string.voice_model), { choosingMode = false }) {
        Column(Modifier.selectableGroup()) {
            listOf(false to R.string.voice_model_auto, true to R.string.voice_model_local).forEach { (local, label) ->
                SettingChoiceRow(stringResource(label), state.localOnly == local, {
                    controller.configure(localOnly = local); choosingMode = false
                }, Modifier.testTag(if (local) "voice-model-local" else "voice-model-auto"), enabled = !state.busy)
            }
        }
    }
    Column(modifier) {
    PageHeader(when { setup -> stringResource(R.string.voice_offline_setup); history -> stringResource(R.string.voice_history)
        else -> stringResource(R.string.voice_settings) }, if (history || setup) ({ history = false; setup = false }) else onBack,
        if (history) Modifier.testTag("voice-history-list") else Modifier)
    Column(Modifier.verticalScroll(pageScroll).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (!history && !setup) {
            SettingsNavigationRow(stringResource(R.string.voice_model), { choosingMode = true }, Modifier.testTag("voice-mode"),
                value = stringResource(if (state.localOnly) R.string.voice_model_local else R.string.voice_model_auto), enabled = !state.busy)
            Text(stringResource(if (state.localOnly && state.modelReady) R.string.voice_model_local_ready else if (state.localOnly) R.string.voice_model_local_hint else R.string.voice_model_auto_hint), style = MaterialTheme.typography.bodyMedium)
            SettingToggleRow(stringResource(R.string.voice_analysis_setting), state.analyze, { controller.configure(analyze = it) },
                Modifier.testTag("voice-analyze"), enabled = !state.busy, hint = stringResource(R.string.voice_analysis_hint))
            SettingToggleRow(stringResource(R.string.voice_keep_audio), state.keepAudio, { controller.configure(keepAudio = it) },
                Modifier.testTag("voice-keep-audio"), enabled = !state.busy, hint = stringResource(R.string.voice_audio_short))
            HorizontalDivider()
            SettingsNavigationRow(stringResource(R.string.voice_offline_setup), { setup = true }, Modifier.testTag("voice-model-setup"),
                value = stringResource(when { state.phase == "INSTALLING" -> R.string.voice_downloading
                    state.modelReady -> R.string.voice_model_installed; else -> R.string.voice_not_downloaded }))
            SettingsNavigationRow(stringResource(R.string.voice_history), { history = true }, Modifier.testTag("voice-history"),
                value = state.recordings.size.takeIf { it > 0 }?.toString())
            HelpDisclosure(stringResource(R.string.voice_privacy_details)) { Text(stringResource(R.string.voice_keep_audio_hint)) }
        }
        if (setup) {
            Text(stringResource(R.string.voice_install_explanation), style = MaterialTheme.typography.bodyMedium)
            if (state.phase == "INSTALLING") {
                Text(stringResource(if (state.progress < 1f) R.string.voice_downloading else R.string.voice_verifying))
                LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth(), gapSize = 0.dp, drawStopIndicator = {})
                OutlinedButton(onClick = controller::cancel) { Text(stringResource(R.string.voice_cancel)) }
            } else if (!state.modelReady) Button(onClick = controller::install, enabled = !state.busy,
                modifier = Modifier.testTag("install-model")) { Text(stringResource(R.string.voice_install)) }
            else Text(stringResource(R.string.voice_model_installed))
            HelpDisclosure(stringResource(R.string.voice_licenses)) { Text(stringResource(R.string.voice_attribution), style = MaterialTheme.typography.bodySmall) }
        }
        if (history) {
            if (state.recordings.isEmpty()) EmptyState(stringResource(R.string.voice_history_empty))
            state.recordings.forEachIndexed { index, recording ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val preview = recording.state == "REVIEW"
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(momentText(java.time.Instant.ofEpochMilli(recording.createdAt)), style = MaterialTheme.typography.titleSmall)
                    if (!preview && recording.state !in setOf("COMMITTED", "USED") && recording.reason.isNotEmpty())
                        Text(stringResource(voiceMessageResource(recording.reason)), style = MaterialTheme.typography.bodyMedium)
                    if (recording.keepAudio && recording.expiresAt > System.currentTimeMillis()) {
                        Text(stringResource(R.string.voice_expires, momentText(java.time.Instant.ofEpochMilli(recording.expiresAt))) + ". " + stringResource(R.string.voice_export_warning),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = { exportId = recording.id; export.launch("bun-do-recording.wav") }, enabled = !state.busy) {
                            Text(stringResource(R.string.voice_export))
                        }
                    }
                    val delete: @Composable (Modifier) -> Unit = { modifier ->
                        OutlinedButton(onClick = { deleting = recording.id }, modifier.testTag("voice-delete-${recording.id}"), enabled = !state.busy) {
                            Text(stringResource(if (preview) R.string.voice_discard_draft else R.string.voice_delete),
                                color = if (state.busy) androidx.compose.ui.graphics.Color.Unspecified else MaterialTheme.colorScheme.error)
                        }
                    }
                    if (preview) ActionPair(secondary = delete) { modifier -> OutlinedButton(onClick = { controller.openReview(recording.id) }, enabled = !state.busy,
                        modifier = modifier.testTag("voice-resume-${recording.id}")) { Text(stringResource(R.string.voice_resume_draft)) } }
                    else if (recording.state !in setOf("COMMITTED", "USED")) ActionPair(secondary = delete) { modifier ->
                        OutlinedButton(onClick = { controller.retry(recording.id) }, enabled = !state.busy, modifier = modifier) { Text(stringResource(R.string.retry)) } }
                    else delete(Modifier)
                }
            }
        }
        if (state.message.isNotEmpty() && state.message != "SAVED") Text(stringResource(voiceMessageResource(state.message, state.localOnly)), style = MaterialTheme.typography.bodyMedium)
    }
    }
}
