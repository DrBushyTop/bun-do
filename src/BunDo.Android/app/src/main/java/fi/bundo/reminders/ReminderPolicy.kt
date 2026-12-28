package fi.bundo.reminders

import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** No Android clock, database or notification service is needed to decide eligibility. */
data class ReminderTask(
    val scope: String,
    val id: String,
    val title: String,
    val dueAt: Instant?,
    val dueRevision: String,
    val snoozeAt: Instant? = null,
    val snoozeRevision: String = "0",
    val deletionRevision: String = "0",
    val open: Boolean = true,
    val deleted: Boolean = false,
    val claimant: String? = null,
    val parentId: String? = null,
    val description: String = "",
    val place: String = "",
    /** False when finishing needs a look in the app: a checklist, or a task someone else has taken. */
    val completable: Boolean = false,
    val moves: Int = 0,
    /** The first open step of a checklist, for one that has no next step of its own. */
    val step: String = "",
    /** Others see the task too, so hiding it is not a choice for one phone. */
    val family: Boolean = false,
)

/** After this many postponements the app stops offering another delay first and asks for a decision. */
const val DECISION_MOVES = 3

object ReminderMoves {
    fun task(scope: String, id: String) = "moved:$scope:$id"
    fun key(scope: String, id: String, at: Long) = "${task(scope, id)}:$at"
    fun counts(keys: Collection<String>, scope: String): Map<String, Int> = keys.filter { it.startsWith("moved:$scope:") }
        .groupingBy { it.removePrefix("moved:$scope:").substringBefore(':') }.eachCount()
}

data class ReminderCandidate(val key: String, val task: ReminderTask, val at: Instant) {
    /** The same task whatever its dates and versions are. */
    val place: String get() = "${task.scope}:${task.id}"
}

object ReminderPolicy {
    fun dateOnly(date: String, time: String, zone: String): Instant =
        LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(ZoneId.of(zone))
            .withEarlierOffsetAtOverlap().toInstant()

    fun candidates(tasks: List<ReminderTask>, me: String, allTasks: Boolean, revision: Long): List<ReminderCandidate> {
        val byId = tasks.associateBy { it.id }
        return tasks.mapNotNull { task ->
            if (!task.open || task.deleted || (!allTasks && task.claimant != null && task.claimant != me))
                return@mapNotNull null
            val parent = task.parentId?.let(byId::get)
            if (task.parentId != null && (parent == null || !parent.open || parent.deleted)) return@mapNotNull null
            val due = task.dueAt ?: task.snoozeAt ?: return@mapNotNull null
            val at = listOfNotNull(due, task.snoozeAt, parent?.snoozeAt).max()
            // Include values as well as versions because offline edits have not received server versions.
            val identity = listOf(task.scope, task.id, task.dueRevision, task.dueAt,
                task.snoozeRevision, task.snoozeAt, task.deletionRevision,
                parent?.id, parent?.snoozeRevision, parent?.snoozeAt, parent?.deletionRevision, revision)
            val key = MessageDigest.getInstance("SHA-256").digest(identity.joinToString("\n").toByteArray())
                .joinToString("") { "%02x".format(it) }
            ReminderCandidate(key, task, at)
        }.sortedWith(compareBy<ReminderCandidate> { it.at }.thenBy { it.task.scope }.thenBy { it.task.id })
    }

    /** Due reminders that have not been shown. An old one counts only if this phone already [knew] its task,
     * so turning reminders on or joining a household does not bring up a backlog. */
    fun missed(candidates: List<ReminderCandidate>, delivered: Set<String>, now: Instant, knew: Set<String> = emptySet()) =
        candidates.filter { it.at <= now && it.key !in delivered && (recent(it, now) || it.place in knew) }

    /** The reminders that get the room, latest first. Equal times keep their order, so nothing swaps back and forth. */
    fun latest(candidates: List<ReminderCandidate>, room: Int) = candidates.sortedByDescending { it.at }.take(room)

    fun recent(candidate: ReminderCandidate, now: Instant) = candidate.at >= now.minusSeconds(24 * 60 * 60)

    fun next(candidates: List<ReminderCandidate>, now: Instant): Instant? =
        candidates.firstOrNull { it.at > now }?.at
}
