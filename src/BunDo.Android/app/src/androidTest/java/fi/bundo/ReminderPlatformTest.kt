package fi.bundo

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.bundo.data.*
import fi.bundo.identity.ValidatedIdentity
import fi.bundo.reminders.*
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReminderPlatformTest {
    /** Waits until exactly [count] of this account's notifications are showing, the group summary included. */
    private suspend fun showing(manager: NotificationManager, tag: String, count: Int) {
        fun shown() = manager.activeNotifications.count { it.tag == tag }
        kotlinx.coroutines.withTimeoutOrNull(5000) { while (shown() != count) delay(50) }
        assertEquals(count, shown())
    }

    @Test fun remindersAreOnePerTaskPrivateBoundedAndGoneAfterRevocation() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val name = "reminder-platform-${UUID.randomUUID()}"
        val db = InboxDatabase.open(context, "$name.db")
        val lease = DataLease(name)
        val audio = java.io.File(context.cacheDir, name)
        val data = AccountData(ValidatedIdentity("test", "me"), lease, db,
            RecordingStore(db, audio, lease), null, "registration", context)
        try {
            val sink = AndroidReminders(context, data)
            val now = Instant.now()
            val candidates = ReminderPolicy.candidates((1..1000).map {
                ReminderTask("household", "$it", "Private household title $it " + "x".repeat(200), now, "1",
                    description = "Private household reason\n→ Ring them\nhttps://github.com/acme/site/pull/88",
                    completable = true, moves = if (it % 2 == 0) 3 else 0, family = it % 4 == 1)
            }, "me", true, 1)
            assertTrue(sink.permitted())
            assertEquals(8, sink.post(candidates, candidates.size, silent = false)!!.size)
            assertEquals(0, sink.post(candidates.drop(8), candidates.size, silent = true)!!.size)
            val manager = context.getSystemService(NotificationManager::class.java)
            showing(manager, "reminders:$name", 9)
            val posted = manager.activeNotifications.filter { it.tag == "reminders:$name" }
            val (summaries, reminders) = posted.map { it.notification }.partition { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
            assertFalse(summaries.single().extras.toString().contains("Private household"))
            for (notification in reminders) {
                assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
                assertTrue(notification.extras.getCharSequence(Notification.EXTRA_TITLE)!!.length <= 120)
                assertTrue(notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)!!.contains("→ Ring them"))
                assertFalse(notification.publicVersion.extras.toString().contains("Private household"))
                assertNotEquals(0, notification.flags and Notification.FLAG_ONLY_ALERT_ONCE)
                assertEquals(3, notification.actions.size)
                // Hiding a family's task would hide it from everyone, so that reminder offers to move it instead.
                assertFalse(notification.actions.any { it.title == context.getString(R.string.reminders_hour) } && notification.extras.getCharSequence(Notification.EXTRA_TITLE)!!.split(" ")[3].toInt() % 4 == 1)
                assertNotNull(notification.deleteIntent) // How the app learns that a reminder was swiped away.
                if (android.os.Build.VERSION.SDK_INT >= 31) assertTrue(notification.actions.first().isAuthenticationRequired)
            }
            // What to do shows while the reminder is closed, however often the task has moved. The count waits below the reason.
            assertTrue(reminders.all { it.extras.getCharSequence(Notification.EXTRA_TEXT).toString() == "→ Ring them" })
            assertEquals(5, reminders.count { it.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)!!.lines().last().contains("3") })
            sink.remove(candidates.take(7).map { it.key }.toSet(), 1)
            showing(manager, "reminders:$name", 2) // The last reminder and the group it belongs to.
            assertTrue(manager.activeNotifications.any { it.tag == "reminders:$name" && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 })
            sink.remove(setOf(candidates[7].key), 0)
            showing(manager, "reminders:$name", 0)
            // Taking down and posting in one go fills the freed room at once, before Android has caught up.
            val keys = candidates.map { it.key }.toSet()
            assertEquals(8, sink.post(candidates, candidates.size, silent = true)!!.size)
            sink.remove(candidates.take(3).map { it.key }.toSet(), 997)
            assertEquals(3, sink.post(candidates.drop(8), 997, silent = true)!!.size)
            showing(manager, "reminders:$name", 9)
            assertEquals(8, sink.showing(keys).size)
            manager.cancelAll() // As a restart does.
            showing(manager, "reminders:$name", 0)
            assertTrue(sink.showing(keys).isEmpty())
            assertNotNull(sink.post(candidates, candidates.size, silent = false))
            fun pendingAlarms(): Int {
                val dump = instrumentation.uiAutomation.executeShellCommand("dumpsys alarm")
                return android.os.ParcelFileDescriptor.AutoCloseInputStream(dump).bufferedReader().use { it.readText() }
                    .lineSequence().count { it.trim() == "tag=*walarm*:fi.bundo.REMINDER_ALARM" }
            }
            val before = pendingAlarms()
            sink.schedule(now.plusSeconds(3600))
            assertEquals(before + 1, pendingAlarms())
            data.revoke()
            showing(manager, "reminders:$name", 0)
            assertEquals(before, pendingAlarms())
        } finally { data.revoke(); data.close(); context.deleteDatabase("$name.db"); audio.deleteRecursively() }
    }
}
