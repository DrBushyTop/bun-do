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
    /** Which of these Android still shows. A restart, for one, takes them all down without telling. */
    fun showing(keys: Set<String>): Set<String>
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
            val waiting = candidates.filter { it.at <= now }.associateBy { it.key }
            val rows = dao.deliveries().associate { it.key to it.deliveredAt }
            fun marked(kind: String) = rows.keys.filter { it.startsWith(kind) }.map { it.removePrefix(kind) }.toSet()
            val shown = marked(VISIBLE)
            val known = marked(KNOWN)
            val stale = shown - waiting.keys
            // Someone who swiped a reminder away has seen it, also when a changed setting gives it a new key.
            val missed = ReminderPolicy.missed(candidates.filter { rows[AWAY + it.place] != it.at.toEpochMilli() }, rows.keys, now, known)
            // One sound covers everything a sync brings in. A task that comes due after that sound still gets its own.
            val sounded = rows[SOUND]?.takeIf { now.toEpochMilli() - it in 0 until SOUND_PAUSE }
            val silent = sounded != null && missed.none { it.at.toEpochMilli() > sounded }
            val (lost, posted) = data.lease.whileActive {
                val lost = (shown - stale).let { it - sink.showing(it) }
                if (stale.isNotEmpty()) sink.remove(stale, waiting.size)
                val back = if (lost.isEmpty()) emptySet() else sink.post(lost.map(waiting::getValue), waiting.size, silent = true).orEmpty()
                val posted = if (missed.isEmpty()) emptySet() else sink.post(missed, waiting.size, silent).orEmpty()
                sink.schedule(if (sink.permitted()) ReminderPolicy.next(candidates, now) else null)
                (lost - back) to posted
            }
            // Posting and this commit cannot be atomic. A crash can replace the same onlyAlertOnce ID.
            // A reminder taken down by the app, or one that did not fit, counts as never shown. It comes back
            // when its task does, or when there is room.
            (stale + lost).flatMap { listOf(it, VISIBLE + it) }.chunked(500).forEach { dao.forget(it) }
            val news = posted.flatMap { listOf(it, VISIBLE + it) } + listOfNotNull(SOUND.takeIf { posted.isNotEmpty() && !silent }) +
                candidates.filter { ReminderPolicy.recent(it, now) && it.place !in known }.map { KNOWN + it.place }
            if (news.isNotEmpty()) dao.delivered(news.map { ReminderDelivery(it, now.toEpochMilli()) })
            data.lease.check()
        }
    }

    /** Remembers a reminder that was swiped away. It returns only when its task gets a new time. */
    suspend fun dismissed(key: String, now: Instant = Instant.now()) = data.lease.access {
        val dao = data.database.reminders()
        data.database.withTransaction {
            val candidates = candidates(data, dao.settings() ?: ReminderSettings())
            dao.forget(listOf(VISIBLE + key))
            candidates.find { it.key == key }?.let { dao.delivered(listOf(ReminderDelivery(AWAY + it.place, it.at.toEpochMilli()))) }
            // Checking the reminders at the same moment may have put it back.
            data.lease.whileActive { sink.remove(setOf(key), candidates.count { it.at <= now }) }
            data.lease.check()
        }
    }

    companion object {
        private const val VISIBLE = "visible:"
        private const val KNOWN = "known:"
        private const val AWAY = "away:"
        private const val SOUND = "sound"
        private const val SOUND_PAUSE = 15 * 60 * 1000L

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
                val active = activeMembers(membership)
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

        internal fun activeMembers(membership: JSONObject?): Set<String> {
            val members = membership?.optJSONArray("members") ?: return emptySet()
            return (0 until members.length()).map(members::getJSONObject).filter { it.optBoolean("active") }.map { it.getString("id") }.toSet()
        }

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
