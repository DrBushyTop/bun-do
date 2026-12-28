package fi.bundo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fi.bundo.BunDoApplication
import fi.bundo.R
import fi.bundo.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun SharedWorkspaceScreen(data: AccountData, selected: SharedWorkspace, appearance: String,
    onAppearance: (String) -> Unit, onAccount: () -> Unit, onWelcome: (() -> Unit)? = null,
    onReminders: (() -> Unit)? = null, onRecovery: (() -> Unit)? = null,
    openTask: fi.bundo.reminders.OpenTask? = null, onTaskOpened: () -> Unit = {}) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val repository = remember(data.lease.generation, selected.scope) {
        SharedRepository(data.database, data.lease, selected.scope, checkNotNull(data.registrationId))
    }
    val model: InboxViewModel = viewModel(key = "${data.lease.generation}/${selected.scope}", factory = viewModelFactory {
        initializer { InboxViewModel(repository, createSavedStateHandle()) }
    })
    val workspaces by remember(data) { data.database.shared().observeWorkspaces(checkNotNull(data.registrationId)) }.collectAsStateWithLifecycle(emptyList())
    var resumeCapture by rememberSaveable { mutableStateOf<String?>(null) }
    var resumeDestination by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(selected.scope, resumeCapture) {
        if (resumeCapture == selected.scope) { model.openEditor(); resumeCapture = null }
    }
    val state by model.state.collectAsStateWithLifecycle()
    val problems by repository.problems.collectAsStateWithLifecycle(emptyList())
    val current by repository.workspace.collectAsStateWithLifecycle(selected)
    val recovery by repository.recovery.collectAsStateWithLifecycle(null)
    val moves by repository.moves.collectAsStateWithLifecycle(emptyMap())
    val canonical by repository.canonical.collectAsStateWithLifecycle(emptyMap())
    // Null until this list is read for the first time, so that it is not called empty while it opens.
    val readStates by key(repository) { repository.taskStates.collectAsStateWithLifecycle(null) }
    val taskStates = readStates.orEmpty()
    val byId = taskStates.associateBy { it.getString("id") }
    val membership = current?.membership?.let(::JSONObject)
    var feedback by remember { mutableStateOf<HouseholdFeedback?>(null) }
    var completionTurn by rememberSaveable { mutableLongStateOf(0L) }
    // A page opened from a list, or from the news, leaves that list where it was.
    val places = rememberSaveableStateHolder()
    var destinations by rememberSaveable(selected.scope) { mutableStateOf(listOf("queue")) }
    val destination = destinations.last()
    fun navigate(next: String) {
        if (next != destination) destinations = if (next == "queue") listOf("queue") else destinations + next
    }
    LaunchedEffect(selected.scope, resumeDestination) {
        if (!selected.personal && resumeDestination != null) { navigate(resumeDestination!!); resumeDestination = null }
    }
    fun back() { if (destinations.size > 1) destinations = destinations.dropLast(1) }
    var reordering by remember(selected.scope) { mutableStateOf(false) }
    var journeyBusy by remember(data.lease.generation, selected.scope) { mutableStateOf(false) }
    var journeyFailed by remember(data.lease.generation, selected.scope) { mutableStateOf(false) }
    fun journey(enable: Boolean) {
        if (journeyBusy) return
        journeyBusy = true
        journeyFailed = false
        scope.launch {
            try {
                (context.applicationContext as BunDoApplication).withAccountToken(data) { token ->
                    SharedJourney.refresh(context, repository, token, enable)
                }
                SharedSyncWorker.request(context, data)
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) { journeyFailed = true }
            finally { journeyBusy = false }
        }
    }
    val adventure by repository.adventure.collectAsStateWithLifecycle(null)
    var adventureBusy by remember(data.lease.generation, selected.scope) { mutableStateOf(false) }
    var adventureFailed by remember(data.lease.generation, selected.scope) { mutableStateOf(false) }
    var adventureRefreshing by remember(data.lease.generation, selected.scope) { mutableStateOf(false) }
    var adventureRefreshFailed by remember(data.lease.generation, selected.scope) { mutableStateOf(false) }
    fun refreshAdventure(force: Boolean = false) {
        if (selected.personal || current == null || current?.blocked != null || recovery != null || adventureRefreshing || adventureBusy) return
        if (!force && SharedAdventure.fresh(current!!)) return
        adventureRefreshing = true; adventureRefreshFailed = false
        scope.launch {
            try { (context.applicationContext as BunDoApplication).withAccountToken(data) { token ->
                SharedAdventure.send(context, repository, token, JSONObject().put("action", "visit").put("force", force))
            } } catch (error: CancellationException) { throw error }
            catch (_: Exception) { adventureRefreshFailed = true }
            finally { adventureRefreshing = false }
        }
    }
    fun adventureAction(action: JSONObject) {
        if (action.optString("action") == "visit") { refreshAdventure(action.optBoolean("force")); return }
        if (adventureBusy) return
        adventureBusy = true; adventureFailed = false; adventureRefreshFailed = false
        scope.launch {
            try { (context.applicationContext as BunDoApplication).withAccountToken(data) { token ->
                SharedAdventure.send(context, repository, token, action)
            } } catch (error: CancellationException) { throw error }
            catch (_: Exception) { adventureFailed = true }
            finally { adventureBusy = false }
        }
    }
    val creation = current?.adventureCreation?.let(GuidedCreation::read)
    var ideaTexts by rememberSaveable(data.lease.generation, selected.scope) { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(current?.blocked, recovery, current == null) {
        if (current == null || current?.blocked != null || recovery != null) ideaTexts = emptyList()
    }
    fun guidedAction(work: suspend (String) -> Unit) {
        if (adventureBusy) return
        adventureBusy = true; adventureFailed = false
        scope.launch {
            try { (context.applicationContext as BunDoApplication).withAccountToken(data) { token -> work(token) }
                SharedSyncWorker.request(context, data)
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) { adventureFailed = true }
            finally { adventureBusy = false }
        }
    }
    LaunchedEffect(current?.revision, creation?.stage, destination) {
        if (destination == "creator" && creation?.stage == "QUEUED")
            guidedAction { token -> GuidedAdventure.resume(context, repository, token) }
    }
    LaunchedEffect(adventure?.active?.id) {
        if (destination == "creator" && adventure?.active != null) { back(); if (destinations.last() != "adventure") navigate("adventure") }
    }
    if (destination == "adventure") AdventureVisitRefresh(selected.scope,
        adventure?.status == "RUNNING") { refreshAdventure() }
    var history by rememberSaveable(selected.scope) { mutableStateOf(false) }
    var deleted by rememberSaveable(selected.scope) { mutableStateOf(false) }
    var snoozed by rememberSaveable(selected.scope) { mutableStateOf(false) }
    var dueOnly by rememberSaveable(selected.scope) { mutableStateOf(false) }
    val reminderSettings by remember(data) { data.database.reminders().observeSettings() }.collectAsState(null)
    var now by remember { mutableStateOf(java.time.Instant.now()) }
    LaunchedEffect(selected.scope) { while (true) { kotlinx.coroutines.delay(30_000); now = java.time.Instant.now() } }
    var whenId by rememberSaveable(selected.scope) { mutableStateOf<String?>(null) }
    var checklistId by rememberSaveable(selected.scope) { mutableStateOf<String?>(null) }
    var checklistDraft by remember { mutableStateOf<ChecklistDraft?>(null) }
    var dictatingSteps by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember(selected.scope) { SnackbarHostState() }
    val undoLabel = stringResource(R.string.task_undo)
    val dueIds = fi.bundo.reminders.ReminderPolicy.candidates(taskStates.map {
        ReminderCoordinator.fromProjection(selected.scope, it, reminderSettings?.dateOnlyTime ?: "09:00", emptySet())
    }, "", true, 0).filter { it.at <= now }.map { it.task.id }.toSet()
    val queueRows = taskStates.filter { it.isNull("visibilityTransferId") }.filter { if (dueOnly) it.getString("id") in dueIds
        else if (deleted) !it.isNull("deletion") &&
        (it.isNull("parentId") || byId[it.getString("parentId")]?.isNull("deletion") == true)
        else it.isNull("parentId") && it.isNull("deletion") && (it.optString("lifecycle", "OPEN") != "OPEN") == history &&
            (history || SharedChecklistActions.snoozed(it, byId, now) == snoozed) }
        .let { rows -> if (history) rows.sortedByDescending { it.optString("lifecycleAt") } else rows }
        .map(SharedProtocol::inbox)
    var imports by remember { mutableStateOf<List<RecoveryText>?>(null) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var showProblems by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // Most actions take a moment too short to see, so the page greys out only for one that takes longer.
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(busy) { if (busy) { delay(500); slow = true } else slow = false }
    // What the last failed action was about, so that only the place it was started from says so.
    var failed by remember { mutableStateOf<String?>(null) }
    var openPage by remember { mutableStateOf<String?>(null) }
    var reapply by remember { mutableStateOf<Pair<String, String>?>(null) }
    var discarding by remember { mutableStateOf<String?>(null) }
    fun run(about: String = "", action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failed = null
        scope.launch {
            try { action() }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { failed = about }
            finally { busy = false }
        }
    }
    /** For a tap whose result is already on the screen, so it must wait for the one before it instead of being lost. */
    fun runNext(action: () -> Unit) { scope.launch { snapshotFlow { busy }.first { !it }; action() } }
    var finished by remember { mutableStateOf<Pair<String, String?>?>(null) }
    /** A task being finished on its own page, as it was. The page keeps showing this until it closes. */
    var leaving by remember { mutableStateOf<JSONObject?>(null) }
    var stepTapped by remember { mutableStateOf("") }
    // The list shows only what is mine, where a new task, which nobody has taken, does not appear.
    var onlyMine by remember { mutableStateOf(false) }
    var added by remember(selected.scope) { mutableStateOf<String?>(null) }
    var audienceMenu by remember { mutableStateOf(false) }
    var visibilityPreview by remember(selected.scope) { mutableStateOf<VisibilityPreview?>(null) }
    var visibilityError by remember(selected.scope) { mutableStateOf<String?>(null) }
    var pendingVisibility by remember(selected.scope) { mutableStateOf<List<JSONObject>>(emptyList()) }
    fun refreshVisibility() = run {
        (context.applicationContext as BunDoApplication).withAccountToken(data) { token ->
            pendingVisibility = SharedVisibility.pending(data, token)
        }
    }
    var chooseShareTarget by remember(selected.scope) { mutableStateOf<String?>(null) }
    val households = workspaces.filter { !it.personal && it.blocked == null }
    fun switchAudience(target: SharedWorkspace, editing: Boolean) {
        val change = { run {
            if (editing) {
                try { data.moveCaptureDraft(selected.scope, target); resumeCapture = target.scope }
                catch (error: CancellationException) { throw error }
                catch (_: IllegalStateException) { visibilityError = "DRAFT_CONFLICT"; return@run }
            }
            data.selectHousehold(target.workspaceId, target.epoch, target.name, target.personal)
        } }
        if (editing) model.closeEditor(false, onClosed = change) else change()
    }
    fun privateAudience(editing: Boolean) {
        if (editing) model.closeEditor(false, onClosed = { run {
            val target = data.personalWorkspace()
            try { data.moveCaptureDraft(selected.scope, target) }
            catch (error: CancellationException) { throw error }
            catch (_: IllegalStateException) { visibilityError = "DRAFT_CONFLICT"; return@run }
            resumeCapture = target.scope
            data.selectHousehold(target.workspaceId, target.epoch, target.name, true)
        } })
        else run {
            val target = data.personalWorkspace()
            data.selectHousehold(target.workspaceId, target.epoch, target.name, true)
        }
    }
    fun previewVisibility(id: String, target: SharedWorkspace) = run("task:$id") {
        visibilityError = null
        try { visibilityPreview = repository.visibilityPreview(id, target) }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { visibilityError = "SYNC_FIRST"; SharedSyncWorker.request(context, data) }
    }
    fun selectDestination(next: String) {
        if (selected.personal && next != "queue") {
            val home = households.firstOrNull()
            if (home == null) onAccount() else { resumeDestination = next; switchAudience(home, false) }
        } else {
            // Choosing a tab starts it from the top. Coming back to it does not.
            if (next != destination) places.removeState(next)
            navigate(next)
        }
    }
    @Composable fun Audience(editing: Boolean = false) {
        Box {
            TextButton(onClick = { if (!busy && !state.working) audienceMenu = true }, enabled = !slow && !reordering,
                modifier = Modifier.widthIn(max = if (editing) 200.dp else Dp.Unspecified).testTag("task-audience")) {
                androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(if (selected.personal) R.drawable.ic_lock else R.drawable.ic_users), null,
                    Modifier.padding(end = 6.dp).size(16.dp))
                Text(if (selected.personal) stringResource(R.string.visibility_only_me) else selected.name,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                androidx.compose.material3.Icon(lineIcon(R.drawable.ic_chevron_down), null, Modifier.size(16.dp))
            }
            DropdownMenu(audienceMenu, { audienceMenu = false }) {
                if (!editing) MenuChoice(stringResource(R.string.shared_local), false, "shared-local") {
                    audienceMenu = false
                    run { data.selectHousehold(null) }
                }
                MenuChoice(stringResource(R.string.visibility_only_me), selected.personal, "audience-private") {
                    audienceMenu = false
                    if (!selected.personal) privateAudience(editing)
                }
                households.forEach { home -> MenuChoice(home.name, home.scope == selected.scope, "audience-household") {
                    audienceMenu = false
                    if (home.scope != selected.scope) switchAudience(home, editing)
                } }
            }
        }
    }

    fun act(action: SharedTaskAction) {
        val taskId = JSONObject(action.displayed).getString("id")
        val freed = action.kind == "SetSnooze" && JSONObject(action.displayed).let { listOf(it) + SharedChecklistActions.childIds(it).mapNotNull(byId::get) }
            .any { taskClaimant(it, membership) != null }
        run("task:$taskId") {
            if (action.kind in listOf("CompleteTask", "CancelTask") && openPage == taskId) leaving = JSONObject(action.displayed)
            val sequence = try {
                repository.act(action.kind, action.displayed, action.confirmedClaimant, action.after, action.before, action.until, expectedOrder = action.expectedOrder)
            } catch (error: Exception) { leaving = null; throw error }
            SharedSyncWorker.request(context, data)
            val message = when (action.kind) {
                // A deleted task stays on its page, which says so and offers to restore it.
                "CompleteTask" -> resources.getString(R.string.feedback_completed)
                "CancelTask" -> resources.getString(R.string.task_cancelled_short)
                "SetSnooze" -> java.time.ZoneId.of(membership?.optString("timeZoneId", "Europe/Helsinki") ?: "Europe/Helsinki").let { zone ->
                    resources.getString(R.string.detail_snooze_until, zoned(momentText(context, resources.configuration.locales[0], java.time.Instant.parse(action.until), zone), zone.id)) }
                "MoveTask" -> {
                    val order = repository.taskStates.first().filter { it.isNull("parentId") && it.isNull("deletion") && it.optString("lifecycle", "OPEN") == "OPEN" }
                    resources.getString(R.string.queue_position, order.indexOfFirst { it.getString("id") == taskId } + 1, order.size)
                }
                else -> null
            }
            // There is nothing left to do on its page.
            leaving?.let { finished = taskId to it.nullableString("parentId") }
            if (message != null) scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                feedback = if (action.kind == "CompleteTask") HouseholdFeedback(++completionTurn, "complete") else null
                // Whoever had the task, or a step of it, no longer has it. That does not come back, so this is not called undoing.
                val undoName = if (freed) resources.getString(R.string.when_show_now) else undoLabel
                val undo = action.kind in listOf("CompleteTask", "CancelTask", "SetSnooze")
                if (snackbar.showSnackbar(message, if (undo) undoName else null, withDismissAction = true,
                        duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                    snapshotFlow { busy }.first { !it }
                    run("task:$taskId") {
                        when (action.kind) {
                            "CompleteTask" -> repository.undoCompletion(taskId, sequence)
                            // These two have plain opposites, applied to the task as it is now.
                            else -> repository.taskStates.first().find { it.getString("id") == taskId }?.let {
                                if (action.kind == "CancelTask") repository.act("ReopenTask", it.toString()) else repository.undoSnooze(it.toString(), JSONObject(action.displayed).nullableString("snoozedUntil"))
                            }
                        }
                        SharedSyncWorker.request(context, data)
                    }
                }
            }
        }
    }
    fun openWhen(id: String) { failed = null; whenId = id }
    fun changeRepeat(displayed: String, blueprint: String?, about: String = "repeat:${JSONObject(displayed).getString("id")}", onSaved: () -> Unit = {}) = run(about) {
        repository.changeRepeat(displayed, blueprint) {
            (context.applicationContext as BunDoApplication).withAccountToken(data) { token ->
                SharedRepeatSetup.checkConnection(context, repository, token)
            }
        }
        onSaved()
        SharedSyncWorker.request(context, data)
    }
    LaunchedEffect(checklistId) {
        try { checklistDraft = checklistId?.let { repository.checklistDraft(it) } }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { failed = "task:$checklistId"; checklistId = null }
    }
    LaunchedEffect(selected.scope, current?.nextSequence) { SharedSyncWorker.request(context, data) }
    LaunchedEffect(current?.blocked) {
        if (current?.blocked == "FORBIDDEN") {
            model.hide()
            checklistId = null
            checklistDraft = null
            dictatingSteps = false
            reapply = null
            discarding = null
        }
    }
    DisposableEffect(owner, data.lease.generation, selected.scope) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) SharedSyncWorker.request(context, data)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); if (!data.lease.active) model.hide() }
    }
    val artworkLoader: suspend (AdventureChoice, Boolean) -> ArtworkResult = remember(data.lease.generation, selected.scope) {
        { choice, retry -> AdventureArtworkClient.load(context, repository, data, choice, retry) }
    }
    CompositionLocalProvider(LocalAdventureArtwork provides artworkLoader) {
    InboxApp(state, model, appearance, onAppearance, voice = data.voice, voiceTarget = VoiceTarget(selected.scope), onAccount = onAccount, onWelcome = onWelcome, onReminders = onReminders, onRecovery = onRecovery, queueTitle = if (selected.personal) stringResource(R.string.visibility_only_me) else selected.name, queuePrivate = selected.personal, captureAudience = { Audience(true) }, onHomeBack = ::back,
        nextStep = { task -> byId[task.id].let { if (it == null) TaskBrief.parse(task.description).next else sharedNextStep(it, byId) } },
        finishedTask = finished, onFinishedShown = { finished = null; leaving = null },
        openTask = openTask?.id?.takeIf { openTask.scope == selected.scope }, onTaskOpened = { if (openTask?.move == true) openWhen(openTask.id); onTaskOpened() },
        queueNavigation = { SharedHouseholdNavigation(if (destination in listOf("journey", "adventure", "creator")) "together" else destination) { selectDestination(it) } },
        queueSideNavigation = { SharedHouseholdNavigation(if (destination in listOf("journey", "adventure", "creator")) "together" else destination, rail = true) { selectDestination(it) } },
        queueContent = if (destination != "queue") ({ onOpen -> places.SaveableStateProvider(destination) {
            val progress = current?.progress?.takeIf { current?.blocked == null && recovery == null }
            if (destination == "lists") SharedListsScreen(repository, current, byId,
                current != null && current?.blocked == null && recovery == null && !busy,
                { id -> SharedSyncWorker.request(context, data); onOpen(id) }, ::act) { command, retry ->
                    (context.applicationContext as BunDoApplication).withAccountToken(data) { token -> SharedLists.send(repository, token, command, retry) }
                }
            else if (destination == "creator") GuidedAdventureScreen(creation, adventure?.creation, adventureBusy, adventureFailed, byId,
                current != null && current?.blocked == null && recovery == null && adventure?.active == null,
                { outcome, minutes -> guidedAction { token -> GuidedAdventure.plan(context, repository, token, outcome, minutes) } },
                { draft -> guidedAction { token -> repository.approveGuidedCreation(draft); GuidedAdventure.resume(context, repository, token) } },
                { guidedAction { token -> GuidedAdventure.resume(context, repository, token) } },
                { scope.launch { repository.discardGuidedReview() } },
                { guidedAction { token ->
                    val pending = checkNotNull(adventure?.creation)
                    SharedAdventure.send(context, repository, token, JSONObject().put("action", "cancelCreation").put("creationId", pending.getString("id")).put("confirmed", true))
                    // The shared reservation is gone; any already queued tasks remain ordinary tasks.
                    repository.clearCancelledGuidedCreation(pending.getString("id"))
                } }, ::back, voice = data.voice, voiceTarget = VoiceTarget(selected.scope), ideas = if (current != null && current?.blocked == null && recovery == null) ideaTexts else emptyList(),
                onIdeas = {
                    val language = resources.configuration.locales[0].language.takeIf { it == "fi" } ?: "en"
                    guidedAction { token -> ideaTexts = GuidedAdventure.ideas(repository, token, language) }
                })
            else if (destination == "adventure") SharedAdventureScreen(adventure?.takeIf { recovery == null && current?.blocked == null },
                adventureBusy, adventureFailed, current != null && current?.blocked == null && recovery == null,
                byId, ::adventureAction, onOpen, ::back, { repository.acknowledgeAdventure(it, false) }, { navigate("creator") }, { navigate("queue"); model.openEditor() },
                refreshing = adventureRefreshing, refreshFailed = adventureRefreshFailed, onRefresh = { refreshAdventure(true) })
            else if (destination == "journey") SharedJourneyScreen(progress, journeyBusy, journeyFailed,
                current != null && current?.blocked == null && recovery == null, { journey(false) }, ::back)
            else SharedProgressScreen(progress, destination == "activity", byId, membership,
                { journey(false) }, onOpen, { navigate("journey") }, { navigate("adventure") }, { navigate("queue") }, refreshing = journeyBusy, failed = journeyFailed, allowed = current != null && current?.blocked == null && recovery == null,
                unavailable = if (current?.blocked != null) R.string.shared_access_lost else if (recovery != null) R.string.shared_rebuilding else null)
        } }) else null,
        canEdit = current?.blocked == null, queueTasks = queueRows,
        canEditTask = { id -> byId[id]?.isNull("deletion") == true },
        snackbarHost = { HouseholdSnackbar(snackbar, feedback) },
        onTaskSaved = { id, created -> if (created) run {
            feedback = HouseholdFeedback(System.nanoTime(), "file")
            snackbar.currentSnackbarData?.dismiss()
            val task = repository.taskStates.first().find { it.getString("id") == id }
            val inView = destination == "queue" && !dueOnly && !deleted && !history && !snoozed && !onlyMine
            val message = if (task == null || !inView) resources.getString(R.string.detail_saved) else {
                added = id
                val today = java.time.LocalDate.now(java.time.ZoneId.of(membership?.optString("timeZoneId", "Europe/Helsinki") ?: "Europe/Helsinki"))
                resources.getString(R.string.detail_saved_under, resources.getString(
                    TaskGroup.of(task.optJSONObject("due")?.let { dueDate(it, today) }, task.optBoolean("urgent"), id in dueIds, today).title))
            }
            scope.launch {
                if (snackbar.showSnackbar(message, undoLabel, withDismissAction = true,
                        duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                    snapshotFlow { busy }.first { !it }
                    run {
                        repository.undoCapture(id)
                        SharedSyncWorker.request(context, data)
                    }
                }
            }
        } },
        taskControls = { id, section, onOpen, closeMenu -> (leaving?.takeIf { it.getString("id") == id } ?: byId[id])?.let { task ->
            if (section == TaskDetailSection.STATUS) DisposableEffect(id) {
                openPage = id
                onDispose { if (openPage == id) openPage = null; if (failed == "task:$id") failed = null }
            }
            val ready = !slow && current?.blocked == null && recovery == null
            if (section == TaskDetailSection.STEPS) SharedChecklist(task, byId, membership, ready, onOpen, { checklistId = id },
                // Steps are often ticked one after another. The same step tapped twice is still one tap.
                { step -> if (!busy || step.displayed != stepTapped) { stepTapped = step.displayed; runNext { act(step) } } },
                offerSplit = (moves[id] ?: 0) < fi.bundo.reminders.DECISION_MOVES)
            if (section == TaskDetailSection.HISTORY) SharedTaskHistory(task, membership, current?.progress?.takeIf { current?.blocked == null })
            SharedTaskControls(task, taskStates, membership, ready, failed == "task:$id" && whenId == null, { action -> closeMenu(); act(action) }, section,
                moves = moves[id] ?: 0, onWhen = { openWhen(id) }, onSplit = { checklistId = id }, onOpen = onOpen)
            // A repeat is stopped on its open task. A finished one offers the same for the task that came after it.
            if (section == TaskDetailSection.MENU && task.isNull("deletion") && task.optString("lifecycle", "OPEN") != "OPEN")
                task.optJSONObject("repeat")?.optString("id")?.ifEmpty { null }?.let { repeat -> taskStates.find {
                    val other = it.optJSONObject("repeat")
                    it.optString("lifecycle", "OPEN") == "OPEN" && it.isNull("deletion") && !it.optBoolean("repeatPending") &&
                        other?.optString("id") == repeat && other.optBoolean("active")
                } }?.let { next -> MenuAction(R.string.repeat_stop, R.drawable.ic_repeat, "repeat-stop", ready) { closeMenu(); changeRepeat(next.toString(), null, "task:$id") } }
            if (section == TaskDetailSection.MENU && task.isNull("parentId") && task.isNull("deletion") &&
                task.optJSONObject("creation")?.optString("actorId") == membership?.optString("me")) {
                MenuAction(if (selected.personal) R.string.visibility_share else R.string.visibility_make_private,
                    if (selected.personal) R.drawable.ic_users else R.drawable.ic_lock, "task-change-visibility", ready) {
                    closeMenu()
                    if (selected.personal) {
                        if (households.size == 1) previewVisibility(id, households.single()) else chooseShareTarget = id
                    } else run("task:$id") {
                        val target = data.personalWorkspace()
                        try { visibilityPreview = repository.visibilityPreview(id, target); visibilityError = null }
                        catch (error: CancellationException) { throw error }
                        catch (_: Exception) { visibilityError = "SYNC_FIRST"; SharedSyncWorker.request(context, data) }
                    }
                }
            }
        } },
        queueList = { onOpen, onEdit, settings -> SharedQueue(queueRows, taskStates, membership,
            !slow && current?.blocked == null && recovery == null, onOpen, { action -> if (action.kind == "CompleteTask") runNext { act(action) } else act(action) },
            onReorder = { reordering = it }, onMine = { onlyMine = it }, reveal = added, onRevealed = { added = null },
            onFullQueue = { history = false; deleted = false; snoozed = false; dueOnly = false },
            audience = { Audience() },
            personal = selected.personal, loaded = readStates != null,
            defaultView = !dueOnly && !deleted && !history && !snoozed,
            settings = settings, moves = moves, waiting = dueIds, onMove = ::openWhen, onEdit = onEdit,
            viewLabel = stringResource(when { dueOnly -> R.string.reminders_due; deleted -> R.string.task_deleted_view
                history -> R.string.task_history_view; snoozed -> R.string.task_snoozed_view; else -> R.string.queue_active }),
            viewChoices = { dismiss ->
                val chosenView = when { dueOnly -> "due"; deleted -> "deleted"; history -> "history"; snoozed -> "snoozed"; else -> "active" }
                listOf("active" to R.string.queue_active, "history" to R.string.task_history_view,
                    "deleted" to R.string.task_deleted_view, "snoozed" to R.string.task_snoozed_view,
                    "due" to R.string.reminders_due).forEach { (view, label) ->
                    MenuChoice(stringResource(label), view == chosenView, "task-$view-view") {
                        history = view == "history"; deleted = view == "deleted"; snoozed = view == "snoozed"; dueOnly = view == "due"; dismiss()
                    }
                }
            },
            moreActions = { dismiss ->
                if (selected.personal) MenuAction(R.string.visibility_pending_title, R.drawable.ic_users, "visibility-pending", !busy) { dismiss(); refreshVisibility() }
                if (!busy && current?.blocked == null) MenuAction(R.string.shared_import, R.drawable.ic_download, "shared-import") { dismiss(); run {
                    imports = (context.applicationContext as BunDoApplication).accounts.sharedImportPreview(data)
                    chosen = emptySet()
                } }
                if (current?.blocked == null) MenuAction(R.string.household_refresh, R.drawable.ic_refresh_cw, "shared-refresh") { dismiss(); SharedSyncWorker.request(context, data) }
            }, notices = {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (deleted && queueRows.isNotEmpty()) Text(stringResource(R.string.task_deleted_retention), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            recovery?.let { recovering ->
                val full = recovering.problem == "STORAGE_REQUIRED"
                ConnectionNote(stringResource(if (full) R.string.shared_storage_required
                    else if (recovering.problem != null) R.string.shared_recovery_paused else R.string.shared_rebuilding), icon = if (full) R.drawable.ic_download else R.drawable.ic_refresh_cw)
                val export: @Composable (Modifier) -> Unit = { modifier ->
                    OutlinedButton(onClick = onRecovery ?: onAccount, modifier = modifier) { Text(stringResource(R.string.shared_export_saved)) }
                }
                if (full) ActionPair(secondary = export) { modifier ->
                    OutlinedButton(onClick = { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) }, modifier = modifier) {
                        Text(stringResource(R.string.shared_manage_storage))
                    }
                } else if (recovering.problem != null) export(Modifier.fillMaxWidth())
            }
            if (current?.blocked != null) Text(stringResource(R.string.shared_access_lost),
                color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp).testTag("shared-blocked"))
            if (problems.isNotEmpty()) OutlinedButton(onClick = { showProblems = true },
                modifier = Modifier.fillMaxWidth().testTag("shared-recovery")) {
                Text(stringResource(R.string.shared_review, problems.size))
            }
            if (whenId == null && failed?.let { it.isEmpty() || it.startsWith("task:") && it != "task:$openPage" } == true)
                Text(stringResource(R.string.shared_action_failed), color = MaterialTheme.colorScheme.error)
        }
    }) })
    whenId?.let { id -> byId[id] }?.takeIf { it.isNull("deletion") && current?.blocked == null }?.let { task ->
        val id = task.getString("id")
        val shown = SharedTaskDetails.values(task, current ?: selected).toString()
        SharedWhenSheet(task, shown, membership,
            !slow && recovery == null, onDetails = { details, moved -> runNext { run("task:$id") {
                    val day = JSONObject(details).optJSONObject("due")
                    repository.changeDue(id, shown, details)
                    SharedSyncWorker.request(context, data)
                    if (moved && day != null && day.toString() != JSONObject(shown).getJSONObject("due").toString()) scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        feedback = null
                        if (snackbar.showSnackbar(resources.getString(R.string.when_moved, movedTo(resources, day)), undoLabel, withDismissAction = true,
                                duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                            snapshotFlow { busy }.first { !it }
                            run("task:$id") {
                                repository.undoDue(id, details, shown)
                                SharedSyncWorker.request(context, data)
                            }
                        }
                    }
                } }
            }, onAction = { runNext { act(it) } }, onRepeat = { displayed, blueprint, saved -> changeRepeat(displayed, blueprint, onSaved = saved) },
            claimedSteps = SharedChecklistActions.childIds(task).mapNotNull(byId::get).any { taskClaimant(it, membership) != null },
            failed = failed == "task:$id", repeatFailed = failed == "repeat:$id", onClosed = { whenId = null }, onDismiss = { whenId = null; failed = null })
    }
    if (pendingVisibility.isNotEmpty()) BunDialog(stringResource(R.string.visibility_pending_title), { pendingVisibility = emptyList() }, closable = !busy, enabled = !busy,
        close = R.string.close, action = stringResource(R.string.household_refresh), onAction = { run("visibility") {
            (context.applicationContext as BunDoApplication).withAccountToken(data) { token ->
                SharedVisibility.retry(data, token)
                pendingVisibility = SharedVisibility.pending(data, token)
            }
            SharedSyncWorker.request(context, data)
        } }) {
        Text(stringResource(R.string.visibility_pending))
        pendingVisibility.forEach { journal ->
            val request = journal.getJSONObject("request")
            val tasks = journal.getJSONObject("content").getJSONArray("tasks")
            for (index in 0 until tasks.length()) VisibilityTaskSummary(tasks.getJSONObject(index))
            if (request.getString("source") == selected.workspaceId) OutlinedButton(enabled = !busy, onClick = { run("visibility") {
                (context.applicationContext as BunDoApplication).withAccountToken(data) { token ->
                    val code = SharedVisibility.cancel(data, token, request.getString("id"))
                    if (code == "ACCEPTED") visibilityError = "ALREADY_SHARED"
                    pendingVisibility = SharedVisibility.pending(data, token)
                }
                SharedSyncWorker.request(context, data)
            } }) { Text(stringResource(R.string.visibility_keep_private)) }
        }
        if (failed == "visibility") Text(stringResource(R.string.shared_action_failed), color = MaterialTheme.colorScheme.error)
    }
    chooseShareTarget?.let { id ->
        BunDialog(stringResource(R.string.visibility_share), { chooseShareTarget = null }, close = R.string.voice_cancel) {
            if (households.isEmpty()) Text(stringResource(R.string.visibility_no_household))
            Column { households.forEach { home -> SettingsNavigationRow(home.name, { chooseShareTarget = null; previewVisibility(id, home) }) } }
        }
    }
    visibilityPreview?.let { preview ->
        val change = stringResource(if (preview.target.personal) R.string.visibility_make_private else R.string.visibility_share)
        BunDialog(change, { visibilityPreview = null }, closable = !busy, enabled = !busy, action = change, onAction = { run("visibility") {
            try {
                val code = (context.applicationContext as BunDoApplication).withAccountToken(data) { token ->
                    SharedVisibility.send(context, data, repository, preview, token)
                }
                if (code == "ACCEPTED") { visibilityPreview = null; visibilityError = null }
                else visibilityError = code
            } catch (error: CancellationException) { throw error }
            catch (error: fi.bundo.household.HouseholdFailure) { visibilityError = error.code }
            catch (_: Exception) { visibilityError = "PENDING" }
        } }) {
            Text(if (preview.target.personal) stringResource(R.string.visibility_private_warning) else stringResource(R.string.visibility_share_warning, preview.target.name))
            preview.tasks.filter { it.isNull("deletion") }.forEach { task ->
                VisibilityTaskSummary(task)
            }
            preview.tasks.first().optJSONObject("repeat")?.takeIf { it.optBoolean("active") }?.let { repeat ->
                Text(stringResource(R.string.visibility_repeat_warning))
                Text(repeat.getString("title"))
                repeat.nullableString("description")?.let { Text(it) }
            }
            if (visibilityError != null || failed == "visibility") Text(stringResource(visibilityMessage(visibilityError)), color = MaterialTheme.colorScheme.error)
        }
    }
    if (visibilityPreview == null && visibilityError != null) BunDialog(stringResource(R.string.task_title), { visibilityError = null }) {
        Text(stringResource(visibilityMessage(visibilityError)))
    }
    checklistDraft?.takeUnless { dictatingSteps || current?.blocked != null }?.let { draft -> ChecklistEditor(draft, busy || current?.blocked != null, failed == "checklist",
        repository::saveChecklistDraft,
        onSave = { latest -> run("checklist") {
            repository.saveChecklistDraft(latest)
            repository.commitChecklist(latest.taskId)
            checklistId = null; checklistDraft = null
            SharedSyncWorker.request(context, data)
        } },
        onClose = { latest -> run("checklist") { repository.saveChecklistDraft(latest); checklistId = null; checklistDraft = null } },
        request = byId[draft.taskId]?.optJSONObject("cleanup"),
        canGenerate = byId[draft.taskId]?.let { !it.optBoolean("isChecklist") && it.isNull("parentId") && it.isNull("deletion") && it.optString("lifecycle", "OPEN") == "OPEN" } == true,
        onGenerate = { latest -> run("checklist") { repository.requestSplit(latest); SharedSyncWorker.request(context, data) } },
        onAdopt = { run("checklist") { checklistDraft = repository.adoptSplit(draft.taskId) } },
        onManual = { latest -> run("checklist") { checklistDraft = repository.manualChecklist(latest) } },
        onCancel = { latest -> run("checklist") {
            repository.saveChecklistDraft(latest)
            repository.act("CancelCleanup", checkNotNull(byId[draft.taskId]).toString())
            SharedSyncWorker.request(context, data)
        } },
        onDictate = { latest -> run("checklist") { repository.saveChecklistDraft(latest); data.voice.closeReview(); data.voice.acknowledgeSaved(); dictatingSteps = true } }) }
    if (dictatingSteps && checklistId != null && current?.blocked == null) VoiceSheet(data.voice,
        onDismiss = { dictatingSteps = false }, onType = { dictatingSteps = false },
        onSaved = { run("checklist") { dictatingSteps = false; checklistDraft = repository.checklistDraft(checkNotNull(checklistId)) } },
        target = VoiceTarget(selected.scope, checkNotNull(checklistId)), autoStart = true)
    imports?.let { texts ->
        BunDialog(stringResource(R.string.shared_import), { imports = null }, closable = !busy, enabled = !busy && chosen.isNotEmpty(),
            action = if (texts.isEmpty()) null else stringResource(R.string.shared_copy), onAction = { run("import") {
                for (text in texts.filter { it.source in chosen }) {
                    repository.copyText(text.title, text.description, text.capturedAt, text.captureContext)
                    chosen = chosen - text.source
                }
                imports = null
                SharedSyncWorker.request(context, data)
            } }) {
            Text(stringResource(R.string.shared_import_explanation))
            if (failed == "import") Text(stringResource(R.string.shared_copy_failed), color = MaterialTheme.colorScheme.error)
            for (text in texts) Row {
                Checkbox(checked = text.source in chosen, enabled = !busy, onCheckedChange = { checked ->
                    chosen = if (checked) chosen + text.source else chosen - text.source
                })
                Text(text.title, Modifier.padding(top = 14.dp))
            }
            if (texts.isEmpty()) Text(stringResource(R.string.shared_no_local))
        }
    }
    val recoveryFailed: (@Composable () -> Unit)? = if (failed != "recovery") null else ({
        Text(stringResource(R.string.shared_action_failed), color = MaterialTheme.colorScheme.error) })
    if (showProblems && reapply == null && discarding == null) BunDialog(stringResource(R.string.shared_review, problems.size), { showProblems = false; failed = null }, closable = !busy, status = recoveryFailed) {
        Text(stringResource(R.string.shared_recovery_explanation))
        problems.forEachIndexed { index, intent ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(stringResource(when (intent.problem) {
                "REPEAT_CONFLICT", "REPEAT_MOVED", "REPEAT_OPEN_CONFLICT", "REPEAT_UNAVAILABLE" -> R.string.repeat_conflict
                "CLAIM_CONFLICT", "ALREADY_CLAIMED", "CLAIM_CONFIRMATION_REQUIRED", "CLAIM_NOT_YOURS" -> R.string.task_claim_conflict
                "LIFECYCLE_CONFLICT", "HIERARCHY_CONFLICT", "ORDER_CONFLICT", "SUBTREE_CONFLICT", "SNOOZE_CONFLICT", "TASK_SNOOZED", "PARENT_UNAVAILABLE", "CHECKLIST_ROOT", "CHECKLIST_DERIVED", "TASK_NOT_OPEN", "TASK_NOT_DELETED" -> R.string.task_state_conflict
                "TASK_DELETED", "TASK_PURGING" -> R.string.task_deleted_conflict
                "FIELD_CONFLICT", "DELETION_CONFLICT" -> R.string.shared_conflict_reason
                "TASK_LIMIT", "CHECKLIST_LIMIT" -> R.string.shared_limit_reason
                "BLOCKED_DEPENDENCY" -> R.string.shared_dependency_reason
                else -> R.string.shared_preserved_reason
            }))
            val shared = canonical[intent.taskId]?.let(::JSONObject)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SectionLabel(stringResource(R.string.shared_mine))
                Text(intent.title, style = MaterialTheme.typography.titleSmall)
                if (intent.taskAction != null) Text(stringResource(taskActionLabel(intent.kind)))
                if (!intent.description.isNullOrEmpty()) Text(intent.description)
                intent.details?.let(::JSONObject)?.let { detail ->
                    detail.optJSONObject("due")?.let { Text(dueLabel(it)) }
                    if (detail.has("due") && detail.isNull("due")) Text(stringResource(R.string.detail_no_due))
                    if (detail.has("urgent")) Text(stringResource(if (detail.getBoolean("urgent")) R.string.detail_urgent else R.string.detail_not_urgent))
                }
            }
            if (shared != null) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SectionLabel(stringResource(R.string.shared_theirs))
                Text(shared.getString("title"), style = MaterialTheme.typography.titleSmall)
                shared.nullableString("description")?.let { Text(it) }
                SharedTaskSummary(shared, membership)
            } else Text(stringResource(R.string.shared_missing))
            // Each edit has one filled way on. The rest are equally wide below it.
            val terminal = intent.status in listOf("REJECTED", "BLOCKED_DEPENDENCY", "QUARANTINED")
            val deleted = shared == null || !shared.isNull("deletion")
            val mine = !deleted && intent.kind == "EditTask" && terminal
            val copies = intent.taskAction == null || intent.kind in SharedChecklistActions.splitKinds || deleted
            val wide = Modifier.fillMaxWidth().heightIn(min = 44.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mine) Button(enabled = !busy && current?.blocked == null && recovery == null, modifier = wide,
                    onClick = { reapply = intent.sequence to shared.toString() }) { Text(stringResource(R.string.shared_reapply)) }
                val copy: () -> Unit = { run("recovery") {
                    repository.copyText(intent.title, intent.description.orEmpty())
                    showProblems = false
                    SharedSyncWorker.request(context, data)
                } }
                val canCopy = !busy && current?.blocked == null && terminal
                if (copies && !mine) Button(copy, wide, canCopy) { Text(stringResource(R.string.shared_copy_new)) }
                else if (copies) OutlinedButton(copy, wide, canCopy) { Text(stringResource(R.string.shared_copy_new)) }
                if (terminal) OutlinedButton({ discarding = intent.sequence }, wide.testTag("recovery-discard"), !busy, danger = true) { Text(stringResource(R.string.shared_dismiss)) }
            }
        }
    }
    discarding?.let { sequence ->
        BunDialog(stringResource(R.string.shared_dismiss), { discarding = null; failed = null }, closable = !busy, enabled = !busy, status = recoveryFailed, danger = true,
            action = stringResource(R.string.shared_dismiss_confirm), actionTag = "recovery-confirm-discard",
            onAction = { run("recovery") { repository.dismiss(sequence); discarding = null } }) { Text(stringResource(R.string.voice_discard_confirm)) }
    }
    reapply?.let { confirmation ->
        BunDialog(stringResource(R.string.shared_reapply), { reapply = null; failed = null }, closable = !busy, enabled = !busy, status = recoveryFailed,
            action = stringResource(R.string.shared_replace), onAction = { run("recovery") {
            repository.reapply(confirmation.first, confirmation.second)
            reapply = null
            SharedSyncWorker.request(context, data)
        } }) { Text(stringResource(R.string.shared_reapply_confirm, JSONObject(confirmation.second).getString("title"))) }
    }
}
}

private fun movedTo(resources: android.content.res.Resources, due: JSONObject): String = java.time.LocalDate.parse(due.getString("localDate"))
    .format(java.time.format.DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEEdMMM"),
        resources.configuration.locales[0]))

private fun visibilityMessage(code: String?): Int = when (code) {
    "ALREADY_SHARED" -> R.string.visibility_already_shared
    "DRAFT_CONFLICT" -> R.string.visibility_draft_conflict
    "ADVENTURE_ACTIVE" -> R.string.visibility_adventure
    "NOT_CREATOR" -> R.string.visibility_creator
    "SOURCE_CHANGED", "SYNC_FIRST" -> R.string.visibility_sync_first
    "REPEAT_MOVED" -> R.string.visibility_repeat_moved
    else -> R.string.visibility_pending
}
