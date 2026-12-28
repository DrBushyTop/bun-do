package fi.bundo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.TaskBrief
import fi.bundo.data.nullableString
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import org.json.JSONObject

@Composable
internal fun repeatLabel(rule: JSONObject): String = if (rule.optString("frequency") == "WEEKLY")
    stringResource(R.string.repeat_on_weekday, DayOfWeek.of(rule.getInt("weekday")).getDisplayName(TextStyle.FULL, LocalResources.current.configuration.locales[0]))
    else stringResource(R.string.repeat_daily)

/** The first tap on a rhythm binds the edit to the task as shown, so a concurrent change is caught when saving. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SharedRepeatControls(task: JSONObject, membership: JSONObject?, enabled: Boolean, failed: Boolean = false,
    onEditing: (Boolean) -> Unit = {}, onSave: (String, String?) -> Unit) {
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
    // The same fields as a task. The stored text changes only when one of them does.
    var brief by remember(basis) { mutableStateOf(TaskBrief.parse(description)) }
    fun change(next: TaskBrief) { brief = next; description = next.compose() }
    val zone = rule?.getString("zoneId") ?: membership?.optString("timeZoneId")?.ifEmpty { null } ?: "Europe/Helsinki"
    val locale = LocalResources.current.configuration.locales[0]
    var picked by remember(task.getString("id")) { mutableStateOf<Pair<String, Int>?>(null) }
    fun pick(next: String, day: Int = weekday) { if (basis == null) basis = task.toString(); picked = next to day }
    fun never() { if (active || running) pick("") else { basis = null; picked = null } }
    val report by rememberUpdatedState(onEditing)
    LaunchedEffect(basis != null) { report(basis != null) }
    LaunchedEffect(basis, picked) { picked?.let { (next, day) -> frequency = next; weekday = day } }
    // A save that did not get through leaves what was chosen in place and says so by the buttons.
    var tried by remember(basis) { mutableStateOf(false) }
    val failure: @Composable () -> Unit = { if (tried && failed) ConnectionNote(stringResource(R.string.repeat_failed), Modifier.padding(vertical = 8.dp).testTag("repeat-failed")) }
    val cancel: @Composable (Modifier) -> Unit = { modifier -> OutlinedButton({ basis = null; picked = null }, modifier.testTag("repeat-cancel"), enabled) { Text(stringResource(R.string.voice_cancel)) } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (open || active) ChoiceRow(Modifier.selectableGroup()) {
            Choice(stringResource(R.string.when_repeat_off), ::never, Modifier.testTag("repeat-never"), frequency.isEmpty(), enabled)
            Choice(stringResource(R.string.repeat_daily), { pick("DAILY") }, Modifier.testTag("repeat-daily"), frequency == "DAILY", enabled)
            Choice(stringResource(R.string.repeat_weekly), { pick("WEEKLY") }, Modifier.testTag("repeat-weekly"), frequency == "WEEKLY", enabled)
        }
        // Seven days share a narrow phone only when each may be a little under 48 dp wide. Touches still reach that far down.
        if (frequency == "WEEKLY") CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) { ChoiceRow(Modifier.selectableGroup(), gap = 4.dp) {
            for (day in 1..7) {
                val name = DayOfWeek.of(day).getDisplayName(TextStyle.FULL, locale)
                Choice(DayOfWeek.of(day).getDisplayName(TextStyle.SHORT_STANDALONE, locale), { pick("WEEKLY", day) },
                    Modifier.testTag("repeat-day-$day").semantics { contentDescription = name }, weekday == day, enabled, inset = 4.dp)
            }
        } }
        basis?.takeIf { frequency.isNotEmpty() }?.let { displayed ->
            HelpDisclosure(stringResource(R.string.when_repeat_text), Modifier.testTag("repeat-text")) {
                OutlinedTextField(value = title, onValueChange = { title = it }, enabled = enabled,
                    label = { Text(stringResource(R.string.repeat_title)) }, modifier = Modifier.fillMaxWidth().testTag("repeat-title"))
                NextStepField(brief.next, { change(brief.copy(next = it)) }, Modifier.testTag("repeat-next"), enabled)
                OutlinedTextField(value = brief.why, onValueChange = { change(brief.copy(why = it)) }, enabled = enabled,
                    label = { Text(stringResource(R.string.task_why)) }, modifier = Modifier.fillMaxWidth().testTag("repeat-why"))
                LinksField(brief.links, { change(brief.copy(links = it)) }, Modifier.testTag("repeat-links"), enabled)
                BriefCount(description)
            }
            val notes = listOfNotNull(if (active) stringResource(R.string.repeat_edit_explanation) else null,
                if (zone != ZoneId.systemDefault().id) stringResource(R.string.repeat_zone, zone) else null)
            if (notes.isNotEmpty()) Text(notes.joinToString(" "), Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            failure()
            ActionPair(Modifier.padding(top = 8.dp), secondary = cancel) { modifier -> Button(enabled = enabled && fi.bundo.data.InboxLimits.valid(title, description),
                modifier = modifier.testTag("repeat-save"), onClick = {
                    tried = true
                    onSave(displayed, JSONObject().put("frequency", frequency).put("weekday", if (frequency == "WEEKLY") weekday else JSONObject.NULL)
                        .put("zoneId", zone).put("title", title).put("description", description.ifBlank { null } ?: JSONObject.NULL).toString())
                }) { Text(stringResource(R.string.repeat_save)) } }
        }
        if (active && frequency.isEmpty()) failure()
        if (active && frequency.isEmpty()) ActionPair(Modifier.padding(top = 8.dp), secondary = cancel) { modifier -> Button(enabled = enabled, modifier = modifier.testTag("repeat-stop"),
            onClick = { tried = true; onSave(basis ?: task.toString(), null) }) { Text(stringResource(R.string.repeat_stop)) } }
    }
}
