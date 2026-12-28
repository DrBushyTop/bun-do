package fi.bundo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.InboxTask
import fi.bundo.data.SharedProtocol
import fi.bundo.data.TaskBrief
import fi.bundo.data.nullableString
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** The list as it stood when a task was finished. It stays that way for a moment, so the tick is seen before the next task takes its place. */
private class Finishing(val id: String, val groups: List<Pair<TaskGroup?, List<InboxTask>>>, val openId: String?, val states: Map<String, JSONObject>)

private const val SEEN = 250L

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
    onMine: (Boolean) -> Unit = {},
    /** A task just added, to be shown if it landed out of sight. */
    reveal: String? = null,
    onRevealed: () -> Unit = {},
    loaded: Boolean = true,
) {
    val motion = LocalHouseholdMotion.current.enabled
    val haptics = LocalHapticFeedback.current
    val resources = LocalResources.current
    val compact = shortWorldWindow()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val byId = ordered.associateBy { it.getString("id") }
    val full = ordered.filter { it.isNull("parentId") && it.isNull("deletion") && it.optString("lifecycle", "OPEN") == "OPEN" }
    val fullIds = full.map { it.getString("id") }
    var filter by rememberSaveable { mutableStateOf("all") }
    val reportMine by rememberUpdatedState(onMine)
    LaunchedEffect(filter, personal) { reportMine(!personal && filter == "mine") }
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
    val current = if (!grouped) listOf<Pair<TaskGroup?, List<InboxTask>>>(null to shown) else shown.groupBy { row ->
        val task = checkNotNull(byId[row.id])
        TaskGroup.of(task.optJSONObject("due")?.let { dueDate(it, today) }, task.optBoolean("urgent"), row.id in waiting, today)
    }.toSortedMap().map { (group, tasks) -> group to tasks.sortedByDescending { it.id in waiting } }
    // One task is always open, so the list never shows only titles.
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val currentOpen = if (!grouped) null else chosen?.takeIf { id -> shown.any { it.id == id } } ?: current.firstOrNull()?.second?.firstOrNull()?.id
    var finishing by remember { mutableStateOf<Finishing?>(null) }
    // Rows are still moving up, so a second tap would land on another task than the one it was meant for.
    var settling by remember { mutableStateOf(false) }
    val gone by rememberUpdatedState(finishing?.let { held -> current.none { (_, tasks) -> tasks.any { it.id == held.id } } } != false)
    LaunchedEffect(finishing) {
        if (finishing != null) {
            delay(SEEN)
            // Saving can take longer than that. A task that could not be finished comes back unticked.
            withTimeoutOrNull(2_000) { snapshotFlow { gone }.first { it } }
            settling = motion; finishing = null
        }
        else if (settling) { delay(SEEN); settling = false }
    }
    val groups = finishing?.groups ?: current
    val openId = if (finishing != null) finishing?.openId else currentOpen
    var tapped by remember { mutableStateOf<String?>(null) }
    // Only one thing moves at a time. A row that was tapped grows and pushes the others. Rows that come or go let the others slide.
    // When that also opens another task, the new card simply takes its place, or its contents would run over the rows below it.
    var openBefore by remember { mutableStateOf(openId) }
    LaunchedEffect(openId) { delay(SEEN); openBefore = openId }
    val slides = motion && !reorder && tapped == null && openBefore == openId
    val grows = motion && !reorder && tapped != null
    val keys = buildList {
        add("notices"); if (loaded && groups.all { it.second.isEmpty() }) add("empty")
        groups.forEach { (group, tasks) -> if (group != null) add("group-$group"); tasks.forEach { add(it.id) } }
    }
    LaunchedEffect(reveal, reveal in keys) {
        if (reveal == null || reveal !in keys) return@LaunchedEffect
        val seen = snapshotFlow { list.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
        val row = seen.visibleItemsInfo.find { it.key == reveal }
        if (row == null || row.offset < seen.viewportStartOffset || row.offset + row.size > seen.viewportEndOffset) {
            // One row of what is above stays in view, so the place in the list is clear.
            val index = (keys.indexOf(reveal) - 1).coerceAtLeast(0)
            if (motion) list.animateScrollToItem(index) else list.scrollToItem(index)
        }
        onRevealed()
    }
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
    fun finish(action: SharedTaskAction) {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        finishing = Finishing(JSONObject(action.displayed).getString("id"), groups, openId, byId)
        onAction(action)
    }
    /** Whether the task was finished at once, without a question first. */
    fun complete(task: JSONObject): Boolean {
        if (finishing != null || settling) return false
        val other = taskClaimant(task, membership)?.takeIf { it != membership?.optString("me") }
        val action = SharedTaskAction("CompleteTask", task.toString(), other)
        if (other != null) confirmation = action else finish(action)
        return other == null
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
                Icon(painterResource(R.drawable.bun_do), null, Modifier.size(28.dp), tint = rabbitInk())
                Column(Modifier.weight(1f)) {
                    if (LocalDensity.current.fontScale < 1.6f) Text(dayTitle(today), Modifier.padding(start = 10.dp, top = 4.dp).testTag("queue-day"),
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    audience()
                }
                Box {
                    IconAction(R.drawable.ic_sliders_horizontal, stringResource(R.string.queue_filter), { more = false; menu = true },
                        Modifier.testTag("queue-filter"), enabled = !reorder)
                    DropdownMenu(menu, { menu = false }) {
                        MenuLabel(R.string.queue_status)
                        viewChoices { menu = false }
                        if (!personal) {
                            MenuDivider()
                            MenuLabel(R.string.queue_assignment)
                            listOf("all" to R.string.filter_all, "unclaimed" to R.string.filter_unclaimed, "mine" to R.string.filter_mine).forEach { (value, label) ->
                                MenuChoice(stringResource(label), filter == value, "filter-$value") { filter = value; menu = false }
                            }
                        }
                    }
                }
                if (reorder) TextButton(onClick = ::finishMode, modifier = Modifier.testTag("reorder-done")) { Text(stringResource(R.string.reorder_done)) }
                else {
                    Box {
                        IconAction(R.drawable.ic_ellipsis_vertical, stringResource(R.string.queue_tools), { menu = false; more = true }, Modifier.testTag("queue-tools"))
                        DropdownMenu(more, { more = false }) {
                            if (enabled && full.size > 1) MenuAction(R.string.reorder_queue, R.drawable.reorder, "queue-reorder") {
                                more = false; filter = "all"; onFullQueue(); reorder = true }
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
                listOfNotNull(viewLabel, assignment, if (shown.isEmpty()) null else pluralStringResource(R.plurals.task_count, shown.size, shown.size)).joinToString(" · "),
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
            item(key = "notices") { notices() }
            if (loaded && groups.all { it.second.isEmpty() }) item(key = "empty") {
                QueueEmptyState(if (defaultView && (personal || filter == "all")) null else ({ filter = "all"; onFullQueue() }))
            }
            groups.forEach { (group, tasks) ->
            if (group != null) item(key = "group-$group") {
                Row(Modifier.animateItem(if (slides) tween(150) else null, if (slides) tween(200) else null, if (slides) tween(150) else null).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp).testTag("group-${group.name.lowercase()}"),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionLabel(stringResource(group.title))
                    Text("· ${tasks.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            itemsIndexed(tasks, key = { _, it -> it.id }) { index, task ->
                val held = finishing
                val state = held?.states?.get(task.id) ?: byId[task.id] ?: return@itemsIndexed
                val finished = held?.id == task.id
                val position = stringResource(R.string.queue_position, index + 1, tasks.size)
                val canComplete = (enabled || held != null) && !reorder && membership?.nullableString("me") != null &&
                    !state.optBoolean("isChecklist") && state.isNull("deletion") && state.optString("lifecycle", "OPEN") == "OPEN" &&
                    !fi.bundo.data.SharedChecklistActions.snoozed(state, byId)
                val currentComplete by rememberUpdatedState { canComplete && complete(state) }
                val swipe = remember(task.id) { Animatable(0f) }
                var far by remember(task.id) { mutableStateOf(false) }
                LaunchedEffect(finished) { if (!finished) { swipe.snapTo(0f); far = false } }
                val view = remember(task.id) { BringIntoViewRequester() }
                LaunchedEffect(tapped, openId) {
                    if (tapped == task.id && openId == task.id) { if (motion) delay(SEEN); view.bringIntoView(); tapped = null }
                }
                Box(Modifier.animateItem(if (slides) tween(150) else null, if (slides) tween(200) else null,
                    // The open card is too tall to fade out over the rows that take its place.
                    if (slides && openId != task.id) tween(150) else null).fillMaxWidth().bringIntoViewRequester(view).testTag("queue-row-${task.id}")
                    .then(if (!canComplete) Modifier else Modifier
                        .semantics { customActions = listOf(CustomAccessibilityAction(complete) { currentComplete(); true }) }
                        .pointerInput(task.id, canComplete) {
                            var distance = 0f
                            fun rest() { distance = 0f; far = false; scope.launch { swipe.animateTo(0f, tween(200)) } }
                            detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragCancel = ::rest,
                                onDragEnd = { if (distance > size.width * .4f && currentComplete()) { if (motion) scope.launch { swipe.animateTo(size.width.toFloat(), tween(200)) } } else rest() },
                                onHorizontalDrag = { change, amount ->
                                    change.consume(); distance += amount
                                    if (motion) scope.launch { swipe.snapTo(distance.coerceAtLeast(0f)) }
                                    val now = distance > size.width * .4f
                                    if (now != far) { far = now; if (now) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
                                })
                        })) {
                if (swipe.value > 0f) SwipeTick(swipe.value, far, Modifier.matchParentSize())
                Column(Modifier.fillMaxWidth().offset { IntOffset(swipe.value.roundToInt(), 0) }.animateContentSize(if (grows) tween(200) else snap())) {
                    if (!reorder) QueueTask(task, state, held?.states ?: byId, membership, openId == task.id, group, today, moves[task.id] ?: 0, enabled || held != null, finished,
                        onComplete = if (canComplete) ({ currentComplete() }) else null, onTap = { if (group != null && openId != task.id) { chosen = task.id; tapped = task.id } else onOpen(task.id) },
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
    }
    confirmation?.let { action ->
        BunDialog(stringResource(R.string.task_confirm_other, memberName(membership, action.confirmedClaimant)), { confirmation = null }, action = stringResource(R.string.task_done),
            enabled = enabled, actionTag = "queue-confirm-complete", onAction = { confirmation = null; finish(action) }) {
            Text(stringResource(R.string.task_confirm_done))
        }
    }
}

/** What a swiped row uncovers. Both change when letting go will finish the task. */
@Composable
private fun SwipeTick(width: Float, far: Boolean, modifier: Modifier) = Box(modifier) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxHeight().width(with(LocalDensity.current) { width.toDp() }).clipToBounds().background(if (far) colors.primary else colors.secondaryContainer), Alignment.CenterStart) {
        Icon(painterResource(if (far) R.drawable.ic_circle_check else R.drawable.ic_check), null, Modifier.padding(start = 16.dp).requiredSize(20.dp), tint = if (far) colors.onPrimary else colors.onSurfaceVariant)
    }
}

@Composable
private fun dayTitle(today: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    val narrow = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() } < 400.dp
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, if (narrow) "EEEdMMM" else "EEEEdMMM")
    return today.format(DateTimeFormatter.ofPattern(pattern, locale)).replaceFirstChar { it.titlecase(locale) }
}

/** The facts at the end of a row: one under the other, or side by side when large text puts them below the words. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun RowEnd(content: @Composable () -> Unit) {
    if (largeText()) content() else Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) { content() }
}

@Composable
private fun QueueTask(row: InboxTask, task: JSONObject, tasks: Map<String, JSONObject>, membership: JSONObject?, open: Boolean, group: TaskGroup?, today: LocalDate,
    moves: Int, enabled: Boolean, finished: Boolean, onComplete: (() -> Unit)?, onTap: () -> Unit, onOpen: () -> Unit, onMove: () -> Unit, onEdit: (String) -> Unit, onAction: (SharedTaskAction) -> Unit) {
    val brief = remember(row.description) { TaskBrief.parse(row.description) }
    val asked = sharedNextStep(task, tasks)
    val next = asked.orEmpty()
    val links = remember(row.description) { TaskBrief.linksIn(row.description) }
    val checklist = task.optBoolean("isChecklist")
    val done = task.optString("lifecycle", "OPEN") != "OPEN"
    val claimant = taskClaimant(task, membership)?.takeIf { !done }
    val late = task.optJSONObject("due")?.let { dueDate(it, today) }?.takeIf { !done && it < today }
    TaskItem(row.title, brief.why, next, links, open, onTap, enabled = true, done = done || finished,
        tapLabel = stringResource(if (group != null && !open) R.string.task_open_here else R.string.task_row_action),
        leading = {
            // Only a task that can be finished has something to tick.
            val deleted = !task.isNull("deletion")
            val dropped = task.optString("lifecycle") == "CANCELLED"
            if (checklist || deleted || done) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(when { deleted -> R.drawable.ic_trash_2; dropped -> R.drawable.ic_circle_x; done -> R.drawable.ic_check; else -> R.drawable.ic_list_checks }),
                    if (deleted || !done) null else stringResource(if (dropped) R.string.visibility_cancelled else R.string.visibility_completed), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            } else TaskCheckbox(finished, stringResource(R.string.task_complete), onComplete?.let { complete -> { _ -> complete() } },
                Modifier.testTag("queue-complete-${row.id}"))
        },
        trailing = {
            RowEnd {
                if (checklist) ChecklistProgress(task, tasks)
                if (task.optBoolean("urgent") && !done && task.isNull("deletion")) Badge(stringResource(R.string.detail_urgent))
                val hidden = task.nullableString("snoozedUntil")?.let(java.time.Instant::parse)?.takeIf { it > java.time.Instant.now() }
                if (!task.isNull("deletion") || done) SharedClosedSummary(task, membership, short = true)
                // Among hidden tasks the question is when this one comes back.
                else if (hidden != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(painterResource(R.drawable.ic_moon), null, Modifier.size(textIcon(14.dp)), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    val zone = ZoneId.of(membership?.optString("timeZoneId", "Europe/Helsinki") ?: "Europe/Helsinki")
                    Text(momentText(hidden, zone), Modifier.testTag("queue-hidden-until"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else if (late != null) {
                    Badge(checkNotNull(lateLabel(late, today)), tone = Tone.WARN)
                    // A task that keeps slipping is the one that gets waved away, so a closed row says so too.
                    if (moves > 1) Text(pluralStringResource(R.plurals.task_moved, moves, moves), Modifier.testTag("queue-moved"),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else task.optJSONObject("due")?.let { due ->
                    // Under Today the day is already said.
                    val text = if (group == TaskGroup.TODAY && dueDate(due, today) == today) dueTime(due)?.let { zoned(timeText(it), due.getString("zoneId")) } else dueLabel(due)
                    if (text != null) Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (claimant != null) memberName(membership, claimant).let { Avatar(it, stringResource(R.string.task_claimed_by, it)) }
        },
        badges = { SharedTaskSummary(task, membership, moves); if (checklist) ChecklistProgress(task, tasks) },
        // Reading is the common case, so a step that is there opens the task. Only a missing one opens the form.
        onNext = if (!enabled || done || asked == null || !task.isNull("deletion")) null else if (next.isEmpty()) ({ onEdit("next") }) else onOpen,
        actions = {
            val move: @Composable (Modifier) -> Unit = { modifier ->
                OutlinedButton(onClick = onMove, enabled = enabled, modifier = modifier.testTag("queue-move")) { Text(stringResource(R.string.task_move_when)) }
            }
            if (claimant == null && !checklist && membership?.optJSONArray("members")?.let { it.length() > 1 } == true && onComplete != null)
                ActionPair(gap = 8.dp, height = 40.dp, secondary = move) { modifier ->
                    OutlinedButton(onClick = { onAction(SharedTaskAction("ClaimTask", task.toString())) }, modifier = modifier.testTag("queue-claim")) {
                        Text(stringResource(R.string.task_claim))
                    }
                }
            else move(Modifier)
        })
}
