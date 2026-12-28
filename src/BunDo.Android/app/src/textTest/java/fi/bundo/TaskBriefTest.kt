package fi.bundo

import fi.bundo.data.QuickEntry
import fi.bundo.data.TaskBrief
import fi.bundo.data.TaskLink
import fi.bundo.data.VoiceDraft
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

    @Test fun closingMarksBelongToTheAddressOnlyWhenItOpenedThem() {
        fun links(text: String) = TaskBrief.linksIn(text).map { it.url }
        assertEquals(listOf("https://en.wikipedia.org/wiki/Helsinki_(disambiguation)"), links("Read https://en.wikipedia.org/wiki/Helsinki_(disambiguation)."))
        assertEquals(listOf("https://example.com/a"), links("Read this (https://example.com/a)."))
        assertEquals("Read this", TaskBrief.withoutLinks("Read this (https://example.com/a)"))
        for (typed in listOf("www.example.com", "example.com", "example.com?x=1", "www.example.com:8080", "example.com/a"))
            assertEquals("https://$typed", TaskBrief.parse(TaskBrief(links = typed).compose()).links)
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

class SpokenTaskTest {
    private val spoken = LocalDate.of(2026, 12, 28)
    @Test fun aSpokenDayCountsFromTheDayItWasSaid() {
        val draft = VoiceDraft("Call mum tomorrow", "Call mum tomorrow")
        assertEquals("2026-12-29", draft.due(spoken))
        assertEquals("Call mum" to "2026-12-29", draft.withDue(spoken).let { it.title to it.dueDate })
    }

    @Test fun aLinkInASpokenTitleMovesBesideIt() {
        val saved = VoiceDraft("", "Check https://a.example/t/1 tomorrow", "Because").withDue(spoken)
        assertEquals("Check", saved.title)
        assertEquals(TaskBrief("Because", "", "https://a.example/t/1"), TaskBrief.parse(saved.description))
    }

    @Test fun aRevisionKeepsTheDayUnlessItNamesAnother() {
        val draft = VoiceDraft("Remember to call mum tomorrow because of the cake", "Call mum tomorrow")
        fun revised(title: String, from: VoiceDraft = draft) = from.revised(from.copy(title = title), "Shorter", spoken).withDue(spoken)
        assertEquals("Call mum" to "2026-12-29", revised("Call mum").let { it.title to it.dueDate })
        assertEquals("Call mum" to "2026-12-29", revised("Call mum tomorrow").let { it.title to it.dueDate })
        assertEquals("Call mum" to "2027-01-01", revised("Call mum on Friday").let { it.title to it.dueDate })
        assertEquals("", revised("Call mum", draft.copy(dueDate = "")).dueDate)
        for (chosen in listOf("", "2027-01-05")) assertEquals(chosen, revised("Call mum about the cake tomorrow", draft.copy(dueDate = chosen)).dueDate)
        val timed = VoiceDraft("", "Call mum tomorrow at 10")
        assertEquals("Call mum" to "2026-12-29T10:00", revised("Call mum tomorrow", timed).let { it.title to it.dueDate })
        assertEquals("Call mum" to "2026-12-29T11:00", revised("Call mum tomorrow at 11", timed).let { it.title to it.dueDate })
        assertEquals("2027-01-05", revised("Call mum", draft.copy(dueDate = "2027-01-05")).dueDate)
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
        check("Dentist tomorrow 10", "Dentist", "2026-12-29", "10:00")
        check("Dentist friday 10:30", "Dentist", "2027-01-01", "10:30")
        check("Dentist at 10 tomorrow", "Dentist", "2026-12-29", "10:00")
        check("Hammaslääkäri huomenna 10", "Hammaslääkäri", "2026-12-29", "10:00")
        check("Hammaslääkäri klo 9.15 huomenna", "Hammaslääkäri", "2026-12-29", "09:15")
        check("Call mum tonight 8", "Call mum", "2026-12-28", "20:00")
        check("Soita äidille tänä iltana klo 8", "Soita äidille", "2026-12-28", "20:00")
        check("Dentist friday 5pm", "Dentist", "2027-01-01", "17:00")
        check("tomorrow iPhone repair", "iPhone repair", "2026-12-29")
        check("iPhone repair tomorrow", "iPhone repair", "2026-12-29")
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
        for (text in listOf("Upgrade the server to 8.1.1234", "Compare with 2026-12-27", "Find the bill of 3.1.2020", "Meet at 9 tomorrow at 10", "Pay next week 10", "Watch Friday 13", "Friday report", "Write the Friday report", "Tomorrow", "Upgrade to 1.13.", "Pay 31.2.",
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
