package fi.bundo.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.nullableString
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun SharedActivityScreen(progress: String?, tasks: Map<String, JSONObject>, membership: JSONObject?,
    onRefresh: () -> Unit, onOpen: (String) -> Unit, refreshing: Boolean = false, failed: Boolean = false, allowed: Boolean = true) {
    val snapshot = remember(progress) { progress?.let(::JSONObject) }
    val locale = LocalConfiguration.current.locales[0]
    val zone = snapshot?.getJSONObject("statistics")?.getString("zoneId")?.let(ZoneId::of)
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).withZone(zone)
    val fullDate = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale).withZone(zone)
    val events = snapshot?.getJSONArray("activity")
    val refreshLabel = stringResource(R.string.refresh_activity)
    RefreshPage(refreshLabel, refreshing, allowed, onRefresh, Modifier.testTag("activity-page")) {
    LazyColumn(Modifier.fillMaxSize().testTag("activity-feed"),
        contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                RefreshHeading(stringResource(R.string.progress_activity), refreshLabel, allowed && !refreshing, onRefresh)
                // How old the list is matters only when it could not be refreshed.
                if (failed) ConnectionNote(listOfNotNull(stringResource(R.string.journey_failed), snapshot?.let {
                    stringResource(R.string.progress_as_of, fullDate.format(Instant.parse(it.getString("asOf")))) }).joinToString(" "))
            }
        }
        if (snapshot == null) {
            item { Text(stringResource(R.string.progress_unavailable), Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) }
        } else {
            if (events!!.length() == 0) item {
                Text(stringResource(R.string.progress_activity_empty), Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
            for (index in 0 until events.length()) {
                val event = events.getJSONObject(index)
                val acceptedAt = Instant.parse(event.getString("acceptedAt"))
                val day = acceptedAt.atZone(zone).toLocalDate()
                val previousDay = if (index == 0) null else
                    Instant.parse(events.getJSONObject(index - 1).getString("acceptedAt")).atZone(zone).toLocalDate()
                if (day != previousDay) item {
                    SectionLabel(dateText(day, java.time.LocalDate.now(zone)), Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).testTag("activity-date-$day"))
                }
                item(key = "event-${event.getString("revision")}-$index") {
                    val taskId = event.getString("taskId")
                    val actor = event.nullableString("actorId")?.let { memberName(membership, it) }
                        ?: stringResource(R.string.app_name)
                    ActivityEventRow(event.getString("action"), actor, tasks[taskId]?.optString("title"),
                        time.format(acceptedAt), taskId, { onOpen(taskId) })
                }
            }
        }
    }
    }
}

@Composable
private fun ActivityEventRow(action: String, actor: String, taskTitle: String?, time: String, taskId: String, onOpen: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().testTag(if (taskTitle != null) "activity-task-$taskId" else "activity-row-$taskId")
        .then(if (taskTitle != null) Modifier.clickable(onClick = onOpen, role = Role.Button) else Modifier.semantics(mergeDescendants = true) {})
        .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(activityIcon(action), null, Modifier.size(20.dp), tint = muted)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(taskTitle ?: stringResource(R.string.progress_task_unavailable), style = MaterialTheme.typography.titleSmall,
                color = if (taskTitle != null) MaterialTheme.colorScheme.onSurface else muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(activityLabel(action), actor), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Text(time, style = MaterialTheme.typography.labelMedium, color = muted)
    }
}

@Composable
private fun activityIcon(action: String) = when (action) {
    "CompleteTask" -> lineIcon(R.drawable.ic_circle_check)
    "CreateTask", "GenerateRepeat" -> lineIcon(R.drawable.ic_plus)
    "CancelTask", "CancelCleanup", "StopRepeat" -> lineIcon(R.drawable.ic_x)
    "DeleteTask" -> lineIcon(R.drawable.ic_trash_2)
    "ReopenTask", "RestoreTask", "ClearSnooze", "ConfigureRepeat" -> lineIcon(R.drawable.ic_refresh_cw)
    "ClaimTask", "UnclaimTask" -> lineIcon(R.drawable.ic_user)
    "SplitTask", "AddChildren" -> lineIcon(R.drawable.ic_list)
    "SetSnooze" -> lineIcon(R.drawable.ic_calendar)
    "MoveTask" -> lineIcon(R.drawable.ic_chevron_up)
    else -> lineIcon(R.drawable.ic_pencil)
}
