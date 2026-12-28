package fi.bundo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.nullableString
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle

@Composable
internal fun repeatLabel(rule: JSONObject): String = if (rule.optString("frequency") == "WEEKLY")
    stringResource(R.string.repeat_on_weekday, DayOfWeek.of(rule.getInt("weekday")).getDisplayName(TextStyle.FULL, LocalConfiguration.current.locales[0]))
    else stringResource(R.string.repeat_daily)

/** The first tap on a rhythm binds the edit to the task as shown, so a concurrent change is caught when saving. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SharedRepeatControls(task: JSONObject, membership: JSONObject?, enabled: Boolean,
    onSave: (String, String?) -> Unit) {
    if (!task.isNull("parentId") || !task.isNull("deletion")) return
    if (task.optBoolean("repeatPending")) {
        Text(stringResource(R.string.repeat_pending))
        return
    }
    val open = task.optString("lifecycle", "OPEN") == "OPEN"
    val active = task.optJSONObject("repeat")?.optBoolean("active") == true
    var basis by remember(task.getString("id")) { mutableStateOf<String?>(null) }
    val original = remember(basis, task) { basis?.let(::JSONObject) ?: task }
    val saved = original.optJSONObject("repeat")
    val rule = saved?.optJSONObject("rule")
    val running = saved?.optBoolean("active") == true
    val today = LocalDate.now().dayOfWeek.value
    var frequency by remember(basis) { mutableStateOf(if (running) rule?.optString("frequency") ?: "" else "") }
    var weekday by remember(basis) { mutableIntStateOf(rule?.optInt("weekday", today)?.takeIf { it in 1..7 } ?: today) }
    var title by remember(basis) { mutableStateOf(saved?.optString("title") ?: original.getString("title")) }
    var description by remember(basis) { mutableStateOf(if (saved != null) saved.nullableString("description").orEmpty() else original.nullableString("description").orEmpty()) }
    val zone = rule?.getString("zoneId") ?: membership?.optString("timeZoneId") ?: "Europe/Helsinki"
    val locale = LocalConfiguration.current.locales[0]
    var picked by remember(task.getString("id")) { mutableStateOf<Pair<String, Int>?>(null) }
    fun pick(next: String, day: Int = weekday) { if (basis == null) basis = task.toString(); picked = next to day }
    LaunchedEffect(basis, picked) { picked?.let { (next, day) -> frequency = next; weekday = day } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!active && basis == null) Text(stringResource(R.string.when_repeat_off), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (open || active) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = frequency == "DAILY", onClick = { pick("DAILY") }, enabled = enabled, modifier = Modifier.heightIn(min = 40.dp).testTag("repeat-daily"),
                label = { Text(stringResource(R.string.repeat_daily)) })
            FilterChip(selected = frequency == "WEEKLY", onClick = { pick("WEEKLY") }, enabled = enabled,
                modifier = Modifier.heightIn(min = 40.dp).testTag("repeat-weekly"), label = { Text(stringResource(R.string.repeat_weekly)) })
        }
        if (frequency == "WEEKLY") FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (day in 1..7) {
                val name = DayOfWeek.of(day).getDisplayName(TextStyle.FULL, locale)
                FilterChip(selected = weekday == day, enabled = enabled, onClick = { pick("WEEKLY", day) },
                    modifier = Modifier.heightIn(min = 40.dp).testTag("repeat-day-$day").semantics { contentDescription = name },
                    label = { Text(DayOfWeek.of(day).getDisplayName(TextStyle.SHORT, locale)) })
            }
        }
        basis?.let { displayed ->
            HelpDisclosure(stringResource(R.string.when_repeat_text), Modifier.testTag("repeat-text")) {
                OutlinedTextField(value = title, onValueChange = { title = it }, enabled = enabled,
                    label = { Text(stringResource(R.string.repeat_title)) }, modifier = Modifier.fillMaxWidth().testTag("repeat-title"))
                OutlinedTextField(value = description, onValueChange = { description = it }, enabled = enabled,
                    label = { Text(stringResource(R.string.repeat_description)) }, modifier = Modifier.fillMaxWidth())
            }
            Text(stringResource(R.string.repeat_explanation, zone) + " " + stringResource(R.string.repeat_edit_explanation),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(enabled = enabled && frequency.isNotEmpty() && fi.bundo.data.InboxLimits.valid(title, description),
                modifier = Modifier.testTag("repeat-save"), onClick = {
                    onSave(displayed, JSONObject().put("frequency", frequency).put("weekday", if (frequency == "WEEKLY") weekday else JSONObject.NULL)
                        .put("zoneId", zone).put("title", title).put("description", description.ifBlank { null } ?: JSONObject.NULL).toString())
                }) { Text(stringResource(R.string.repeat_save)) }
        }
        if (active) TextButton(enabled = enabled, modifier = Modifier.testTag("repeat-stop"),
            onClick = { onSave(basis ?: task.toString(), null) }) { Text(stringResource(R.string.repeat_stop)) }
    }
}
