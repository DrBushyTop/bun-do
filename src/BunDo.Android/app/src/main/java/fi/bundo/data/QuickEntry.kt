package fi.bundo.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * Picks the date and links out of one typed line, in Finnish or English whatever the app language is.
 * Dates count only at the end of the line or, for unmistakable words, at its start. A date in the
 * middle is usually part of the task's name.
 */
data class QuickEntry(val title: String, val date: LocalDate? = null, val time: LocalTime? = null,
    val links: List<String> = emptyList()) {

    companion object {
        /** [bare] is what may stand before a time without "at": nothing after words like "tomorrow 10", but
         * "Friday 13" needs minutes or am/pm to be one. [evening]: "tonight 8" is 20:00. */
        private class Rule(pattern: String, val leads: Boolean = false, bare: String = if (leads) "|" else "", val evening: Boolean = false, val date: (List<String>, LocalDate) -> LocalDate?) {
            private val count = Regex("$pattern|").find("")!!.groupValues.size - 1
            private val clock = "(\\d{1,2})(?:[.:](\\d{2}))?\\s?(am|pm)?"
            private val named = "(?:at|klo|kello)\\s+"
            private val end = Regex("(?:(?:^|[\\s,]+)$named$clock)?(?:^|[\\s,]+)(?:(?:on|by|before|due)\\s+)?(?:$pattern)(?:\\s+menness[äÄ])?" +
                "(?:\\s+(?:$named$bare)$clock)?[.!]?$", RegexOption.IGNORE_CASE)
            private val start = Regex("^(?:$pattern)(?:\\s+$named$clock)?[,:]?\\s+(?=\\S)", RegexOption.IGNORE_CASE)

            fun find(text: String, today: LocalDate): QuickEntry? {
                for ((match, leading) in listOfNotNull(end.find(text)?.to(false), if (leads) start.find(text)?.to(true) else null)) {
                    val groups = match.groupValues.drop(1)
                    val before = if (leading) emptyList() else groups.take(3)
                    val date = runCatching { date(groups.drop(before.size).take(count).map(String::lowercase), today) }.getOrNull()
                        // A date that has passed, or one centuries away, is a name or a version number.
                        ?.takeIf { it >= today && it <= today.plusYears(20) } ?: continue
                    val after = groups.drop(before.size + count)
                    if (before.firstOrNull().orEmpty().isNotEmpty() && after.first().isNotEmpty()) continue
                    val (hour, minute, half) = if (after.first().isEmpty() && before.isNotEmpty()) before else after
                    val time = if (hour.isEmpty()) null else runCatching {
                        val value = hour.toInt()
                        if (half.isNotEmpty()) require(value in 1..12)
                        LocalTime.of(if (half.isEmpty()) value + (if (evening && value in 1..11) 12 else 0) else value % 12 + if (half.equals("pm", true)) 12 else 0,
                            minute.ifEmpty { "0" }.toInt())
                    }.getOrNull() ?: continue
                    val title = text.removeRange(match.range).trim().trimEnd(',').trim()
                    // "Tomorrow" alone is a title, not an empty task with a date.
                    if (title.isNotEmpty()) return QuickEntry(if (leading && title.substringBefore(' ').none(Char::isUpperCase)) title.replaceFirstChar { it.titlecase() } else title, date, time)
                }
                return null
            }
        }

        private val days = listOf("monday" to "maanantai", "tuesday" to "tiistai", "wednesday" to "keskiviikko",
            "thursday" to "torstai", "friday" to "perjantai", "saturday" to "lauantai", "sunday" to "sunnuntai")
        private val english = days.joinToString("|") { it.first }
        private val finnish = days.joinToString("|") { it.second }
        private val months = listOf("jan" to "tammi", "feb" to "helmi", "mar" to "maalis", "apr" to "huhti", "may" to "touko",
            "jun" to "kes[äÄ]", "jul" to "hein[äÄ]", "aug" to "elo", "sep" to "syys", "oct" to "loka", "nov" to "marras", "dec" to "joulu")
        private const val MONTH = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"

        private fun day(name: String) = DayOfWeek.of(days.indexOfFirst { name.startsWith(it.first) || name.startsWith(it.second) } + 1)
        private fun nextWeek(today: LocalDate, day: DayOfWeek) =
            today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusDays(day.value - 1L)
        /** A date without a year means the next time it comes around. */
        private fun calendar(day: String, month: Int, year: String, today: LocalDate): LocalDate {
            if (year.isNotEmpty()) return LocalDate.of(year.toInt(), month, day.toInt())
            val date = LocalDate.of(today.year, month, day.toInt())
            return if (date < today) date.plusYears(1) else date
        }
        private fun month(name: String) = months.indexOfFirst { (en, fi) -> name.startsWith(en) || Regex(fi).matches(name) } + 1

        private val rules = listOf(
            Rule("(?:day after tomorrow|ylihuomenna)", leads = true) { _, today -> today.plusDays(2) },
            Rule("(?:tomorrow|huomenna|huomiseksi)", leads = true) { _, today -> today.plusDays(1) },
            Rule("(?:tonight|t[äÄ]n[äÄ] iltana|illalla)", leads = true, evening = true) { _, today -> today },
            Rule("(?:today|t[äÄ]n[äÄ][äÄ]n)", leads = true) { _, today -> today },
            Rule("(?:next week|ensi viikolla)") { _, today -> nextWeek(today, DayOfWeek.MONDAY) },
            Rule("(?:(?:this )?weekend|viikonloppuna)") { _, today -> today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY)) },
            Rule("(?:next ($english)|ensi ($finnish)na)", leads = true) { (en, fi), today -> nextWeek(today, day(en + fi)) },
            Rule("(?:($finnish)(?:na|ksi|hin|on))", leads = true) { (name), today -> today.with(TemporalAdjusters.next(day(name))) },
            Rule("(?:(?:this )?($english))", bare = "|(?=\\d{1,2}(?:[.:]\\d{2}|\\s?[ap]m))") { (name), today -> today.with(TemporalAdjusters.next(day(name))) },
            Rule("(?:in (\\d{1,2}) (day|week)s?)") { (count, unit), today ->
                if (unit == "day") today.plusDays(count.toLong()) else today.plusWeeks(count.toLong()) },
            Rule("(?:(\\d{1,2}) (p[äÄ]iv[äÄ]n|viikon) p[äÄ][äÄ]st[äÄ])") { (count, unit), today ->
                if (unit.startsWith("p")) today.plusDays(count.toLong()) else today.plusWeeks(count.toLong()) },
            Rule("(\\d{4})-(\\d{2})-(\\d{2})") { (year, month, day), _ -> LocalDate.of(year.toInt(), month.toInt(), day.toInt()) },
            Rule("(\\d{1,2})\\.\\s?(\\d{1,2})\\.(\\d{4})?") { (day, month, year), today -> calendar(day, month.toInt(), year, today) },
            Rule("(\\d{1,2})\\.\\s?(${months.joinToString("|") { it.second }})kuuta(?:\\s+(\\d{4}))?") { (day, name, year), today ->
                calendar(day, month(name), year, today) },
            Rule("(\\d{1,2})(?:st|nd|rd|th)?\\s+$MONTH(?:\\s+(\\d{4}))?") { (day, name, year), today -> calendar(day, month(name), year, today) },
            Rule("$MONTH\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s+(\\d{4}))?") { (name, day, year), today -> calendar(day, month(name), year, today) },
        )

        fun parse(text: String, today: LocalDate): QuickEntry {
            val links = TaskBrief.addresses(text)
            val words = if (links.isEmpty()) text.trim() else TaskBrief.withoutLinks(text)
            if (words.isEmpty()) return QuickEntry(links.firstOrNull()?.let { TaskLink(it).label }.orEmpty(), links = links)
            val dated = rules.firstNotNullOfOrNull { it.find(words, today) }
            return dated?.copy(links = links) ?: QuickEntry(words, links = links)
        }
    }
}
