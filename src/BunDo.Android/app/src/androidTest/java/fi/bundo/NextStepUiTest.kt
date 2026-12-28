package fi.bundo

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.bundo.data.*
import fi.bundo.reminders.OpenTask
import fi.bundo.reminders.ReminderMoves
import fi.bundo.ui.BunDoTheme
import fi.bundo.ui.SharedWorkspaceScreen
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/** The list, the brief of one task, and moving it. Every task here is made up. */
@RunWith(AndroidJUnit4::class)
class NextStepUiTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(IsolatedUiAccountRule()).around(compose)
    private val zone = ZoneId.of("Europe/Helsinki")
    private val today = LocalDate.now(zone)
    private lateinit var data: AccountData
    private lateinit var state: SharedWorkspace
    private lateinit var repository: SharedRepository
    private lateinit var ids: List<String>
    private var opened by mutableStateOf<OpenTask?>(null)

    private data class Item(val title: String, val brief: String = "", val due: LocalDate? = null, val time: String? = null, val moves: Int = 0, val urgent: Boolean = false, val repeats: Boolean = false)
    private fun items(fi: Boolean) = if (fi) listOf(
        Item("Uusi testiympäristön varmenne", "Varmenne vanhenee perjantaina, ja kirjautuminen lakkaa toimimasta kaikilta.\n\n→ Avaa pyyntö ja liitä uusi avain\n\nhttps://dev.azure.com/acme/web/_workitems/edit/4127\n\nhttps://github.com/acme/site/pull/88", today, "14:00", urgent = true),
        Item("Varaa pyörän huolto", "Vaihteet hyppivät ja talvirenkaat puuttuvat.\n\n→ Soita huoltoon ennen viittä", today.minusDays(2), moves = 3),
        Item("Vastaa kokouskutsuun", "→ Ehdota kahta aikaa", today.plusDays(2)),
        Item("Tilaa ilmanvaihdon suodattimet", "", today.plusDays(4)),
        Item("Järjestä hylly", "Etsitään aina samoja työkaluja."),
        Item("Uusi passi", "→ Ota uusi kuva", today.plusDays(40)),
    ) else listOf(
        Item("Renew the test environment certificate", "It expires on Friday, and sign-in stops working for everyone.\n\n→ Open the request and paste the new key\n\nhttps://dev.azure.com/acme/web/_workitems/edit/4127\n\nhttps://github.com/acme/site/pull/88", today, "14:00", urgent = true),
        Item("Book the bike service", "The gears skip and the winter tyres are missing.\n\n→ Call the shop before five", today.minusDays(2), moves = 3),
        Item("Answer the meeting invite", "→ Suggest two times", today.plusDays(2)),
        Item("Order ventilation filters", "", today.plusDays(4)),
        Item("Tidy the shelf", "We keep looking for the same tools."),
        Item("Renew the passport", "→ Take a new photo", today.plusDays(40)),
    )

    private fun fixture(language: String = "en", appearance: String = "light", scale: Float = 1f, items: List<Item> = items(language == "fi")) {
        data = (compose.activity.application as BunDoApplication).accounts.active.value!!
        val me = UUID.randomUUID().toString(); val other = UUID.randomUUID().toString()
        val initial = adventureWorkspace()
        state = initial.copy(scope = "${initial.workspaceId}/${initial.epoch}/${data.registrationId}", registration = data.registrationId!!, revision = "3",
            name = if (language == "fi") "Koti" else "Home",
            membership = JSONObject().put("me", me).put("ownerId", me).put("members", JSONArray()
                .put(JSONObject().put("id", me).put("active", true).put("displayName", "Aino"))
                .put(JSONObject().put("id", other).put("active", true).put("displayName", "Ville"))).toString())
        val tasks = items.map { item ->
            adventureTask(item.title).put("description", item.brief.ifEmpty { JSONObject.NULL }).put("urgent", item.urgent).put("urgencyVersion", "1")
                .put("dueVersion", JSONObject().put("fieldVersion", "1").put("humanVersion", "1")).put("snoozeVersion", "1")
                .put("due", item.due?.let { SharedTaskDetails.normalize(JSONObject().put("kind", if (item.time == null) "DATE_ONLY" else "DATE_TIME")
                    .put("localDate", it.toString()).put("localTime", item.time ?: JSONObject.NULL).put("zoneId", zone.id)) } ?: JSONObject.NULL)
                .apply { if (item.repeats) put("repeat", JSONObject().put("id", UUID.randomUUID().toString()).put("active", true).put("version", "1").put("title", item.title)
                    .put("rule", JSONObject().put("frequency", "DAILY").put("zoneId", zone.id))) }
        }
        ids = tasks.map { it.getString("id") }
        repository = SharedRepository(data.database, data.lease, state.scope, data.registrationId!!)
        runBlocking {
            data.database.shared().saveWorkspace(state)
            for (task in tasks + SharedTaskActions.orderEntity(JSONArray(ids), "3")) {
                data.database.shared().saveBase(SharedBase(state.scope, task.getString("id"), task.toString()))
                data.database.shared().saveProjection(SharedProjection(state.scope, task.getString("id"), task.toString()))
            }
            data.database.reminders().delivered(items.flatMapIndexed { index, item ->
                (1L..item.moves).map { ReminderDelivery(ReminderMoves.key(state.scope, ids[index], it), it) } })
        }
        val config = Configuration(compose.activity.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)); fontScale = scale }
        val translated = compose.activity.createConfigurationContext(config)
        compose.runOnUiThread { androidx.core.view.WindowCompat.getInsetsController(compose.activity.window, compose.activity.window.decorView).isAppearanceLightStatusBars = appearance == "light" }
        compose.runOnUiThread { compose.activity.setContent {
            CompositionLocalProvider(LocalContext provides translated, LocalResources provides translated.resources, LocalConfiguration provides config,
                LocalActivityResultRegistryOwner provides compose.activity, LocalDensity provides Density(LocalDensity.current.density, scale)) {
                fi.bundo.ui.HouseholdMotionProvider { BunDoTheme(appearance) {
                    SharedWorkspaceScreen(data, state, appearance, {}, {}, openTask = opened, onTaskOpened = { opened = null }, onReminders = {}, onRecovery = {})
                } }
            }
        } }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("queue-row-${ids.first()}").fetchSemanticsNodes().isNotEmpty() }
    }
    private fun intents() = runBlocking { data.database.shared().intents(state.scope) }
    private fun task(index: Int) = runBlocking { repository.taskStates.first().first { it.getString("id") == ids[index] } }
    private fun back() = InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)

    @Test fun everyScreenEnglishLight() = screens("en", "light", 1f)
    @Test fun everyScreenEnglishDark() = screens("en", "dark", 1f)
    @Test fun everyScreenFinnish() = screens("fi", "light", 1f)
    @Test fun everyScreenFinnishLargeText() = screens("fi", "light", 1.5f)
    private fun screens(language: String, appearance: String, scale: Float) {
        val name = "next-$language-$appearance" + if (scale > 1f) "-large" else ""
        fixture(language, appearance, scale)
        compose.onNodeWithTag("group-today").assertIsDisplayed()
        screenshot("$name-1-list")
        compose.onNodeWithTag("queue").performScrollToNode(hasTestTag("queue-row-${ids[5]}"))
        compose.onNodeWithText(items(language == "fi")[5].title).assertIsDisplayed()
        screenshot("$name-2-list-end")
        compose.onNodeWithTag("queue").performScrollToNode(hasText(items(language == "fi")[0].title))
        open(0)
        screenshot("$name-3-task")
        compose.onNodeWithTag("task-when").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("when-sheet").fetchSemanticsNodes().isNotEmpty() }
        screenshot("$name-4-when")
        compose.onNodeWithTag("repeat-weekly").performScrollTo().performClick()
        compose.onNodeWithTag("repeat-save").performScrollTo()
        screenshot("$name-4b-repeat")
        compose.onNodeWithTag("due-today").assertIsNotEnabled() // Another change first would be lost with the unsaved repeat.
        compose.onNodeWithTag("repeat-cancel").performScrollTo().performClick()
        compose.onNodeWithTag("repeat-save").assertDoesNotExist()
        compose.onNodeWithTag("due-today").assertIsEnabled()
        back()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("when-sheet").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("back").performClick()
        open(1)
        compose.onNodeWithTag("task-decide").performScrollTo().assertIsDisplayed()
        screenshot("$name-5-decide")
        compose.onNodeWithTag("task-when").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("when-sheet").fetchSemanticsNodes().isNotEmpty() }
        screenshot("$name-5b-other-day")
        compose.onNodeWithTag("due-date").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("date-choose").fetchSemanticsNodes().isNotEmpty() }
        screenshot("$name-5c-calendar")
        back()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("date-choose").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("due-time").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("time-choose").fetchSemanticsNodes().isNotEmpty() }
        screenshot("$name-5d-clock")
        compose.onNodeWithTag("time-cancel").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("time-choose").fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        back()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("when-sheet").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("task-menu").performClick()
        screenshot("$name-6-menu")
        back()
        compose.onNodeWithTag("back").performClick()
        compose.onNodeWithTag("capture").performClick()
        compose.onNodeWithTag("title").performTextInput(if (language == "fi") "Soita taloyhtiöön huomenna klo 10" else "Call the building manager tomorrow at 10")
        compose.onNodeWithTag("quick-found", useUnmergedTree = true).assertExists()
        screenshot("$name-7-new")
        compose.onNodeWithTag("back").performClick()
        compose.onNodeWithTag("settings").performClick()
        screenshot("$name-8-settings")
    }

    /** The choices of a day, of hiding and of repeating each stay on one line at the ordinary text size. */
    @Test fun choicesStayOnOneLine() {
        for (language in listOf("en", "fi")) {
            fixture(language)
            open(0)
            compose.onNodeWithTag("task-when").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("when-sheet").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("repeat-weekly").performScrollTo().performClick()
            for (row in listOf(listOf("due-today", "due-tomorrow", "due-date"), listOf("task-snooze", "snooze-tomorrow", "snooze-week", "snooze-custom"),
                listOf("repeat-never", "repeat-daily", "repeat-weekly"), (1..7).map { "repeat-day-$it" })) {
                val tops = row.map { compose.onNodeWithTag(it).getUnclippedBoundsInRoot().top.value }
                assertEquals("$language $row $tops", 1, tops.map { Math.round(it) }.distinct().size)
            }
            back()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("when-sheet").fetchSemanticsNodes().isEmpty() }
        }
    }

    /** What the title says is only a suggestion: another day replaces it, and no day puts the words back. */
    @Test fun aDayReadFromTheTitleCanBeChangedOrDropped() {
        fixture()
        fun created() = runBlocking { data.database.shared().intents(state.scope).filter { it.kind == "CreateTask" } }
        compose.onNodeWithTag("capture").performClick()
        compose.onNodeWithTag("title").performTextInput("Call the plumber tomorrow")
        compose.onNodeWithTag("due-tomorrow").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("due-today").performClick()
        compose.onNodeWithTag("save").performClick()
        compose.waitUntil(5_000) { created().size == 1 }
        assertEquals("Call the plumber", created()[0].title)
        assertEquals(today.toString(), JSONObject(created()[0].details!!).getJSONObject("due").getString("localDate"))
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("title").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("capture").performClick()
        compose.onNodeWithTag("title").performTextInput("Plan tomorrow")
        // The date is taken back where it was found, not in two places.
        compose.onNodeWithTag("due-clear").assertDoesNotExist()
        compose.onNodeWithTag("quick-keep").performScrollTo().performClick()
        compose.onNodeWithTag("due-tomorrow").performScrollTo().assertIsNotSelected()
        // Only that date was turned down. Another one is read again.
        compose.onNodeWithTag("title").performTextReplacement("Plan today")
        compose.onNodeWithTag("quick-keep").assertExists()
        compose.onNodeWithTag("title").performTextReplacement("Plan tomorrow")
        compose.onNodeWithTag("quick-keep").performScrollTo().performClick()
        // Leaving the draft and coming back does not ask again.
        compose.onNodeWithTag("back").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("title").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("capture").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("title").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("quick-keep").assertDoesNotExist()
        compose.onNodeWithTag("due-tomorrow").performScrollTo().assertIsNotSelected()
        compose.onNodeWithTag("save").performClick()
        compose.waitUntil(5_000) { created().size == 2 }
        assertEquals("Plan tomorrow", created()[1].title)
    }

    private fun open(index: Int) {
        compose.onNodeWithTag("queue").performScrollToNode(hasTestTag("queue-row-${ids[index]}"))
        val row = hasAnyAncestor(hasTestTag("queue-row-${ids[index]}"))
        if (compose.onAllNodes(hasTestTag("queue-details") and row).fetchSemanticsNodes().isEmpty())
            compose.onNode(hasText(task(index).getString("title")) and row).performClick()
        compose.onNode(hasTestTag("queue-details") and row).performScrollTo().performClick()
        compose.onNodeWithTag("task-detail-content").assertIsDisplayed()
    }

    @Test fun nextWeekIsNotOfferedWhenItIsTomorrow() {
        assertNull(fi.bundo.ui.nextMonday(LocalDate.of(2026, 12, 27)))
        assertEquals(LocalDate.of(2027, 1, 4), fi.bundo.ui.nextMonday(LocalDate.of(2026, 12, 28)))
    }

    @Test fun oneTaskIsOpenInTheListAndAnotherOpensInItsPlace() {
        // Today's reminder is still ahead at any hour this test runs.
        fixture(items = items(false).map { if (it.time == null) it else it.copy(time = "23:59") })
        val row = { index: Int -> hasAnyAncestor(hasTestTag("queue-row-${ids[index]}")) }
        // The late task's reminder time has come, so it leads.
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("next-step-box") and row(1), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasTestTag("next-step-box") and row(0), useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasText("Renew the test environment certificate") and row(0)).performClick()
        compose.onNode(hasTestTag("next-step-box") and row(0), useUnmergedTree = true).assertExists()
        compose.onNode(hasTestTag("next-step-box") and row(1), useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("task-detail-content").assertDoesNotExist()
        assertTrue(intents().isEmpty())
    }

    @Test fun lateAndTodayComeFirstAndDistantTasksLast() {
        fixture()
        val order = compose.onAllNodes(SemanticsMatcher("group") { node -> node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("group-") == true })
            .fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }
        assertEquals("group-today", order.first())
        assertEquals(order.sortedBy { listOf("group-today", "group-week", "group-any", "group-later").indexOf(it) }, order)
        compose.onNodeWithText("2 days late", substring = true, useUnmergedTree = true).assertExists()
    }

    @Test fun movingATaskKeepsItsBriefCountsTheMoveAndCanBeRepeated() {
        fixture()
        val before = task(1).getString("description")
        open(1)
        compose.onNodeWithTag("task-when").performClick()
        compose.onNodeWithTag("due-tomorrow").performClick()
        compose.waitUntil(5_000) { intents().isNotEmpty() }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("when-sheet").fetchSemanticsNodes().isEmpty() }
        assertEquals(today.plusDays(1).toString(), task(1).getJSONObject("due").getString("localDate"))
        assertEquals(before, task(1).getString("description"))
        compose.waitUntil(5_000) { runBlocking { repository.moves.first()[ids[1]] == 4 } }
        compose.onNodeWithText("Moved 4 times", useUnmergedTree = true).assertExists()
    }

    @Test fun aFirstDayLeavesTheSheetOpenForATime() {
        fixture()
        open(4)
        assertTrue(task(4).isNull("due"))
        compose.onNodeWithTag("task-when").performClick()
        compose.onNodeWithTag("due-tomorrow").performScrollTo().performClick()
        compose.waitUntil(5_000) { !task(4).isNull("due") }
        compose.onNodeWithTag("due-tomorrow").assertIsSelected()
        compose.onNodeWithTag("due-time").performScrollTo().assertIsDisplayed()
        // Only a day moves the task. The rest of the sheet leaves it open, also when the date is taken away again.
        compose.onNodeWithTag("task-urgent").performScrollTo().performClick()
        compose.waitUntil(5_000) { task(4).getBoolean("urgent") }
        compose.onNodeWithTag("due-clear").performScrollTo().performClick()
        compose.waitUntil(5_000) { task(4).isNull("due") }
        compose.waitForIdle()
        compose.onNodeWithTag("when-sheet").assertIsDisplayed()
        compose.onNodeWithTag("due-tomorrow").performScrollTo().performClick()
        compose.waitUntil(5_000) { !task(4).isNull("due") }
        compose.waitForIdle()
        // Moving it after that is one tap, as for any dated task.
        compose.onNodeWithTag("due-next-week").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("when-sheet").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun aRepeatThatCouldNotBeSavedKeepsWhatWasChosen() {
        fixture()
        open(0)
        compose.onNodeWithTag("task-when").performClick()
        compose.onNodeWithTag("repeat-weekly").performScrollTo().performClick()
        compose.onNodeWithTag("repeat-day-5").performScrollTo().performClick()
        // The fixture has no server to ask.
        compose.onNodeWithTag("repeat-save").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("repeat-failed").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("repeat-day-5").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("repeat-save").performScrollTo().assertIsEnabled()
        screenshot("next-en-light-4c-repeat-failed")
        compose.onNodeWithTag("repeat-cancel").performClick()
        compose.onNodeWithTag("repeat-never").performScrollTo().assertIsSelected()
    }

    @Test fun aTypedLineBecomesATaskWithItsDateAndLinks() {
        fixture()
        compose.onNodeWithTag("capture").performClick()
        compose.onNodeWithTag("title").performTextInput("Review the pull request https://github.com/acme/site/pull/91 tomorrow at 9")
        compose.onNodeWithTag("next-step").performTextInput("Read the summary")
        compose.onNodeWithTag("save").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.taskStates.first().any { it.getString("title") == "Review the pull request" } } }
        val task = runBlocking { repository.taskStates.first().first { it.getString("title") == "Review the pull request" } }
        assertEquals("→ Read the summary\n\nhttps://github.com/acme/site/pull/91", task.getString("description"))
        assertEquals("09:00", task.getJSONObject("due").getString("localTime"))
        assertEquals(LocalDate.now(zone).plusDays(1).toString(), task.getJSONObject("due").getString("localDate"))
    }

    @Test fun aReminderOpensItsTaskAndCanAskForANewDay() {
        fixture()
        compose.runOnIdle { opened = OpenTask(state.scope, ids[1], move = true) }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("when-sheet").fetchSemanticsNodes().isNotEmpty() }
        back()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("when-sheet").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("task-detail-content").assertIsDisplayed()
        compose.onAllNodesWithText("Book the bike service").onFirst().assertExists()
        assertTrue(intents().isEmpty())
    }

    @Test fun notNeededCanBeUndone() {
        fixture()
        open(1)
        compose.onNodeWithTag("decide-drop").performScrollTo().performClick()
        compose.waitUntil(5_000) { task(1).getString("lifecycle") == "CANCELLED" }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { task(1).getString("lifecycle") == "OPEN" }
    }

    @Test fun aTaskFinishedOnItsPageReturnsToTheList() {
        fixture()
        open(2)
        compose.onNodeWithTag("task-complete").performClick()
        compose.waitUntil(5_000) { task(2).getString("lifecycle") == "COMPLETED" }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("task-detail-content").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("queue").assertIsDisplayed()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("queue-row-${ids[2]}").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { task(2).getString("lifecycle") == "OPEN" }
    }

    @Test fun aTaskFinishedOnItsPageLeavesWithoutOfferingToReopenIt() {
        fixture()
        open(1)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("task-complete").performClick()
        val end = android.os.SystemClock.uptimeMillis() + 10_000
        // Frame by frame, because what is wrong here would show only for a moment.
        while (compose.onAllNodesWithTag("task-detail-content").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithTag("task-reopen").assertDoesNotExist()
            assertTrue("The page did not close", android.os.SystemClock.uptimeMillis() < end)
            compose.mainClock.advanceTimeByFrame()
            android.os.SystemClock.sleep(4)
        }
        compose.mainClock.autoAdvance = true
        compose.waitUntil(5_000) { task(1).getString("lifecycle") == "COMPLETED" }
    }

    @Test fun aQuickSecondTapDoesNotFinishTheNextTask() {
        fixture()
        compose.onNodeWithTag("queue").performScrollToNode(hasTestTag("queue-row-${ids[2]}"))
        val box = hasAnyAncestor(hasTestTag("queue-row-${ids[2]}")) and isToggleable()
        val place = compose.onNode(box).fetchSemanticsNode().boundsInRoot.center
        val spot = place - compose.onNodeWithTag("queue").fetchSemanticsNode().boundsInRoot.topLeft
        compose.onNodeWithTag("queue").performTouchInput { click(spot); advanceEventTime(120); click(spot) }
        compose.waitUntil(5_000) { task(2).getString("lifecycle") == "COMPLETED" }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("queue-row-${ids[2]}").fetchSemanticsNodes().isEmpty() }
        assertEquals(1, intents().size)
    }

    @Test fun aSavedTaskSaysWhichGroupItIsInAndIsBroughtIntoView() {
        fixture()
        compose.onNodeWithTag("capture").performClick()
        compose.onNodeWithTag("title").performTextInput("Water the plants")
        compose.onNodeWithTag("title").performImeAction()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Saved under No date.").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Water the plants").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Water the plants").assertIsDisplayed()
    }

    @Test fun aTaskHiddenByTheMineFilterIsOnlySaidToBeSaved() {
        fixture()
        compose.onNodeWithTag("queue-filter").performClick()
        compose.onNodeWithTag("filter-mine").performScrollTo().performClick()
        compose.onNodeWithTag("capture").performClick()
        compose.onNodeWithTag("title").performTextInput("Water the plants")
        compose.onNodeWithTag("title").performImeAction()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Saved.").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Saved under", substring = true).assertDoesNotExist()
    }

    @Test fun hidingSaysThatItIsForTheWholeFamily() {
        fixture()
        open(1)
        compose.onNodeWithTag("task-when").performClick()
        compose.onNodeWithText("Hide for everyone").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("free to take", substring = true).assertDoesNotExist()
    }

    @Test fun theDayATaskAlreadyHasDoesNothing() {
        fixture()
        open(2)
        compose.onNodeWithTag("task-when").performClick()
        compose.onNodeWithTag("due-tomorrow").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("when-sheet").fetchSemanticsNodes().isEmpty() }
        compose.waitUntil(5_000) { intents().size == 1 }
        compose.onNodeWithTag("task-when").performClick()
        compose.onNodeWithTag("due-tomorrow").performScrollTo().assertIsSelected().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("when-sheet").assertIsDisplayed()
        assertEquals(1, intents().size)
    }

    @Test fun deletingATaskThatRepeatsSaysThatTheRepeatEnds() {
        fixture(items = items(false).take(2) + Item("Take out the bins", repeats = true))
        open(2)
        compose.onNodeWithTag("task-menu").performClick()
        compose.onNodeWithTag("task-delete").performClick()
        compose.onNodeWithText("The repeat stops too.", substring = true).assertIsDisplayed()
        assertTrue(intents().isEmpty())
        compose.onNodeWithTag("task-confirm-delete").performClick()
        compose.waitUntil(5_000) { intents().singleOrNull()?.kind == "DeleteTask" }
    }

    @Test fun hiddenTasksSayWhenTheyComeBack() {
        fixture()
        open(1)
        compose.onNodeWithTag("task-when").performClick()
        compose.onNodeWithTag("snooze-tomorrow").performScrollTo().performClick()
        compose.waitUntil(5_000) { !task(1).isNull("snoozedUntil") }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("when-sheet").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("back").performClick()
        compose.onNodeWithTag("queue-filter").performClick()
        compose.onNodeWithTag("task-snoozed-view").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("queue-hidden-until", useUnmergedTree = true).fetchSemanticsNodes().size == 1 }
        screenshot("next-en-light-9-hidden")
    }

    @Test fun hidingATaskCountsAsAMoveUntilItIsUndone() {
        fixture()
        open(1)
        compose.onNodeWithTag("task-when").performClick()
        compose.onNodeWithTag("task-snooze").performScrollTo().performClick()
        compose.waitUntil(5_000) { runBlocking { repository.moves.first()[ids[1]] == 4 } }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { task(1).isNull("snoozedUntil") && runBlocking { repository.moves.first()[ids[1]] == 3 } }
    }

    @Test fun aMoveCanBeUndoneAndIsThenNotCounted() {
        fixture()
        val before = task(1).getJSONObject("due").getString("localDate")
        open(1)
        for (day in listOf("due-tomorrow", "due-next-week")) {
            compose.onNodeWithTag("task-when").performClick()
            compose.onNodeWithTag(day).performClick()
            compose.waitUntil(5_000) { runBlocking { repository.moves.first()[ids[1]] == 4 } }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Undo").performClick()
            compose.waitUntil(5_000) { task(1).getJSONObject("due").getString("localDate") == before && runBlocking { repository.moves.first()[ids[1]] == 3 } }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Undo").fetchSemanticsNodes().isEmpty() }
        }
    }

    @Test fun aNextStepOpensItsTaskAndOnlyAMissingOneOpensTheForm() {
        fixture()
        fun step(index: Int) {
            val row = hasAnyAncestor(hasTestTag("queue-row-${ids[index]}"))
            compose.onNodeWithTag("queue").performScrollToNode(hasTestTag("queue-row-${ids[index]}"))
            if (compose.onAllNodes(hasTestTag("next-step-box") and row, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
                compose.onNode(hasText(task(index).getString("title")) and row).performClick()
            compose.onNode(hasTestTag("next-step-box") and row, useUnmergedTree = true).performScrollTo().performClick()
        }
        step(1)
        compose.onNodeWithTag("task-detail-content").assertIsDisplayed()
        back()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("queue").fetchSemanticsNodes().isNotEmpty() }
        val bare = ids.indices.first { !task(it).getString("description").contains("→") && !task(it).optBoolean("isChecklist") }
        step(bare)
        compose.onNodeWithTag("next-step").assertIsDisplayed()
    }

    @Test fun anotherDueDateDoesNotDisturbAnUnfinishedEdit() {
        fixture()
        runBlocking {
            val draft = repository.draft(ids[1])
            repository.saveDraft(draft.copy(title = "Book the bike service for both"))
            repository.changeDue(ids[1], draft.details!!, JSONObject(draft.details!!).put("due", JSONObject().put("kind", "DATE_ONLY")
                .put("localDate", today.plusDays(3).toString()).put("localTime", JSONObject.NULL).put("zoneId", zone.id)).toString())
            assertEquals("Book the bike service for both", repository.draft(ids[1]).title)
        }
        assertEquals("Book the bike service", task(1).getString("title"))
        assertEquals(today.plusDays(3).toString(), task(1).getJSONObject("due").getString("localDate"))
    }

    @Test fun aDateChosenInAnOpenPickerKeepsAnUrgencyThatArrivedMeanwhile() {
        fixture()
        runBlocking {
            val shown = repository.draft(ids[1]).details!!
            repository.changeDue(ids[1], shown, JSONObject(shown).put("urgent", true).toString()) // Someone else's change.
            fun moved(days: Long) = JSONObject(shown).put("due", JSONObject().put("kind", "DATE_ONLY")
                .put("localDate", today.plusDays(days).toString()).put("localTime", JSONObject.NULL).put("zoneId", zone.id)).toString()
            repository.changeDue(ids[1], shown, moved(3))
            assertTrue(task(1).getBoolean("urgent"))
            assertTrue(runCatching { repository.changeDue(ids[1], shown, moved(5)) }.isFailure) // The date itself has changed by now.
        }
        assertEquals(today.plusDays(3).toString(), task(1).getJSONObject("due").getString("localDate"))
    }

    @Test fun takingBackASecondHidingReturnsToTheFirst() {
        fixture()
        runBlocking {
            val first = java.time.Instant.now().plusSeconds(7200).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()
            repository.act("SetSnooze", task(1).toString(), until = first)
            val moves = repository.moves.first()[ids[1]]
            repository.act("SetSnooze", task(1).toString(), until = java.time.Instant.now().plusSeconds(90_000).toString())
            repository.undoSnooze(task(1).toString(), first)
            assertEquals(first, task(1).getString("snoozedUntil"))
            assertEquals(moves, repository.moves.first()[ids[1]])
        }
    }

    @Test fun aFinishedRepeatIsStoppedOnTheTaskThatCameAfterIt() {
        fixture()
        fun open(id: String) { compose.waitUntil(5_000) { compose.onAllNodesWithTag("task-menu").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("task-menu").performClick(); compose.onNodeWithTag("task-delete").assertExists() }
        val repeat = JSONObject().put("id", UUID.randomUUID().toString()).put("version", "2").put("active", true).put("title", "Order ventilation filters")
            .put("description", JSONObject.NULL).put("rule", JSONObject().put("frequency", "DAILY").put("weekday", JSONObject.NULL).put("zoneId", zone.id))
        fun save(index: Int, task: JSONObject) = runBlocking {
            data.database.shared().saveBase(SharedBase(state.scope, ids[index], task.toString()))
            data.database.shared().saveProjection(SharedProjection(state.scope, ids[index], task.toString()))
        }
        val finished = task(3).put("lifecycle", "COMPLETED").put("repeat", JSONObject(repeat.toString()).put("version", "1"))
        save(3, finished)
        compose.runOnIdle { opened = fi.bundo.reminders.OpenTask(state.scope, ids[3], false) }
        open(ids[3])
        compose.onNodeWithTag("repeat-stop").assertDoesNotExist() // Nothing is left to stop.
        save(4, task(4).put("repeat", repeat))
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("repeat-stop").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("repeat-stop").assertIsEnabled()
    }

    @Test fun aDraftKeepsTheDayItWasTypedOn() {
        fixture()
        runBlocking {
            val monday = java.time.Instant.parse("2026-12-21T10:00:00Z").toEpochMilli()
            repository.saveDraft(EditorDraft(InboxRepository.NEW_DRAFT, "Call mum tomorrow", savedAt = monday))
            val reopened = repository.draft(InboxRepository.NEW_DRAFT)
            repository.saveDraft(reopened.copy(description = "Because of the cake"))
            assertEquals(monday, repository.draft(InboxRepository.NEW_DRAFT).savedAt)
        }
    }

    @Test fun aVersionNumberInATitleIsNotADate() {
        fixture()
        compose.onNodeWithTag("capture").performClick()
        compose.onNodeWithTag("title").performTextInput("Upgrade the server to 8.1.1234")
        compose.onNodeWithTag("save").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.taskStates.first().any { it.getString("title") == "Upgrade the server to 8.1.1234" } } }
    }

    private fun screenshot(name: String) {
        compose.waitForIdle(); android.os.SystemClock.sleep(400)
        val instrumentation = InstrumentationRegistry.getInstrumentation(); val bitmap = instrumentation.uiAutomation.takeScreenshot()
        try { File(instrumentation.targetContext.getExternalFilesDir(null), "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        finally { bitmap.recycle() }
    }
}
