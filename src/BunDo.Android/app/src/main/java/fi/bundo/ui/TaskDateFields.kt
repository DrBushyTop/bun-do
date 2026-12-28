package fi.bundo.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.SharedTaskDetails
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

internal fun chooseDate(context: Context, current: LocalDate, selected: (LocalDate) -> Unit) {
    DatePickerDialog(context, { _, year, month, day -> selected(LocalDate.of(year, month + 1, day)) },
        current.year, current.monthValue - 1, current.dayOfMonth).show()
}
internal fun chooseTime(context: Context, current: LocalTime, selected: (LocalTime) -> Unit) {
    TimePickerDialog(context, { _, hour, minute -> selected(LocalTime.of(hour, minute)) },
        current.hour, current.minute, DateFormat.is24HourFormat(context)).show()
}

/** Puts a date, and optionally a time, into the editor's task details. */
internal fun withDue(details: String, date: LocalDate?, time: LocalTime?): String {
    val value = JSONObject(details)
    val zone = value.optJSONObject("due")?.getString("zoneId") ?: value.optString("zoneId", "Europe/Helsinki")
    return value.put("due", if (date == null) JSONObject.NULL else JSONObject().put("kind", if (time == null) "DATE_ONLY" else "DATE_TIME")
        .put("localDate", date.toString()).put("localTime", time?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: JSONObject.NULL)
        .put("zoneId", zone)).toString()
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun DayChips(date: LocalDate?, today: LocalDate, enabled: Boolean, onDay: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
    val quick = listOf("due-today" to today, "due-tomorrow" to today.plusDays(1), "due-next-week" to monday).distinctBy { it.second }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        quick.forEach { (tag, day) ->
            FilterChip(selected = date == day, enabled = enabled, modifier = Modifier.heightIn(min = 40.dp).testTag(tag), onClick = { onDay(day) },
                label = { Text(if (tag == "due-next-week") stringResource(R.string.when_week) else dateText(day, today)) })
        }
        val other = date != null && quick.none { it.second == date }
        FilterChip(selected = other, enabled = enabled, modifier = Modifier.heightIn(min = 40.dp).testTag("due-date"),
            onClick = { chooseDate(context, date ?: today, onDay) },
            label = { Text(if (other) dateText(date!!, today) else stringResource(R.string.when_choose)) })
    }
}

/** Dates are one tap. [onDate] tells the caller a day was chosen, so a sheet can close behind it. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun TaskDateFields(details: String, creating: Boolean, enabled: Boolean, placement: Boolean = true, onDate: () -> Unit = {}, onChange: (String) -> Unit) {
    val value = JSONObject(details)
    // A stored draft may hold a date the server would refuse. It counts as unset, so another can be chosen.
    val due = value.optJSONObject("due")?.takeIf { runCatching { SharedTaskDetails.normalize(it) }.isSuccess }
    val zone = due?.getString("zoneId") ?: value.optString("zoneId", "Europe/Helsinki")
    val today = LocalDate.now(ZoneId.of(zone))
    val context = LocalContext.current
    val date = due?.getString("localDate")?.let(LocalDate::parse)
    val time = due?.optString("localTime")?.takeIf { it != "null" && it.isNotBlank() }?.let(LocalTime::parse)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        DayChips(date, today, enabled) { onDate(); onChange(withDue(details, it, time)) }
        if (date != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = time != null, enabled = enabled, modifier = Modifier.heightIn(min = 40.dp).testTag("due-time"), onClick = {
                chooseTime(context, time ?: LocalTime.of(9, 0)) { onChange(withDue(details, date, it)) }
            }, label = { Text(if (time != null) due.getString("localTime") else stringResource(R.string.detail_add_time)) })
            if (time != null) TextButton(enabled = enabled, onClick = { onChange(withDue(details, date, null)) }) { Text(stringResource(R.string.detail_date_only)) }
            TextButton(enabled = enabled, modifier = Modifier.testTag("due-clear"), onClick = { onChange(withDue(details, null, null)) }) {
                Text(stringResource(R.string.detail_remove_due))
            }
        }
        if (due != null) {
            if (zone != ZoneId.systemDefault().id) Text(zone, style = MaterialTheme.typography.bodySmall)
            val adjustment = SharedTaskDetails.normalize(due).optString("adjustment")
            if (adjustment == "GAP_FORWARD" || adjustment == "OVERLAP_EARLIER") Text(stringResource(
                if (adjustment == "GAP_FORWARD") R.string.detail_gap else R.string.detail_overlap), style = MaterialTheme.typography.bodySmall)
        }
        SettingToggleRow(stringResource(R.string.detail_urgent), value.optBoolean("urgent"), {
            onChange(JSONObject(details).put("urgent", it).toString())
        }, Modifier.testTag("task-urgent"), enabled = enabled)
        if (placement && creating) Text(stringResource(if (SharedTaskDetails.expedited(value))
            R.string.detail_priority_position else R.string.detail_append_position), modifier = Modifier.testTag("placement-hint"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
