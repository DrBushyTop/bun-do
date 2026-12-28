package fi.bundo.ui

import android.content.Context
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import fi.bundo.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import org.json.JSONObject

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
    fun pattern(skeleton: String) = date.format(localPattern(locale, skeleton))
    return when (ChronoUnit.DAYS.between(today, date)) {
        0L -> stringResource(R.string.detail_today)
        1L -> stringResource(R.string.detail_tomorrow)
        -1L -> stringResource(R.string.due_yesterday)
        in 2L..6L -> date.dayOfWeek.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) }
        else -> pattern(if (date.year == today.year) "dMMM" else "dMMMy")
    }
}

private fun localPattern(locale: Locale, skeleton: String) = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

/** The phone's own clock setting decides between 9:00 AM and 9.00. Without one it is the habit of the app's language. */
private fun is24Hour(context: Context, locale: Locale): Boolean = when (Settings.System.getString(context.contentResolver, Settings.System.TIME_12_24)) {
    "24" -> true
    "12" -> false
    else -> DateFormat.getBestDateTimePattern(locale, "jm").let { 'H' in it || 'k' in it }
}

@Composable
internal fun is24Hour(): Boolean = is24Hour(LocalContext.current, LocalResources.current.configuration.locales[0])

@Composable
private fun clock() = if (is24Hour()) "Hm" else "hm"

@Composable
internal fun timeText(time: LocalTime): String = time.format(localPattern(LocalResources.current.configuration.locales[0], clock()))

/** When something happened or ends: Dec 28, 9:00 AM. The year appears only when it is not this one. */
@Composable
internal fun momentText(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
    momentText(LocalContext.current, LocalResources.current.configuration.locales[0], at, zone)

internal fun momentText(context: Context, locale: Locale, at: Instant, zone: ZoneId): String {
    val local = at.atZone(zone)
    val skeleton = (if (local.year == LocalDate.now(zone).year) "dMMM" else "dMMMy") + if (is24Hour(context, locale)) "Hm" else "hm"
    return local.format(localPattern(locale, skeleton))
}

/** Sep 1 – 30. What the two days share is said once. */
@Composable
internal fun rangeText(start: LocalDate, end: LocalDate): String {
    fun millis(day: LocalDate) = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val format = android.icu.text.DateIntervalFormat.getInstance("dMMM", LocalResources.current.configuration.locales[0])
    format.timeZone = android.icu.util.TimeZone.GMT_ZONE
    return format.format(android.icu.util.DateInterval(millis(start), millis(end)))
}

/** A deadline in words. The time zone is named only when it is not the phone's own. */
@Composable
internal fun dueLabel(due: JSONObject): String {
    val zone = due.getString("zoneId")
    val date = dateText(LocalDate.parse(due.getString("localDate")), LocalDate.now(ZoneId.of(zone)))
    return zoned(listOfNotNull(date, dueTime(due)?.let { timeText(it) }).joinToString(" "), zone)
}

/** The time of a deadline that has one. */
internal fun dueTime(due: JSONObject): LocalTime? = due.optString("localTime").takeIf { due.optString("kind") == "DATE_TIME" }?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

internal fun zoned(text: String, zone: String) = if (zone == ZoneId.systemDefault().id) text else "$text ($zone)"

@Composable
internal fun lateLabel(due: LocalDate, today: LocalDate): String? {
    val days = ChronoUnit.DAYS.between(due, today).toInt()
    return if (days < 1) null else pluralStringResource(R.plurals.due_late, days, days)
}
