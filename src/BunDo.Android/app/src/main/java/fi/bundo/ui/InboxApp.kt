package fi.bundo.ui

import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import fi.bundo.R
import fi.bundo.data.InboxLimits
import fi.bundo.data.InboxRepository
import fi.bundo.data.InboxTask
import fi.bundo.data.QuickEntry
import fi.bundo.data.TaskBrief
import fi.bundo.speech.VoiceController

/** What the shared workspace adds to a task's page. The page itself owns the title and the brief. */
enum class TaskDetailSection { STATUS, STEPS, HISTORY, FOOTER, MENU }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxApp(
    state: InboxUiState,
    model: InboxViewModel,
    appearance: String,
    onAppearance: (String) -> Unit,
    voice: VoiceController? = null,
    voiceTarget: fi.bundo.data.VoiceTarget? = null,
    onAccount: (() -> Unit)? = null,
    queueTitle: String? = null,
    canEdit: Boolean = true,
    queueTasks: List<InboxTask>? = null,
    taskControls: (@Composable (String, TaskDetailSection, (String) -> Unit, () -> Unit) -> Unit)? = null,
    canEditTask: (String) -> Boolean = { true },
    snackbarHost: @Composable () -> Unit = {},
    onSplit: (() -> Unit)? = null,
    queueNavigation: (@Composable () -> Unit)? = null,
    queueContent: (@Composable ((String) -> Unit) -> Unit)? = null,
    /** Draws its own header, which must include the given settings button. */
    queueList: (@Composable (open: (String) -> Unit, edit: (String, String) -> Unit, settings: @Composable () -> Unit) -> Unit)? = null,
    onTaskSaved: ((String, Boolean) -> Unit)? = null,
    onWelcome: (() -> Unit)? = null,
    queueSideNavigation: (@Composable () -> Unit)? = null,
    onHomeBack: () -> Unit = {},
    onReminders: (() -> Unit)? = null,
    onRecovery: (() -> Unit)? = null,
    captureAudience: (@Composable () -> Unit)? = null,
    nextStep: (InboxTask) -> String = { TaskBrief.parse(it.description).next },
    openTask: String? = null,
    onTaskOpened: () -> Unit = {},
) {
    var feedback by remember { mutableStateOf<HouseholdFeedback?>(null) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var voiceSettings by rememberSaveable { mutableStateOf(false) }
    var voiceAutoStart by rememberSaveable { mutableStateOf(false) }
    var showVoice by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorFocus by rememberSaveable { mutableStateOf("title") }
    fun edit(id: String, focus: String) { editorFocus = focus; model.openEditor(id) }
    LaunchedEffect(openTask, state.tasks) {
        if (openTask != null && state.tasks.any { it.id == openTask }) {
            settings = false; voiceSettings = false; selectedId = openTask; onTaskOpened()
        }
    }
    val queueScroll = rememberLazyListState()
    val queueState = rememberSaveableStateHolder()
    var taskFooterHeight by remember { mutableStateOf(0.dp) }
    var queueFooterHeight by remember { mutableStateOf(0.dp) }
    var editorFooterHeight by remember { mutableStateOf(0.dp) }
    val selected = state.tasks.find { it.id == selectedId }
    val editor = state.editor
    val back: () -> Unit = {
        when {
            editor != null -> model.closeEditor(commit = false)
            voiceSettings -> voiceSettings = false
            settings -> settings = false
            selectedId != null -> selectedId = null
            else -> onHomeBack()
        }
    }
    val detail: @Composable (InboxTask, Modifier) -> Unit = { task, modifier ->
        TaskDetail(task, nextStep(task), { edit(task.id, it) }, state, model::retry, modifier, queueTitle == null, queueTitle,
            taskControls, canEdit && canEditTask(task.id), { selectedId = it }, back, { taskFooterHeight = it })
    }
    val settingsButton: @Composable () -> Unit = {
        IconAction(R.drawable.ic_settings, stringResource(R.string.settings), { settings = true }, Modifier.testTag("settings"), enabled = !state.working)
    }
    BackHandler(onBack = back)
    BoxWithConstraints(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
        val wide = maxWidth >= 840.dp
        val short = maxHeight < 480.dp
        val sideNavigation = short && maxWidth >= 600.dp && queueSideNavigation != null && editor == null && !settings && selected == null
        val gutter = if (maxWidth < 600.dp) 16.dp else 24.dp
        Scaffold(
            snackbarHost = { Box(Modifier.padding(bottom = when {
                settings -> 0.dp
                editor != null -> editorFooterHeight
                selected != null -> maxOf(taskFooterHeight, if (wide && queueContent == null) queueFooterHeight else 0.dp)
                queueContent == null -> queueFooterHeight
                else -> 0.dp
            })) { snackbarHost() } },
            bottomBar = { if (editor == null && !settings && selected == null && !sideNavigation) queueNavigation?.invoke() },
            topBar = {
                val home = editor == null && !settings && selected == null
                val ownHeader = queueList != null && queueContent == null && !settings && editor == null &&
                    state.loaded && !state.readFailed && !state.writeFailed && (selected == null || wide)
                // The task's page and the task list bring their own headers.
                if (!ownHeader && (selected == null || editor != null || settings)) TopAppBar(
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                    title = {
                        if (home) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(painterResource(R.drawable.bun_do), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(queueTitle ?: stringResource(R.string.app_name), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                        } else Text(stringResource(when {
                            editor != null -> if (editor.key == InboxRepository.NEW_DRAFT) R.string.new_task else R.string.edit_task
                            voiceSettings -> R.string.voice_settings
                            else -> R.string.settings
                        }), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                    },
                    navigationIcon = {
                        if (!home) IconButton(onClick = back, enabled = !state.working, modifier = Modifier.testTag("back")) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                        }
                    },
                    actions = { if (home) settingsButton() },
                )
            },
        ) { insets ->
            Row(Modifier.fillMaxSize().padding(insets).imePadding()) {
                if (sideNavigation) queueSideNavigation?.invoke()
                Box(Modifier.weight(1f).fillMaxSize()) {
                when {
                    editor != null -> Editor(state, model, onSplit, canEdit, captureAudience, editorFocus, onSave = {
                        model.closeEditor(commit = true) {
                            if (onTaskSaved != null) onTaskSaved(it, editor.key == InboxRepository.NEW_DRAFT)
                            else feedback = HouseholdFeedback(System.nanoTime(), "file")
                        }
                    }, Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp).fillMaxSize(), { editorFooterHeight = it })
                    settings && voiceSettings && voice != null -> VoiceSettings(voice,
                        onReview = { voiceAutoStart = false; showVoice = true },
                        modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp).fillMaxWidth())
                    settings -> Settings(Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp).fillMaxWidth(), queueTitle == null, appearance, onAppearance,
                        onWelcome = onWelcome, onAccount = onAccount, onReminders = onReminders, onRecovery = onRecovery, onVoiceSettings = voice?.let { { it.closeReview(); it.clearMessage(); voiceSettings = true } })
                    selected != null && (!wide || queueContent != null) -> detail(selected, Modifier.fillMaxSize())
                    queueContent != null -> queueContent { selectedId = it }
                    else -> Row(Modifier.fillMaxSize()) {
                        Queue(
                            state = if (queueTasks == null) state else state.copy(tasks = queueTasks),
                            onOpen = { selectedId = it },
                            onType = { edit(InboxRepository.NEW_DRAFT, "title") },
                            onVoice = voice?.let { { voice.acknowledgeSaved(); voice.closeReview(); voiceAutoStart = true; showVoice = true } },
                            onRetry = model::retry,
                            scroll = queueScroll,
                            gutter = gutter,
                            compactNotice = short,
                            canEdit = canEdit,
                            customList = queueList?.let { content -> { open -> queueState.SaveableStateProvider("queue") { content(open, ::edit, settingsButton) } } },
                            nextStep = nextStep,
                            onEdit = ::edit,
                            feedback = feedback,
                            onFooterHeight = { queueFooterHeight = it },
                            modifier = if (wide && selected != null) Modifier.width(360.dp) else Modifier.weight(1f),
                        )
                        if (wide && selected != null) {
                            detail(selected, Modifier.weight(1f))
                        }
                    }
                }
                }
            }
        }
        if (showVoice && voice != null) {
            VoiceSheet(
                voice,
                target = voiceTarget,
                autoStart = voiceAutoStart,
                onSettings = { showVoice = false; settings = true; voiceSettings = true; voice.closeReview() },
                onDismiss = { showVoice = false; voice.closeReview() },
                onType = { showVoice = false; edit(InboxRepository.NEW_DRAFT, "title") },
                onSaved = {
                    showVoice = false; settings = false; voiceSettings = false; selectedId = it
                    if (onTaskSaved != null) onTaskSaved(it, true) else feedback = HouseholdFeedback(System.nanoTime(), "file")
                },
            )
        }
    }
}

@Composable
private fun Queue(
    state: InboxUiState,
    onOpen: (String) -> Unit,
    onType: () -> Unit,
    onVoice: (() -> Unit)?,
    onRetry: () -> Unit,
    scroll: LazyListState,
    gutter: androidx.compose.ui.unit.Dp,
    compactNotice: Boolean,
    canEdit: Boolean,
    modifier: Modifier,
    customList: (@Composable ((String) -> Unit) -> Unit)?,
    nextStep: (InboxTask) -> String,
    onEdit: (String, String) -> Unit,
    feedback: HouseholdFeedback?,
    onFooterHeight: (androidx.compose.ui.unit.Dp) -> Unit,
) {
    val density = LocalDensity.current
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val hasDraft = state.drafts.any {
        it.key == InboxRepository.NEW_DRAFT && (it.title.isNotEmpty() || it.description.isNotEmpty())
    }
    Column(modifier.fillMaxSize()) {
        if (customList != null && state.loaded && !state.readFailed && !state.writeFailed) {
            Box(Modifier.weight(1f)) { customList(onOpen) }
        } else LazyColumn(
            Modifier.weight(1f).testTag("queue"),
            state = scroll,
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                Text(stringResource(R.string.local_only), Modifier.padding(horizontal = gutter, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.readFailed || state.writeFailed) {
                item { ErrorNotice(if (state.readFailed) R.string.read_failed else R.string.open_failed, onRetry) }
            } else if (!state.loaded) {
                item {
                    Text(stringResource(R.string.loading), Modifier.padding(gutter))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            } else if (state.tasks.isEmpty()) {
                item { QueueEmptyState() }
            } else {
                val open = openId?.takeIf { id -> state.tasks.any { it.id == id } } ?: state.tasks.first().id
                items(state.tasks, key = { it.id }) { task ->
                    val brief = TaskBrief.parse(task.description)
                    TaskItem(task.title, brief.why, nextStep(task), TaskBrief.linksIn(task.description), open == task.id,
                        onTap = { if (open == task.id) onOpen(task.id) else openId = task.id },
                        tapLabel = stringResource(if (open == task.id) R.string.task_row_action else R.string.task_open_here),
                        badges = if (state.drafts.none { it.key == task.id }) null else ({ Badge(stringResource(R.string.draft_available)) }),
                        onAddNext = { onEdit(task.id, "next") },
                        actions = { TextButton(onClick = { onOpen(task.id) }) { Text(stringResource(R.string.task_details)) } })
                }
            }
        }
        Row(Modifier.onSizeChanged { onFooterHeight(with(density) { it.height.toDp() }) }
            .padding(horizontal = 12.dp, vertical = if (compactNotice) 4.dp else 8.dp).fillMaxWidth().widthIn(max = 720.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionIllustration(feedback)
            val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
            Surface(onClick = onType, enabled = canEdit && state.loaded && !state.working && !state.readFailed, shape = shape,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("capture")) {
                Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(if (hasDraft) R.string.resume_draft else R.string.capture_hint), style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (onVoice != null) Surface(onClick = onVoice, shape = shape, color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(50.dp).testTag("voice")) {
                Box(contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_mic), stringResource(R.string.speak_task), Modifier.size(22.dp)) }
            }
        }
    }
}

/** Fields keep exactly what was typed. The stored description is composed from them only when one changes. */
@Composable
private fun Editor(state: InboxUiState, model: InboxViewModel, onSplit: (() -> Unit)?, canEdit: Boolean,
    captureAudience: (@Composable () -> Unit)?, focusOn: String,
    onSave: () -> Unit, modifier: Modifier, onFooterHeight: (androidx.compose.ui.unit.Dp) -> Unit) {
    val draft = state.editor ?: return
    val creating = draft.key == InboxRepository.NEW_DRAFT
    val focus = remember { FocusRequester() }
    val density = LocalDensity.current
    var brief by remember(draft.key) { mutableStateOf(TaskBrief.parse(draft.description)) }
    fun change(next: TaskBrief) { brief = next; model.change(draft.title, next.compose()) }
    // Typed days mean the household's days, whatever zone the phone is in.
    val zone = remember(draft.details) { draft.details?.let { org.json.JSONObject(it) }?.let { it.optJSONObject("due") ?: it }
        ?.optString("zoneId")?.ifEmpty { null }?.let(java.time.ZoneId::of) ?: java.time.ZoneId.systemDefault() }
    val today = remember(draft.title, zone) {
        java.time.Instant.ofEpochMilli(draft.savedAt.takeIf { it > 0 } ?: System.currentTimeMillis()).atZone(zone).toLocalDate() }
    var keepDate by rememberSaveable(draft.key) { mutableStateOf(false) }
    val quick = remember(draft.title, today) { QuickEntry.parse(draft.title, today) }
    // Only a new task is read this way. Editing a title must never move words out of it.
    val quickDate = quick.date.takeIf { creating && !keepDate && draft.details?.let { org.json.JSONObject(it).isNull("due") } == true }
    val found = creating && (quickDate != null || quick.links.isNotEmpty())
    // What is saved: the typed line without the date and links that move to their own places.
    val title = if (!found) draft.title else if (quickDate != null) quick.title else
        TaskBrief.withoutLinks(draft.title).ifEmpty { quick.title }
    val description = if (!found || quick.links.isEmpty()) draft.description else
        brief.copy(links = (brief.links.lines() + quick.links).filter(String::isNotBlank).distinct().joinToString("\n")).compose()
    fun applyQuick() {
        if (!found) return
        model.change(title, description)
        if (quickDate != null) model.changeDetails(withDue(draft.details!!, quickDate, quick.time))
    }
    LaunchedEffect(draft.key) { focus.requestFocus() }
    Column(modifier) {
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp).testTag("editor-content"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (state.writeFailed) ErrorNotice(R.string.write_failed, model::retry)
        if (creating) captureAudience?.invoke()
        OutlinedTextField(
            value = draft.title,
            onValueChange = { model.change(it, draft.description) },
            label = { Text(stringResource(R.string.task_title)) },
            placeholder = { Text(stringResource(R.string.capture_example)) },
            textStyle = MaterialTheme.typography.titleMedium,
            enabled = !state.working,
            isError = InboxLimits.length(title) > InboxLimits.TITLE,
            supportingText = fieldCount(title, InboxLimits.TITLE),
            modifier = Modifier.fillMaxWidth().then(if (focusOn !in listOf("next", "why")) Modifier.focusRequester(focus) else Modifier).testTag("title"),
        )
        if (found) QuickFound(quickDate, quick, zone) { keepDate = true }
        OutlinedTextField(value = brief.next, onValueChange = { change(brief.copy(next = it)) }, enabled = !state.working,
            label = { Text(stringResource(R.string.task_next)) }, placeholder = { Text(stringResource(R.string.task_next_hint)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_arrow_right), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) },
            modifier = Modifier.fillMaxWidth().then(if (focusOn == "next") Modifier.focusRequester(focus) else Modifier).testTag("next-step"))
        OutlinedTextField(
            value = brief.why,
            onValueChange = { change(brief.copy(why = it)) },
            label = { Text(stringResource(R.string.task_why)) },
            placeholder = { Text(stringResource(R.string.task_why_question)) },
            minLines = 2,
            enabled = !state.working,
            isError = InboxLimits.length(draft.description) > InboxLimits.DESCRIPTION,
            supportingText = fieldCount(draft.description, InboxLimits.DESCRIPTION) ?: { Text(stringResource(R.string.task_why_hint)) },
            modifier = Modifier.fillMaxWidth().then(if (focusOn == "why") Modifier.focusRequester(focus) else Modifier).testTag("description"),
        )
        draft.details?.let {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SectionLabel(stringResource(R.string.task_when))
                TaskDateFields(it, creating, !state.working, onChange = model::changeDetails)
            }
        }
        OutlinedTextField(value = brief.links, onValueChange = { change(brief.copy(links = it)) }, enabled = !state.working,
            label = { Text(stringResource(R.string.task_links)) }, placeholder = { Text(stringResource(R.string.task_links_hint)) },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None),
            modifier = Modifier.fillMaxWidth().testTag("links"))
        if (draft.title.isBlank()) Text(stringResource(R.string.title_required), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            stringResource(if (state.draftSaved) R.string.draft_saved else R.string.saving),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(if (state.draftSaved) "draft-saved" else "draft-saving"),
        )
    }
    HorizontalDivider()
    val enabled = canEdit && !state.working && InboxLimits.valid(title, description)
    val save: @Composable (Modifier) -> Unit = { buttonModifier ->
        Button(onClick = { applyQuick(); onSave() }, enabled = enabled, modifier = buttonModifier.testTag("save")) { Text(stringResource(R.string.save)) }
    }
    val footerModifier = Modifier.onSizeChanged { onFooterHeight(with(density) { it.height.toDp() }) }.padding(horizontal = 16.dp, vertical = 10.dp)
    if (onSplit != null) ActionPair(footerModifier.testTag("editor-actions"),
        secondary = { buttonModifier ->
            OutlinedButton(onClick = { applyQuick(); onSplit() }, enabled = enabled, modifier = buttonModifier.testTag("editor-split")) {
                Text(stringResource(R.string.split_save_first), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }, primary = save)
    else save(footerModifier.fillMaxWidth().heightIn(min = 48.dp))
    }
}

/** Shows what will leave the typed line before it does. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun QuickFound(date: java.time.LocalDate?, quick: QuickEntry, zone: java.time.ZoneId, onKeep: () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().testTag("quick-found").semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (date != null) {
            val day = dateText(date, java.time.LocalDate.now(zone))
            Badge(if (quick.time == null) day else zoned("$day ${quick.time}", zone.id),
                tone = Tone.TONAL, icon = R.drawable.ic_calendar)
            TextButton(onClick = onKeep, modifier = Modifier.testTag("quick-keep")) { Text(stringResource(R.string.quick_keep)) }
        }
        quick.links.forEach { Badge(fi.bundo.data.TaskLink(it).label, tone = Tone.TONAL, icon = R.drawable.ic_external_link) }
    }
}

/** Silent until the limit is near. */
private fun fieldCount(value: String, limit: Int): (@Composable () -> Unit)? {
    val length = InboxLimits.length(value)
    return if (length < limit * 0.9) null else ({
        Text(if (length > limit) stringResource(R.string.too_long, limit) else stringResource(R.string.character_count, length, limit))
    })
}

@Composable
internal fun TaskDetail(
    task: InboxTask, nextStep: String, onEdit: (String) -> Unit, state: InboxUiState, onRetry: () -> Unit, modifier: Modifier, localOnly: Boolean,
    place: String? = null,
    controls: (@Composable (String, TaskDetailSection, (String) -> Unit, () -> Unit) -> Unit)? = null,
    editable: Boolean = true,
    onOpenTask: (String) -> Unit = {},
    onBack: () -> Unit = {},
    onFooterHeight: (androidx.compose.ui.unit.Dp) -> Unit = {},
) {
    var menu by remember(task.id) { mutableStateOf(false) }
    var original by rememberSaveable(task.id) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val brief = TaskBrief.parse(task.description)
    val links = TaskBrief.linksIn(task.description)
    val canEdit = editable && !state.working
    LaunchedEffect(task.id) { scroll.scrollTo(0) }
    Column(modifier.fillMaxHeight()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("back")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
            }
            Box(Modifier.weight(1f)) {
                (if (localOnly) stringResource(R.string.local_only) else place)?.let {
                    Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconAction(R.drawable.ic_pencil, stringResource(R.string.edit_task), { onEdit("title") }, Modifier.testTag("edit"), enabled = canEdit)
            Box {
                IconAction(R.drawable.ic_ellipsis_vertical, stringResource(R.string.task_actions_menu), { menu = true }, Modifier.testTag("task-menu"))
                androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                    controls?.invoke(task.id, TaskDetailSection.MENU, onOpenTask) { menu = false }
                    androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(R.string.original_text)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_history), null, Modifier.size(20.dp)) },
                        modifier = Modifier.testTag("task-menu-original"), onClick = { menu = false; original = true })
                }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(scroll).testTag("task-detail-content")) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().align(Alignment.CenterHorizontally).padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)) {
                if (state.writeFailed) ErrorNotice(R.string.open_failed, onRetry)
                Text(task.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                controls?.invoke(task.id, TaskDetailSection.STATUS, onOpenTask, {})
                if (brief.why.isNotEmpty()) DetailSection(R.string.task_why) {
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(brief.why, style = MaterialTheme.typography.bodyLarge) }
                } else if (canEdit) AddRow(stringResource(R.string.task_add_why), { onEdit("why") }, Modifier.testTag("add-why"))
                if (nextStep.isNotEmpty() || canEdit) DetailSection(R.string.task_next) {
                    NextStep(nextStep, onClick = if (canEdit) ({ onEdit("next") }) else null)
                }
                if (links.isNotEmpty()) DetailSection(R.string.task_links) {
                    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        links.forEach { LinkChip(it) }
                    }
                }
                controls?.invoke(task.id, TaskDetailSection.STEPS, onOpenTask, {})
                controls?.invoke(task.id, TaskDetailSection.HISTORY, onOpenTask, {})
            }
        }
        if (controls != null) {
            HorizontalDivider()
            Box(Modifier.fillMaxWidth().onSizeChanged { onFooterHeight(with(density) { it.height.toDp() }) }.padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center) {
                Box(Modifier.widthIn(max = 720.dp)) { controls(task.id, TaskDetailSection.FOOTER, onOpenTask, {}) }
            }
        }
    }
    if (original) androidx.compose.material3.AlertDialog(onDismissRequest = { original = false },
        title = { Text(stringResource(R.string.original_text)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(task.originalTitle)
                if (task.originalDescription.isNotEmpty()) Text(task.originalDescription)
            }
        }, confirmButton = { TextButton(onClick = { original = false }, modifier = Modifier.testTag("task-panel-close")) { Text(stringResource(R.string.back)) } })
}

@Composable
internal fun DetailSection(title: Int, content: @Composable () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) { SectionLabel(stringResource(title)); content() }

@Composable
private fun ErrorNotice(message: Int, retry: () -> Unit) {
    Column(Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(stringResource(message), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = retry, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
    }
}

@Composable
private fun Settings(modifier: Modifier, localOnly: Boolean, appearance: String, onAppearance: (String) -> Unit,
    onVoiceSettings: (() -> Unit)? = null, onWelcome: (() -> Unit)? = null, onAccount: (() -> Unit)? = null,
    onReminders: (() -> Unit)? = null, onRecovery: (() -> Unit)? = null) {
    val language = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    var choosingLanguage by rememberSaveable { mutableStateOf(false) }
    var choosingAppearance by rememberSaveable { mutableStateOf(false) }
    val appearances = listOf("system" to R.string.system_default, "light" to R.string.appearance_light, "dark" to R.string.appearance_dark)
    val choices = listOf("" to R.string.system_default, "fi" to R.string.finnish, "en" to R.string.english)
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onAccount != null) SettingsNavigationRow(stringResource(R.string.family_account), onAccount,
            Modifier.testTag("account"), icon = Icons.Outlined.Person)
        else if (onWelcome != null) SettingsNavigationRow(stringResource(R.string.welcome_setup), onWelcome,
            Modifier.testTag("welcome-settings"), icon = Icons.Outlined.Home)
        if (onVoiceSettings != null) SettingsNavigationRow(stringResource(R.string.voice_settings), onVoiceSettings,
            Modifier.testTag("voice-settings"), drawing = R.drawable.ic_mic)
        if (onReminders != null) SettingsNavigationRow(stringResource(R.string.reminders_title), onReminders,
            Modifier.testTag("settings-reminders"), icon = Icons.Outlined.Notifications)
        if (onRecovery != null) SettingsNavigationRow(stringResource(R.string.account_recovery_details), onRecovery,
            Modifier.testTag("settings-recovery"), icon = Icons.Outlined.Refresh)
        HorizontalDivider()
        Text(stringResource(R.string.this_app), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
        SettingsNavigationRow(stringResource(R.string.language), { choosingLanguage = true }, Modifier.testTag("settings-language"),
            value = stringResource(choices.firstOrNull { it.first == language }?.second ?: R.string.system_default), drawing = R.drawable.ic_languages)
        SettingsNavigationRow(stringResource(R.string.appearance), { choosingAppearance = true }, Modifier.testTag("settings-appearance"),
            value = stringResource(appearances.firstOrNull { it.first == appearance }?.second ?: R.string.system_default), drawing = R.drawable.ic_sun_moon)
        MotionPreference()
        HelpDisclosure(stringResource(R.string.about_settings)) {
            Text(stringResource(R.string.language_hint))
            Text(stringResource(R.string.motion_system_override))
            if (localOnly) Text(stringResource(R.string.local_explanation))
        }
    }
    if (choosingLanguage) androidx.compose.material3.AlertDialog(onDismissRequest = { choosingLanguage = false },
        title = { Text(stringResource(R.string.language)) },
        text = { Choices(language, choices) { choosingLanguage = false; AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it)) } },
        confirmButton = { TextButton(onClick = { choosingLanguage = false }) { Text(stringResource(R.string.back)) } })
    if (choosingAppearance) androidx.compose.material3.AlertDialog(onDismissRequest = { choosingAppearance = false },
        title = { Text(stringResource(R.string.appearance)) },
        text = { Choices(appearance, appearances) { choosingAppearance = false; onAppearance(it) } },
        confirmButton = { TextButton(onClick = { choosingAppearance = false }) { Text(stringResource(R.string.back)) } })
}

@Composable
private fun Choices(selected: String, options: List<Pair<String, Int>>, onSelect: (String) -> Unit) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (key, label) ->
            SettingChoiceRow(stringResource(label), selected == key, { onSelect(key) })
        }
    }
}

/** An empty list is good news, so Bun gets to rest. */
@Composable
internal fun QueueEmptyState(filtered: Boolean = false) {
    if (filtered) {
        Text(stringResource(R.string.queue_empty_filtered), Modifier.fillMaxWidth().padding(24.dp).testTag("queue-empty"),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp).testTag("queue-empty"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(R.drawable.bun_do), null, Modifier.size(72.dp).padding(bottom = 12.dp), tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.queue_rest), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.queue_rest_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
