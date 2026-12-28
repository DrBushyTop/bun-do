package fi.bundo.data

import androidx.room.withTransaction
import fi.bundo.reminders.ReminderCandidate
import fi.bundo.reminders.ReminderMoves
import fi.bundo.reminders.ReminderPolicy
import fi.bundo.reminders.ReminderTask
import org.json.JSONObject
import java.time.Instant
import java.time.LocalTime

internal interface ReminderSink {
    fun permitted(): Boolean
    fun cancel()
    /** Takes down only these reminders. The others stay where the person left them. */
    fun remove(keys: Set<String>, waiting: Int)
    /** Adds reminders beside those already showing and returns the keys that fitted, or null when Android
     * refused. [waiting] counts every task whose time has come. */
    fun post(candidates: List<ReminderCandidate>, waiting: Int, silent: Boolean): Set<String>?
    fun schedule(at: Instant?)
}

/** The lease and Room transaction keep rechecking, posting and ledger updates ordered with local edits. */
internal class ReminderCoordinator(private val data: AccountData, private val sink: ReminderSink) {
    suspend fun reconcile(now: Instant = Instant.now()) = data.lease.access {
        val dao = data.database.reminders()
        val settings = dao.settings() ?: ReminderSettings()
        if (data.identity == null || !settings.enabled || !sink.permitted()) {
            data.lease.whileActive { sink.cancel(); sink.schedule(null) }
            return@access
        }
        data.database.withTransaction {
            val candidates = candidates(data, settings)
            // A reminder stays up until its task is handled. Only new ones are limited to the last day.
            val waiting = candidates.filter { it.at <= now }.map { it.key }.toSet()
            val rows = dao.deliveries()
            val delivered = rows.map { it.key }.toSet()
            val shown = delivered.filter { it.startsWith("visible:") }.map { it.removePrefix("visible:") }.toSet()
            val missed = ReminderPolicy.missed(candidates, delivered, now)
            val window = now.epochSecond / 900
            // One sound covers everything a sync brings in. A task that comes due after that sound still gets its own.
            val sounded = rows.find { it.key == "window:$window" }?.deliveredAt
            val silent = sounded != null && missed.none { it.at.toEpochMilli() > sounded }
            val stale = shown - waiting
            val posted = data.lease.whileActive {
                if (stale.isNotEmpty()) sink.remove(stale, waiting.size)
                val posted = if (missed.isEmpty()) emptySet() else sink.post(missed, waiting.size, silent).orEmpty()
                sink.schedule(if (sink.permitted()) ReminderPolicy.next(candidates, now) else null)
                posted
            }
            // Posting and this commit cannot be atomic. A crash can replace the same onlyAlertOnce ID.
            // Reminders that did not fit are not recorded, so they take the place of the next one handled.
            if (posted.isNotEmpty()) dao.delivered((posted + listOfNotNull("window:$window".takeUnless { silent }))
                .map { ReminderDelivery(it, now.toEpochMilli()) })
            val showing = shown - stale + posted
            if (showing != shown) {
                dao.clearVisible()
                dao.delivered(showing.map { ReminderDelivery("visible:$it", now.toEpochMilli()) })
            }
            data.lease.check()
        }
    }

    companion object {
        suspend fun updateSettings(data: AccountData, update: (ReminderSettings) -> ReminderSettings) = data.lease.access {
            data.database.withTransaction {
                val previous = data.database.reminders().settings() ?: ReminderSettings()
                val next = update(previous)
                LocalTime.parse(next.dateOnlyTime)
                require(next.dateOnlyTime.matches(Regex("[0-9]{2}:[0-9]{2}")))
                val changed = previous.enabled != next.enabled || previous.allTasks != next.allTasks ||
                    previous.dateOnlyTime != next.dateOnlyTime
                data.database.reminders().saveSettings(next.copy(revision = previous.revision + if (changed) 1 else 0))
                data.lease.check()
            }
        }

        internal suspend fun candidates(data: AccountData, settings: ReminderSettings): List<ReminderCandidate> =
            data.database.shared().workspaces(data.registrationId.orEmpty()).flatMap { state ->
                if (state.blocked != null) return@flatMap emptyList()
                val membership = state.membership?.let(::JSONObject) ?: return@flatMap emptyList()
                val me = membership.getString("me")
                val members = membership.getJSONArray("members")
                val active = (0 until members.length()).map(members::getJSONObject)
                    .filter { it.optBoolean("active") }.map { it.getString("id") }.toSet()
                if (me !in active) return@flatMap emptyList()
                val projected = data.database.shared().projectionRows(state.scope, state.projectionGeneration)
                    .map { JSONObject(it.snapshot) }.filter { it.has("title") }.associateBy { it.getString("id") }
                val moves = ReminderMoves.counts(data.database.reminders().deliveries().map { it.key }, state.scope)
                val revisions = ReminderRevisions(data.database.shared().intents(state.scope), state, projected)
                val tasks = projected.values.map { task ->
                    val reminder = fromProjection(state.scope, task, settings.dateOnlyTime, active)
                    revisions.stable(task, reminder.copy(place = if (state.personal) "" else state.name,
                        moves = moves[reminder.id] ?: 0,
                        completable = !task.optBoolean("isChecklist") && (reminder.claimant == null || reminder.claimant == me)))
                }
                ReminderPolicy.candidates(tasks, me, settings.allTasks, settings.revision)
            }.sortedWith(compareBy<ReminderCandidate> { it.at }.thenBy { it.task.scope }.thenBy { it.task.id })

        fun fromProjection(scope: String, task: JSONObject, time: String, activeMembers: Set<String>): ReminderTask {
            val due = task.optJSONObject("due")
            val instant = due?.let {
                if (it.getString("kind") == "DATE_ONLY")
                    ReminderPolicy.dateOnly(it.getString("localDate"), time,
                        it.optString("dateOnlyReminderZoneId", it.getString("zoneId")))
                else Instant.parse(it.getString("instant"))
            }
            return ReminderTask(scope, task.getString("id"), task.getString("title"), instant,
                task.optJSONObject("dueVersion")?.optString("fieldVersion", "0") ?: "0",
                task.nullableString("snoozedUntil")?.let(Instant::parse),
                task.optString("snoozeVersion", "0"), task.optString("deletionVersion", "0"),
                task.optString("lifecycle", "OPEN") == "OPEN", !task.isNull("deletion"),
                task.nullableString("claimantId")?.takeIf { it in activeMembers }, task.nullableString("parentId"),
                task.nullableString("description").orEmpty())
        }
    }
}
