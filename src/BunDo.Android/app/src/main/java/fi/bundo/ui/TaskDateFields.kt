package fi.bundo.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.SharedTaskDetails
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import org.json.JSONObject

/** The app's own calendar, headed by what the day is for. Call the result with the day to start from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberDateChooser(title: Int, selected: (LocalDate) -> Unit): (LocalDate) -> Unit {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    open?.let { day ->
        val state = rememberDatePickerState(LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        val colors = DatePickerDefaults.colors(containerColor = dialogColor())
        DatePickerDialog({ open = null }, shape = RoundedCornerShape(16.dp), colors = colors, confirmButton = {
            ActionPair(Modifier.padding(start = 20.dp, end = 14.dp, bottom = 12.dp), secondary = { OutlinedButton({ open = null }, it) { Text(stringResource(R.string.voice_cancel)) } }) {
                Button({ state.selectedDateMillis?.let { day -> open = null; selected(Instant.ofEpochMilli(day).atZone(ZoneOffset.UTC).toLocalDate()) } },
                    it.testTag("date-choose"), state.selectedDateMillis != null) { Text(stringResource(R.string.when_pick)) }
            }
        }) {
            // The dialog lays its content on top of itself, so the title needs a column of its own.
            Column {
                Text(stringResource(title), Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                // The chosen day is marked in the calendar, so it is not said above it as well.
                DatePicker(state, Modifier.padding(top = 4.dp), title = null, headline = null, showModeToggle = false, colors = colors)
            }
        }
    }
    return { open = it.toString() }
}

/** The app's own clock, in the phone's 12 or 24 hour style. The two rings of 24 hours run together when text is large, so the time is typed there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberTimeChooser(title: Int = R.string.when_time, selected: (LocalTime) -> Unit): (LocalTime) -> Unit {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val day = is24Hour()
    open?.let { time ->
        val start = LocalTime.parse(time)
        val state = rememberTimePickerState(start.hour, start.minute, day)
        BunDialog(stringResource(title), { open = null }, action = stringResource(R.string.when_pick), actionTag = "time-choose", closeTag = "time-cancel",
            onAction = { open = null; selected(LocalTime.of(state.hour, state.minute)) }) {
            Box(Modifier.fillMaxWidth(), Alignment.Center) {
                val colors = TimePickerDefaults.colors(timeSelectorSelectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    timeSelectorSelectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer)
                if (day && LocalDensity.current.fontScale >= 1.5f) TimeInput(state, colors = colors) else TimePicker(state, colors = colors)
            }
        }
    }
    return { open = it.toString() }
}

/** Puts a date, and optionally a time, into the editor's task details. */
internal fun withDue(details: String, date: LocalDate?, time: LocalTime?): String {
    val value = JSONObject(details)
    val zone = value.optJSONObject("due")?.getString("zoneId") ?: value.optString("zoneId", "Europe/Helsinki")
    return value.put("due", if (date == null) JSONObject.NULL else JSONObject().put("kind", if (time == null) "DATE_ONLY" else "DATE_TIME")
        .put("localDate", date.toString()).put("localTime", time?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: JSONObject.NULL)
        .put("zoneId", zone)).toString()
}

/** Today, tomorrow, next Monday or any day, on one line. */
@Composable
internal fun DayChips(date: LocalDate?, today: LocalDate, enabled: Boolean, onDay: (LocalDate) -> Unit) {
    val choose = rememberDateChooser(R.string.when_due, onDay)
    val quick = quickDays(today)
    ChoiceRow(Modifier.selectableGroup()) {
        quick.forEach { (tag, day) ->
            Choice(if (tag == "due-next-week") stringResource(R.string.when_week) else dateText(day, today), { onDay(day) },
                Modifier.testTag(tag), selected = date == day, enabled = enabled)
        }
        Choice(stringResource(R.string.when_choose), { choose(date ?: today) }, Modifier.testTag("due-date"),
            selected = date != null && quick.none { it.second == date }, enabled = enabled, icon = R.drawable.ic_calendar)
    }
}

private fun quickDays(today: LocalDate) = listOf("due-today" to today, "due-tomorrow" to today.plusDays(1),
    "due-next-week" to today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))).distinctBy { it.second }

/** The heading over [DayChips]. A day the chips cannot name is written here, and the date can be taken away. */
@Composable
internal fun DayHeading(title: Int, date: LocalDate?, today: LocalDate, enabled: Boolean, onClear: (() -> Unit)?, clearTag: String = "due-clear") {
    val fade = Modifier.alpha(if (enabled) 1f else .38f)
    // As close to its choices as any other label is to its field. The height stays the same when the date can be cleared.
    Row(Modifier.fillMaxWidth().heightIn(min = 26.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(title), fade.padding(bottom = 4.dp))
        Text(if (date != null && quickDays(today).none { it.second == date }) dateText(date, today) else "", fade.weight(1f).padding(bottom = 3.dp).testTag("due-other"),
            style = MaterialTheme.typography.labelLarge)
        // Drawn low so the heading stays by its choices. Touches still reach 48 dp.
        if (date != null && onClear != null) Text(stringResource(R.string.when_clear), Modifier.offset(x = 10.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled, role = Role.Button, onClick = onClear)
            .padding(horizontal = 10.dp, vertical = 3.dp).testTag(clearTag),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else .38f))
    }
}

/**
 * Dates are one tap. [onChange] also says whether that tap chose a day, so a sheet can close behind it. A date that was only [read]
 * from the title is taken back where it was found, so the heading does not offer to clear it too.
 */
@Composable
internal fun TaskDateFields(title: Int, details: String, enabled: Boolean, read: Boolean = false, onChange: (String, Boolean) -> Unit) {
    val value = JSONObject(details)
    // A stored draft may hold a date the server would refuse. It counts as unset, so another can be chosen.
    val due = value.optJSONObject("due")?.takeIf { runCatching { SharedTaskDetails.normalize(it) }.isSuccess }
    val zone = due?.getString("zoneId") ?: value.optString("zoneId", "Europe/Helsinki")
    val today = LocalDate.now(ZoneId.of(zone))
    val date = due?.getString("localDate")?.let(LocalDate::parse)
    val time = due?.optString("localTime")?.takeIf { it != "null" && it.isNotBlank() }?.let(LocalTime::parse)
    val chooseTime = rememberTimeChooser { onChange(withDue(details, date, it), false) }
    Column {
        DayHeading(title, date, today, enabled, if (read) null else ({ onChange(withDue(details, null, null), false) }))
        DayChips(date, today, enabled) { onChange(withDue(details, it, time), true) }
        if (date != null) Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.when_time), Modifier.weight(1f).alpha(if (enabled) 1f else .38f), style = MaterialTheme.typography.bodyLarge)
            Choice(if (time != null) timeText(time) else stringResource(R.string.detail_add_time), {
                chooseTime(time ?: LocalTime.of(9, 0))
            }, Modifier.testTag("due-time"), enabled = enabled, inset = 14.dp)
            // Its cross is drawn 14 dp inside its own edge, which here lines up with the choices above.
            if (time != null) IconAction(R.drawable.ic_x, stringResource(R.string.detail_date_only), { onChange(withDue(details, date, null), false) },
                Modifier.offset(x = 14.dp).testTag("due-time-clear"), enabled)
        }
        if (due != null) {
            if (zone != ZoneId.systemDefault().id) Text(zone, style = MaterialTheme.typography.bodySmall)
            val adjustment = SharedTaskDetails.normalize(due).optString("adjustment")
            if (adjustment == "GAP_FORWARD" || adjustment == "OVERLAP_EARLIER") Text(stringResource(
                if (adjustment == "GAP_FORWARD") R.string.detail_gap else R.string.detail_overlap), style = MaterialTheme.typography.bodySmall)
        }
        SettingToggleRow(stringResource(R.string.detail_urgent), value.optBoolean("urgent"), {
            onChange(JSONObject(details).put("urgent", it).toString(), false)
        }, Modifier.testTag("task-urgent"), enabled = enabled)
    }
}
