package fi.bundo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import fi.bundo.R
import fi.bundo.data.InboxTask
import fi.bundo.data.SharedProtocol
import fi.bundo.data.TaskBrief
import fi.bundo.data.nullableString
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Move buttons commit immediately. Only the current drag is a cancellable preview. */
@Composable
internal fun SharedQueue(
    rows: List<InboxTask>, ordered: List<JSONObject>, membership: JSONObject?, enabled: Boolean,
    onOpen: (String) -> Unit, onAction: (SharedTaskAction) -> Unit, onFullQueue: () -> Unit,
    audience: @Composable () -> Unit,
    viewChoices: @Composable (() -> Unit) -> Unit,
    moreActions: @Composable (() -> Unit) -> Unit,
    viewLabel: String,
    defaultView: Boolean,
    personal: Boolean,
    notices: @Composable () -> Unit,
    settings: @Composable () -> Unit,
    moves: Map<String, Int> = emptyMap(),
    /** Tasks whose reminder time has come. They lead the day until handled, whatever happened to the notification. */
    waiting: Set<String> = emptySet(),
    onMove: (String) -> Unit = {},
    onEdit: (String, String) -> Unit = { _, _ -> },
    onReorder: (Boolean) -> Unit = {},
) {
    val resources = LocalResources.current
    val compact = shortWorldWindow()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val byId = ordered.associateBy { it.getString("id") }
    val full = ordered.filter { it.isNull("parentId") && it.isNull("deletion") && it.optString("lifecycle", "OPEN") == "OPEN" }
    val fullIds = full.map { it.getString("id") }
    var filter by rememberSaveable { mutableStateOf("all") }
    var menu by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var reorder by rememberSaveable { mutableStateOf(false) }
    val reportReorder by rememberUpdatedState(onReorder)
    LaunchedEffect(reorder) { reportReorder(reorder) }
    DisposableEffect(Unit) { onDispose { reportReorder(false) } }
    var dragId by remember { mutableStateOf<String?>(null) }
    var basis by remember { mutableStateOf<List<String>>(emptyList()) }
    var preview by remember { mutableStateOf<List<String>?>(null) }
    var displayed by remember { mutableStateOf("") }
    var dragY by remember { mutableFloatStateOf(0f) }
    var announcement by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf<SharedTaskAction?>(null) }
    fun cancelDrag() { dragId = null; preview = null; displayed = "" }
    fun finishMode() { cancelDrag(); reorder = false }
    BackHandler(reorder) { if (dragId != null) cancelDrag() else finishMode() }
    LaunchedEffect(fullIds) {
        if (dragId != null && fullIds != basis) {
            cancelDrag()
            announcement = resources.getString(R.string.reorder_changed)
        }
    }
    val ids = preview ?: fullIds
    val shown = if (reorder) ids.mapNotNull(byId::get).map(SharedProtocol::inbox) else rows.filter { row ->
        val task = byId[row.id] ?: return@filter false
        val leaves = if (task.optBoolean("isChecklist")) fi.bundo.data.SharedChecklistActions.childIds(task)
            .mapNotNull(byId::get).filter { it.isNull("deletion") && it.optString("lifecycle", "OPEN") == "OPEN" }
            else listOf(task)
        personal || filter == "all" || leaves.any {
            val claimant = taskClaimant(it, membership)
            filter == "unclaimed" && claimant == null || filter == "mine" && claimant != null && claimant == membership?.optString("me")
        }
    }
    val today = LocalDate.now(ZoneId.of(membership?.optString("timeZoneId", "Europe/Helsinki") ?: "Europe/Helsinki"))
    val grouped = !reorder && defaultView
    val groups = if (!grouped) listOf<Pair<TaskGroup?, List<InboxTask>>>(null to shown) else shown.groupBy { row ->
        val task = checkNotNull(byId[row.id])
        TaskGroup.of(task.optJSONObject("due")?.let { dueDate(it, today) }, task.optBoolean("urgent"), row.id in waiting, today)
    }.toSortedMap().map { (group, tasks) -> group to tasks.sortedByDescending { it.id in waiting } }
    // One task is always open, so the list never shows only titles.
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val openId = if (!grouped) null else chosen?.takeIf { id -> shown.any { it.id == id } } ?: groups.firstOrNull()?.second?.firstOrNull()?.id
    fun move(id: String, delta: Int) {
        if (!enabled || dragId != null) return
        val index = fullIds.indexOf(id)
        val target = index + delta
        if (index < 0 || target !in fullIds.indices) return
        val next = fullIds.toMutableList().apply { removeAt(index); add(target, id) }
        onAction(SharedTaskAction("MoveTask", checkNotNull(byId[id]).toString(),
            after = next.getOrNull(target - 1), before = next.getOrNull(target + 1), expectedOrder = fullIds))
    }
    val earlier = stringResource(R.string.task_earlier)
    val later = stringResource(R.string.task_later)
    val cancel = stringResource(R.string.reorder_cancel_drag)
    val complete = stringResource(R.string.task_complete)
    fun complete(task: JSONObject) {
        val other = taskClaimant(task, membership)?.takeIf { it != membership?.optString("me") }
        val action = SharedTaskAction("CompleteTask", task.toString(), other)
        if (other != null) confirmation = action else onAction(action)
    }
    Column(Modifier.fillMaxSize().onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape && reorder) {
            if (dragId != null) cancelDrag() else finishMode()
            true
        } else false
    }) {
        // Outside the scrolling list so controls remain reachable during a long reorder.
        Column(Modifier.testTag("household-header")) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.bun_do), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    if (LocalDensity.current.fontScale < 1.6f) Text(dayTitle(today), Modifier.padding(start = 10.dp, top = 4.dp).testTag("queue-day"),
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    audience()
                }
                Box {
                    IconAction(R.drawable.ic_sliders_horizontal, stringResource(R.string.queue_filter), { more = false; menu = true },
                        Modifier.testTag("queue-filter"), enabled = !reorder)
                    DropdownMenu(menu, { menu = false }) {
                        Text(stringResource(R.string.queue_status), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
                        viewChoices { menu = false }
                        if (!personal) {
                            HorizontalDivider()
                            Text(stringResource(R.string.queue_assignment), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
                            listOf("all" to R.string.filter_all, "unclaimed" to R.string.filter_unclaimed, "mine" to R.string.filter_mine).forEach { (value, label) ->
                                DropdownMenuItem(text = { Text(stringResource(label)) }, modifier = Modifier.testTag("filter-$value"),
                                    trailingIcon = { if (filter == value) Icon(lineIcon(R.drawable.ic_check), null) },
                                    onClick = { filter = value; menu = false })
                            }
                        }
                    }
                }
                if (reorder) TextButton(onClick = ::finishMode, modifier = Modifier.testTag("reorder-done")) { Text(stringResource(R.string.reorder_done)) }
                else {
                    Box {
                        IconAction(R.drawable.ic_ellipsis_vertical, stringResource(R.string.queue_tools), { menu = false; more = true }, Modifier.testTag("queue-tools"))
                        DropdownMenu(more, { more = false }) {
                            if (enabled && full.size > 1) DropdownMenuItem(text = { Text(stringResource(R.string.reorder_queue)) },
                                leadingIcon = { Icon(painterResource(R.drawable.reorder), null) }, modifier = Modifier.testTag("queue-reorder"),
                                onClick = { more = false; filter = "all"; onFullQueue(); reorder = true })
                            moreActions { more = false }
                        }
                    }
                    settings()
                }
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
            val assignment = if (personal || filter == "all") null else stringResource(if (filter == "mine") R.string.filter_mine else R.string.filter_unclaimed)
            // The plain list explains itself. Any other view says what it is.
            if (reorder || !defaultView || assignment != null) Text(
                listOfNotNull(viewLabel, assignment, pluralStringResource(R.plurals.task_count, shown.size, shown.size)).joinToString(" · "),
                Modifier.padding(vertical = 6.dp).testTag("queue-summary").semantics { heading() },
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (reorder && !compact) Text(stringResource(R.string.reorder_help), style = MaterialTheme.typography.bodySmall)
            if (reorder && dragId != null) TextButton(onClick = ::cancelDrag, modifier = Modifier.testTag("reorder-cancel")) { Text(cancel) }
            if (announcement.isNotEmpty()) Text(announcement,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall)
            }
        }
        LazyColumn(state = list, modifier = Modifier.weight(1f).testTag("queue"),
            contentPadding = PaddingValues(bottom = 24.dp)) {
            if (compact && reorder) item {
                Text(stringResource(R.string.reorder_help), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
            }
            item { notices() }
            if (shown.isEmpty()) item {
                QueueEmptyState(if (defaultView && (personal || filter == "all")) null else ({ filter = "all"; onFullQueue() }))
            }
            groups.forEach { (group, tasks) ->
            if (group != null) item(key = "group-$group") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp).testTag("group-${group.name.lowercase()}"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(stringResource(group.title))
                    Text("${tasks.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            itemsIndexed(tasks, key = { _, it -> it.id }) { index, task ->
                val state = checkNotNull(byId[task.id])
                val position = stringResource(R.string.queue_position, index + 1, tasks.size)
                val canComplete = enabled && !reorder && membership?.nullableString("me") != null &&
                    !state.optBoolean("isChecklist") && state.isNull("deletion") && state.optString("lifecycle", "OPEN") == "OPEN" &&
                    !fi.bundo.data.SharedChecklistActions.snoozed(state, byId)
                val currentComplete by rememberUpdatedState { if (canComplete) complete(state) }
                Column(Modifier.fillMaxWidth().testTag("queue-row-${task.id}")
                    .then(if (!canComplete) Modifier else Modifier
                        .semantics { customActions = listOf(CustomAccessibilityAction(complete) { currentComplete(); true }) }
                        .pointerInput(task.id, canComplete) {
                            var distance = 0f
                            detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragCancel = { distance = 0f },
                                onDragEnd = { if (distance > size.width * .4f) currentComplete(); distance = 0f },
                                onHorizontalDrag = { change, amount -> change.consume(); distance += amount })
                        })) {
                    if (!reorder) QueueTask(task, state, byId, membership, openId == task.id, group, today, moves[task.id] ?: 0, enabled,
                        onComplete = if (canComplete) ({ currentComplete() }) else null, onTap = { if (group != null && openId != task.id) chosen = task.id else onOpen(task.id) },
                        onOpen = { onOpen(task.id) }, onMove = { onMove(task.id) }, onEdit = { onEdit(task.id, it) }, onAction = onAction)
                    else Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                            val currentStart by rememberUpdatedState {
                                if (enabled) {
                                    basis = fullIds; preview = fullIds; dragId = task.id; displayed = state.toString()
                                    val info = list.layoutInfo.visibleItemsInfo.find { it.key == task.id }
                                    dragY = info?.let { it.offset + it.size / 2f } ?: 0f
                                }
                            }
                            val currentDrag by rememberUpdatedState { dy: Float ->
                                if (dragId == task.id) {
                                    dragY += dy
                                    val info = list.layoutInfo
                                    val target = info.visibleItemsInfo.find { it.key in ids && dragY >= it.offset && dragY <= it.offset + it.size }
                                    val next = (preview ?: basis).toMutableList()
                                    val from = next.indexOf(task.id)
                                    val to = next.indexOf(target?.key)
                                    if (from >= 0 && to >= 0 && from != to) {
                                        next.removeAt(from); next.add(to, task.id); preview = next
                                    }
                                    val edge = 64f
                                    val scroll = when { dragY > info.viewportEndOffset - edge -> 18f
                                        dragY < info.viewportStartOffset + edge -> -18f; else -> 0f }
                                    if (scroll != 0f) scope.launch { list.scrollBy(scroll) }
                                }
                            }
                            val currentEnd by rememberUpdatedState {
                                if (dragId == task.id) {
                                    val next = preview ?: basis
                                    val target = next.indexOf(task.id)
                                    if (next != basis && target >= 0) onAction(SharedTaskAction("MoveTask", displayed,
                                        after = next.getOrNull(target - 1), before = next.getOrNull(target + 1), expectedOrder = basis))
                                    cancelDrag()
                                }
                            }
                            Box(Modifier.size(48.dp).testTag("reorder-handle-${task.id}")
                                .semantics {
                                    contentDescription = task.title
                                    stateDescription = position
                                    customActions = buildList {
                                        if (enabled && dragId == null) {
                                            if (index > 0) add(CustomAccessibilityAction(earlier) { move(task.id, -1); true })
                                            if (index < tasks.lastIndex) add(CustomAccessibilityAction(later) { move(task.id, 1); true })
                                        }
                                        if (dragId != null) add(CustomAccessibilityAction(cancel) { cancelDrag(); true })
                                    }
                                }.onPreviewKeyEvent {
                                    if (it.type != KeyEventType.KeyDown) false else when (it.key) {
                                        Key.DirectionUp -> { move(task.id, -1); true }
                                        Key.DirectionDown -> { move(task.id, 1); true }
                                        else -> false
                                    }
                                }.focusable()
                                .pointerInput(task.id, enabled) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { currentStart() }, onDragCancel = ::cancelDrag,
                                        onDragEnd = { currentEnd() },
                                        onDrag = { change, amount -> change.consume(); currentDrag(amount.y) })
                                }, contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.drag_handle), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        Text(task.title, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        IconAction(R.drawable.ic_arrow_up, "$earlier: ${task.title}", { move(task.id, -1) },
                            Modifier.testTag("reorder-earlier-${task.id}"), enabled && index > 0 && dragId == null)
                        IconAction(R.drawable.ic_arrow_down, "$later: ${task.title}", { move(task.id, 1) },
                            Modifier.testTag("reorder-later-${task.id}"), enabled && index < tasks.lastIndex && dragId == null)
                    }
                    if (index < tasks.lastIndex && (reorder || openId != task.id && tasks[index + 1].id != openId)) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            }
        }
    }
    confirmation?.let { action ->
        AlertDialog(onDismissRequest = { confirmation = null },
            title = { Text(complete) },
            text = { Text(stringResource(R.string.task_confirm_other, memberName(membership, action.confirmedClaimant))) },
            confirmButton = { TextButton(enabled = enabled, modifier = Modifier.testTag("queue-confirm-complete"), onClick = {
                confirmation = null; onAction(action)
            }) { Text(complete) } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text(stringResource(R.string.back)) } })
    }
}

@Composable
private fun dayTitle(today: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    val narrow = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() } < 400.dp
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, if (narrow) "EEEdMMM" else "EEEEdMMM")
    return today.format(DateTimeFormatter.ofPattern(pattern, locale)).replaceFirstChar { it.titlecase(locale) }
}

@Composable
private fun QueueTask(row: InboxTask, task: JSONObject, tasks: Map<String, JSONObject>, membership: JSONObject?, open: Boolean, group: TaskGroup?, today: LocalDate,
    moves: Int, enabled: Boolean, onComplete: (() -> Unit)?, onTap: () -> Unit, onOpen: () -> Unit, onMove: () -> Unit, onEdit: (String) -> Unit, onAction: (SharedTaskAction) -> Unit) {
    val brief = remember(row.description) { TaskBrief.parse(row.description) }
    val next = sharedNextStep(task, tasks)
    val links = remember(row.description) { TaskBrief.linksIn(row.description) }
    val checklist = task.optBoolean("isChecklist")
    val done = task.optString("lifecycle", "OPEN") != "OPEN"
    val claimant = taskClaimant(task, membership)?.takeIf { !done }
    val late = task.optJSONObject("due")?.let { dueDate(it, today) }?.takeIf { !done && it < today }
    TaskItem(row.title, brief.why, next, links, open, onTap, enabled = true, done = done,
        tapLabel = stringResource(if (group != null && !open) R.string.task_open_here else R.string.task_row_action),
        leading = {
            if (checklist) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_list_checks), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            } else TaskCheckbox(task.optString("lifecycle") == "COMPLETED", stringResource(R.string.task_complete), onComplete?.let { complete -> { _ -> complete() } },
                Modifier.testTag("queue-complete-${row.id}"))
        },
        trailing = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (checklist) ChecklistProgress(task, tasks)
                if (task.optBoolean("urgent") && !done && task.isNull("deletion")) Badge(stringResource(R.string.detail_urgent))
                if (!task.isNull("deletion") || done) SharedClosedSummary(task, membership, short = true)
                else if (late != null) Badge(checkNotNull(lateLabel(late, today)), tone = Tone.WARN)
                else task.optJSONObject("due")?.let { due ->
                    // Under Today the day is already said.
                    val text = if (group == TaskGroup.TODAY && dueDate(due, today) == today) due.optString("localTime").takeIf { due.optString("kind") == "DATE_TIME" } else dueLabel(due)
                    if (text != null) Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (claimant != null) memberName(membership, claimant).let { Avatar(it, stringResource(R.string.task_claimed_by, it)) }
        },
        badges = { SharedTaskSummary(task, membership, moves); if (checklist) ChecklistProgress(task, tasks) },
        // A step borrowed from a checklist is changed on the task's page.
        onNext = if (!enabled || done || !task.isNull("deletion")) null else if (next.isEmpty() || brief.next.isNotEmpty()) ({ onEdit("next") }) else onOpen,
        actions = {
            OutlinedButton(onClick = onMove, enabled = enabled, modifier = Modifier.testTag("queue-move")) { Text(stringResource(R.string.task_move_when)) }
            if (claimant == null && !checklist && membership?.optJSONArray("members")?.let { it.length() > 1 } == true && onComplete != null)
                OutlinedButton(onClick = { onAction(SharedTaskAction("ClaimTask", task.toString())) }, modifier = Modifier.testTag("queue-claim")) {
                    Text(stringResource(R.string.task_claim))
                }
        })
}
