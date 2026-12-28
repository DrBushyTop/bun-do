package fi.bundo.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import fi.bundo.R
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit

internal enum class TaskGroup(val title: Int) {
    TODAY(R.string.group_today), WEEK(R.string.group_week), ANY(R.string.group_any), LATER(R.string.group_later);

    companion object {
        fun of(due: LocalDate?, urgent: Boolean, waiting: Boolean, today: LocalDate) = when {
            waiting || urgent || due != null && due <= today -> TODAY
            due == null -> ANY
            due <= today.plusDays(7) -> WEEK
            else -> LATER
        }
    }
}

/** Today, Tomorrow, Friday, 3 Jan. The year appears only when it is not this one. */
@Composable
internal fun dateText(date: LocalDate, today: LocalDate): String {
    val locale = LocalResources.current.configuration.locales[0]
    fun pattern(skeleton: String) = date.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton), locale))
    return when (ChronoUnit.DAYS.between(today, date)) {
        0L -> stringResource(R.string.detail_today)
        1L -> stringResource(R.string.detail_tomorrow)
        -1L -> stringResource(R.string.due_yesterday)
        in 2L..6L -> date.dayOfWeek.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) }
        else -> pattern(if (date.year == today.year) "dMMM" else "dMMMy")
    }
}

/** A deadline in words. The time zone is named only when it is not the phone's own. */
@Composable
internal fun dueLabel(due: JSONObject): String {
    val zone = due.getString("zoneId")
    val date = dateText(LocalDate.parse(due.getString("localDate")), LocalDate.now(ZoneId.of(zone)))
    return zoned(listOfNotNull(date, due.optString("localTime").takeIf { due.optString("kind") == "DATE_TIME" }).joinToString(" "), zone)
}

internal fun zoned(text: String, zone: String) = if (zone == ZoneId.systemDefault().id) text else "$text ($zone)"

@Composable
internal fun lateLabel(due: LocalDate, today: LocalDate): String? {
    val days = ChronoUnit.DAYS.between(due, today).toInt()
    return if (days < 1) null else pluralStringResource(R.plurals.due_late, days, days)
}
