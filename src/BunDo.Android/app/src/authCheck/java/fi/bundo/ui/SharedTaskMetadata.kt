package fi.bundo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.SharedChecklistActions
import fi.bundo.data.SharedTaskDetails
import fi.bundo.data.TaskBrief
import fi.bundo.data.nullableString
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The calendar day of a deadline as this household sees it. */
internal fun dueDate(due: JSONObject, today: LocalDate): LocalDate = runCatching { LocalDate.parse(due.getString("localDate")) }.getOrDefault(today)

/** The task's own next step, or the first open step of a checklist. */
internal fun sharedNextStep(task: JSONObject, tasks: Map<String, JSONObject>): String =
    TaskBrief.parse(task.nullableString("description").orEmpty()).next.ifEmpty {
        if (!task.optBoolean("isChecklist")) "" else SharedChecklistActions.childIds(task).mapNotNull(tasks::get)
            .firstOrNull { it.isNull("deletion") && it.optString("lifecycle", "OPEN") == "OPEN" }?.getString("title").orEmpty()
    }

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SharedDueSummary(task: JSONObject) {
    val due = task.optJSONObject("due")
    if (due == null && !task.optBoolean("urgent")) return
    val today = LocalDate.now(ZoneId.of(due?.getString("zoneId") ?: "Europe/Helsinki"))
    val late = due?.takeIf { task.optString("lifecycle", "OPEN") == "OPEN" }?.let { lateLabel(dueDate(it, today), today) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (task.optBoolean("urgent")) Badge(stringResource(R.string.detail_urgent), tone = Tone.WARN)
        if (due != null) Badge(listOfNotNull(dueLabel(due), late).joinToString(" · "), tone = if (late != null) Tone.WARN else Tone.QUIET, icon = R.drawable.ic_calendar)
    }
    when (due?.optString("adjustment")) {
        "GAP_FORWARD" -> Text(stringResource(R.string.detail_gap), style = MaterialTheme.typography.bodySmall)
        "OVERLAP_EARLIER" -> Text(stringResource(R.string.detail_overlap), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun SharedTaskAttribution(task: JSONObject, membership: JSONObject?, showChange: Boolean = true) {
    val locale = LocalConfiguration.current.locales[0]
    val zone = ZoneId.of(membership?.optString("timeZoneId", "Europe/Helsinki") ?: "Europe/Helsinki")
    fun time(value: String) = runCatching { Instant.parse(value).atZone(zone)
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)) + if (zone == ZoneId.systemDefault()) "" else " (${zone.id})" }.getOrDefault(value)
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
            val captured = creation.nullableString("capturedAt")?.let(::time) ?: stringResource(R.string.detail_unknown_capture)
            val actor = creation.nullableString("actorId")
            Text(if (actor == null) stringResource(R.string.detail_anonymous_created, captured)
                else stringResource(R.string.detail_created, memberName(membership, actor), captured),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("task-creation"))
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SharedSnoozePresets(task: JSONObject, membership: JSONObject?, enabled: Boolean, onAction: (SharedTaskAction) -> Unit) {
    val context = LocalContext.current
    val zone = membership?.optString("timeZoneId", "Europe/Helsinki") ?: "Europe/Helsinki"
    val today = LocalDate.now(ZoneId.of(zone))
    var invalidTime by remember { mutableStateOf(false) }
    fun snooze(date: LocalDate, time: LocalTime) {
        val due = SharedTaskDetails.normalize(JSONObject().put("kind", "DATE_TIME").put("localDate", date.toString())
            .put("localTime", time.format(DateTimeFormatter.ofPattern("HH:mm"))).put("zoneId", zone))
        invalidTime = !Instant.parse(due.getString("instant")).isAfter(Instant.now())
        if (!invalidTime) onAction(SharedTaskAction("SetSnooze", task.toString(), until = due.getString("instant")))
    }
    val monday = today.with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = enabled, modifier = Modifier.testTag("task-snooze"),
            onClick = { onAction(SharedTaskAction("SetSnooze", task.toString(), until = Instant.now().plusSeconds(3600).toString())) }) {
            Text(stringResource(R.string.when_hour))
        }
        OutlinedButton(enabled = enabled, modifier = Modifier.testTag("snooze-tomorrow"), onClick = { snooze(today.plusDays(1), LocalTime.of(9, 0)) }) {
            Text(stringResource(R.string.when_morning))
        }
        OutlinedButton(enabled = enabled, modifier = Modifier.testTag("snooze-week"), onClick = { snooze(monday, LocalTime.of(9, 0)) }) {
            Text(stringResource(R.string.when_week))
        }
        OutlinedButton(enabled = enabled, modifier = Modifier.testTag("snooze-custom"), onClick = {
            chooseDate(context, today.plusDays(1)) { date -> chooseTime(context, LocalTime.of(9, 0)) { time -> snooze(date, time) } }
        }) { Text(stringResource(R.string.when_choose)) }
    }
    if (invalidTime) Text(stringResource(R.string.detail_snooze_future), color = MaterialTheme.colorScheme.error)
    if (fi.bundo.data.SharedChecklistActions.snoozed(task, emptyMap())) SharedSnoozeUntil(task, membership)
}

/** Says until when a task, or the checklist it belongs to, is out of the list. */
@Composable
internal fun SharedSnoozeUntil(task: JSONObject, membership: JSONObject?) {
    val zone = membership?.optString("timeZoneId", "Europe/Helsinki") ?: "Europe/Helsinki"
    val until = task.nullableString("snoozedUntil")
    if (until == null) { Text(stringResource(R.string.task_snoozed), style = MaterialTheme.typography.bodySmall); return }
    val locale = LocalConfiguration.current.locales[0]
    val text = Instant.parse(until).atZone(ZoneId.of(zone))
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)) + if (zone == ZoneId.systemDefault().id) "" else " ($zone)"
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
    SharedDueSummary(task)
}
