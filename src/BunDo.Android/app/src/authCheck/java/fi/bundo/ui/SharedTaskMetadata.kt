package fi.bundo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.SharedChecklistActions
import fi.bundo.data.SharedTaskDetails
import fi.bundo.data.TaskBrief
import fi.bundo.data.nullableString
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.json.JSONObject

/** The calendar day of a deadline as this household sees it. */
internal fun dueDate(due: JSONObject, today: LocalDate): LocalDate = runCatching { LocalDate.parse(due.getString("localDate")) }.getOrDefault(today)

/** The task's own next step, or the first open step of a checklist. Null for a checklist with no step to do now, which needs no step written either. */
internal fun sharedNextStep(task: JSONObject, tasks: Map<String, JSONObject>): String? {
    val written = TaskBrief.parse(task.nullableString("description").orEmpty()).next
    return if (written.isNotEmpty() || !task.optBoolean("isChecklist")) written else SharedChecklistActions.nextChild(task, tasks).ifEmpty { null }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SharedDueSummary(task: JSONObject, showDate: Boolean = false) {
    val due = task.optJSONObject("due")
    if (due == null && !task.optBoolean("urgent")) return
    val today = LocalDate.now(ZoneId.of(due?.getString("zoneId") ?: "Europe/Helsinki"))
    val late = due?.takeIf { task.optString("lifecycle", "OPEN") == "OPEN" }?.let { lateLabel(dueDate(it, today), today) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (task.optBoolean("urgent")) Badge(stringResource(R.string.detail_urgent))
        if (due != null) Badge(if (showDate) listOfNotNull(dueLabel(due), late).joinToString(" · ") else late ?: dueLabel(due), tone = if (late != null) Tone.WARN else Tone.QUIET, icon = R.drawable.ic_calendar)
    }
    when (due?.optString("adjustment")) {
        "GAP_FORWARD" -> Text(stringResource(R.string.detail_gap), style = MaterialTheme.typography.bodySmall)
        "OVERLAP_EARLIER" -> Text(stringResource(R.string.detail_overlap), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun SharedTaskAttribution(task: JSONObject, membership: JSONObject?, showChange: Boolean = true) {
    val zone = ZoneId.of(membership?.optString("timeZoneId", "Europe/Helsinki") ?: "Europe/Helsinki")
    @Composable fun time(value: String) = runCatching { Instant.parse(value) }.getOrNull()?.let { zoned(momentText(it, zone), zone.id) } ?: value
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        task.optJSONObject("lastChange")?.takeIf { showChange }?.let { change ->
            val at = time(change.getString("at"))
            Text(when (change.getString("source")) {
                "SYSTEM" -> stringResource(R.string.detail_system_changed, at)
                "AI" -> stringResource(R.string.detail_ai_changed, at)
                "LOCAL" -> stringResource(R.string.detail_pending_changed, memberName(membership, change.nullableString("actorId")), at)
                else -> stringResource(R.string.detail_changed, memberName(membership, change.nullableString("actorId")), at)
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("task-last-change"))
        }
        task.optJSONObject("creation")?.let { creation ->
            val captured = creation.nullableString("capturedAt")?.let { time(it) }
            val actor = creation.nullableString("actorId")
            val text = when {
                actor != null && captured != null -> stringResource(R.string.detail_created, memberName(membership, actor), captured)
                actor != null -> stringResource(R.string.activity_created, memberName(membership, actor))
                captured != null -> stringResource(R.string.detail_anonymous_created, captured)
                else -> return@let
            }
            Text(text,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("task-creation"))
        }
    }
}

/** When a task hidden until another day comes back. */
internal val MORNING: LocalTime = LocalTime.of(9, 0)

/** Next week's Monday, or null on a Sunday, when tomorrow already is that day. */
internal fun nextMonday(today: LocalDate): LocalDate? =
    today.with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY)).takeIf { it != today.plusDays(1) }

@Composable
internal fun SharedSnoozePresets(task: JSONObject, membership: JSONObject?, enabled: Boolean, chosen: String = "",
    onAction: (SharedTaskAction, String) -> Unit) {
    val zone = membership?.optString("timeZoneId", "Europe/Helsinki") ?: "Europe/Helsinki"
    val today = LocalDate.now(ZoneId.of(zone))
    var invalidTime by remember { mutableStateOf(false) }
    fun snooze(date: LocalDate, time: LocalTime, choice: String) {
        val due = SharedTaskDetails.normalize(JSONObject().put("kind", "DATE_TIME").put("localDate", date.toString())
            .put("localTime", time.format(DateTimeFormatter.ofPattern("HH:mm"))).put("zoneId", zone))
        invalidTime = !Instant.parse(due.getString("instant")).isAfter(Instant.now())
        if (!invalidTime) onAction(SharedTaskAction("SetSnooze", task.toString(), until = due.getString("instant")), choice)
    }
    var day by rememberSaveable { mutableStateOf("") }
    val chooseTime = rememberTimeChooser(R.string.when_hide) { snooze(LocalDate.parse(day), it, "custom") }
    val chooseDate = rememberDateChooser(R.string.when_hide) { day = it.toString(); chooseTime(MORNING) }
    val monday = nextMonday(today)
    ChoiceRow {
        Choice(stringResource(R.string.when_hour), { onAction(SharedTaskAction("SetSnooze", task.toString(), until = Instant.now().plusSeconds(3600).toString()), "hour") },
            Modifier.testTag("task-snooze"), selected = chosen == "hour", enabled = enabled)
        Choice(stringResource(R.string.detail_tomorrow), { snooze(today.plusDays(1), MORNING, "tomorrow") }, Modifier.testTag("snooze-tomorrow"), selected = chosen == "tomorrow", enabled = enabled)
        if (monday != null) Choice(stringResource(R.string.when_week), { snooze(monday, MORNING, "week") }, Modifier.testTag("snooze-week"), selected = chosen == "week", enabled = enabled)
        Choice(stringResource(R.string.when_choose), { chooseDate(today.plusDays(1)) }, Modifier.testTag("snooze-custom"), selected = chosen == "custom", enabled = enabled, icon = R.drawable.ic_calendar)
    }
    if (invalidTime) Text(stringResource(R.string.detail_snooze_future), color = MaterialTheme.colorScheme.error)
    if (fi.bundo.data.SharedChecklistActions.snoozed(task, emptyMap())) SharedSnoozeUntil(task, membership)
}

/** Says until when a task, or the checklist it belongs to, is out of the list. */
@Composable
internal fun SharedSnoozeUntil(task: JSONObject, membership: JSONObject?) {
    val zone = membership?.optString("timeZoneId", "Europe/Helsinki") ?: "Europe/Helsinki"
    // Without a time of its own that is still ahead, it is hidden with its checklist.
    val until = task.nullableString("snoozedUntil")?.takeIf { Instant.parse(it) > Instant.now() }
    if (until == null) { Text(stringResource(R.string.task_snoozed), style = MaterialTheme.typography.bodySmall); return }
    val text = zoned(momentText(Instant.parse(until), ZoneId.of(zone)), zone)
    Badge(stringResource(R.string.detail_snooze_until, text), Modifier.testTag("task-snoozed-until"), icon = R.drawable.ic_moon)
}

@Composable
internal fun VisibilityTaskSummary(task: JSONObject) {
    Text(task.getString("title"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
    task.nullableString("description")?.let { Text(it) }
    Text(stringResource(when (task.optString("lifecycle", "OPEN")) {
        "COMPLETED" -> R.string.visibility_completed
        "CANCELLED" -> R.string.visibility_cancelled
        else -> R.string.visibility_open
    }), style = MaterialTheme.typography.bodySmall)
    SharedDueSummary(task, showDate = true)
}
