package fi.bundo

import fi.bundo.data.QuickEntry
import fi.bundo.data.TaskBrief
import fi.bundo.data.TaskLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class TaskBriefTest {
    @Test fun briefSurvivesBeingStoredAsADescription() {
        for (brief in listOf(TaskBrief(), TaskBrief(why = "The key expires"), TaskBrief(next = "Open the vault"),
            TaskBrief(links = "https://example.com/a"),
            TaskBrief("The key expires.\n\nNobody else has access.", "Open the vault",
                "https://dev.azure.com/o/p/_workitems/edit/4127\nhttps://example.com/b"),
            // The reason may itself quote an arrow. The last one is the step.
            TaskBrief("→ was the old plan", "Open the vault")))
            assertEquals(brief, TaskBrief.parse(brief.compose()))
    }

    @Test fun ordinaryDescriptionsStayWholeReasons() {
        val text = "Milk\n  Bread, see https://example.com/list.\n→"
        assertEquals(TaskBrief(why = text), TaskBrief.parse(text))
        assertEquals(listOf("https://example.com/list"), TaskBrief.linksIn(text).map { it.url })
    }

    @Test fun typedFieldsAreTidiedWithoutLosingText() {
        assertEquals("Why\n\n→ One two\n\nhttps://github.com/o/r/pull/2\nAB#12",
            TaskBrief(" Why \n", " One\n two ", "github.com/o/r/pull/2\n\nhttps://github.com/o/r/pull/2\nAB#12").compose())
    }

    @Test fun linksAreNamedTheWayPeopleSayThem() {
        fun check(url: String, label: String, kind: TaskLink.Kind) {
            assertEquals(label, TaskLink(url).label); assertEquals(kind, TaskLink(url).kind)
        }
        check("https://dev.azure.com/org/project/_workitems/edit/4127", "AB#4127", TaskLink.Kind.TICKET)
        check("https://dev.azure.com/org/project/_git/repo/pullrequest/88?_a=files", "PR 88", TaskLink.Kind.CHANGE)
        check("https://github.com/org/repo/pull/212/files", "repo #212", TaskLink.Kind.CHANGE)
        check("https://github.com/org/repo/issues/9#comment", "repo #9", TaskLink.Kind.TICKET)
        check("https://linear.app/team/issue/ops-212/title", "OPS-212", TaskLink.Kind.TICKET)
        check("https://team.atlassian.net/browse/WEB-7", "WEB-7", TaskLink.Kind.TICKET)
        check("https://www.example.com?a=1", "example.com", TaskLink.Kind.PAGE)
        check("https://github.com@evil.example/o/r/pull/1", "evil.example", TaskLink.Kind.PAGE)
    }
}

class QuickEntryTest {
    private val monday = LocalDate.of(2026, 12, 28)
    private fun check(text: String, title: String, date: String?, time: String? = null) {
        val entry = QuickEntry.parse(text, monday)
        assertEquals(text, title, entry.title)
        assertEquals(text, date?.let(LocalDate::parse), entry.date)
        assertEquals(text, time?.let(LocalTime::parse), entry.time)
    }

    @Test fun datesAtTheEndAreTakenOut() {
        check("Renew the certificate tomorrow", "Renew the certificate", "2026-12-29")
        check("Renew the certificate by Friday", "Renew the certificate", "2027-01-01")
        check("Renew the certificate next friday at 14:30", "Renew the certificate", "2027-01-08", "14:30")
        check("Call the bank, today at 5pm", "Call the bank", "2026-12-28", "17:00")
        check("Send slides on 3 Jan", "Send slides", "2027-01-03")
        check("Send slides Dec 30", "Send slides", "2026-12-30")
        check("Send slides in 2 weeks", "Send slides", "2027-01-11")
        check("Vie paperit huomenna klo 9", "Vie paperit", "2026-12-29", "09:00")
        check("Vie paperit perjantaihin mennessä", "Vie paperit", "2027-01-01")
        check("Vie paperit keskiviikkoon mennessä", "Vie paperit", "2026-12-30")
        check("Vie paperit ensi viikolla", "Vie paperit", "2027-01-04")
        check("Vie paperit 3.1.", "Vie paperit", "2027-01-03")
        check("Vie paperit 3.1.2028", "Vie paperit", "2028-01-03")
        check("Vie paperit 6. tammikuuta", "Vie paperit", "2027-01-06")
        check("Vie paperit 2 päivän päästä", "Vie paperit", "2026-12-30")
    }

    @Test fun unmistakableWordsAlsoLead() {
        check("Huomenna soita isännöitsijälle", "Soita isännöitsijälle", "2026-12-29")
        check("Perjantaina vie paperit", "Vie paperit", "2027-01-01")
    }

    @Test fun namesAndImpossibleDatesAreLeftAlone() {
        for (text in listOf("Friday report", "Write the Friday report", "Tomorrow", "Upgrade to 1.13.", "Pay 31.2.",
            "Meet at 25", "Call today at 25", "Buy milk", "Read chapter 3")) check(text, text, null)
    }

    @Test fun linksLeaveTheTitle() {
        val entry = QuickEntry.parse("Review https://github.com/o/r/pull/7 tomorrow", monday)
        assertEquals("Review", entry.title)
        assertEquals(monday.plusDays(1), entry.date)
        assertEquals(listOf("https://github.com/o/r/pull/7"), entry.links)
        val bare = QuickEntry.parse("https://dev.azure.com/o/p/_workitems/edit/4127", monday)
        assertEquals("AB#4127", bare.title)
        assertNull(bare.date)
    }
}
