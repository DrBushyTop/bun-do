package fi.bundo.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import fi.bundo.BunDoApplication
import fi.bundo.MainActivity
import fi.bundo.R
import fi.bundo.data.AccountData
import fi.bundo.data.ReminderCoordinator
import fi.bundo.data.ReminderSink
import fi.bundo.data.SharedRepository
import fi.bundo.data.SharedSyncWorker
import fi.bundo.data.TaskBrief
import fi.bundo.data.nullableString
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal class AndroidReminders(private val context: Context, private val data: AccountData) : ReminderSink {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val tag = "reminders:${data.lease.owner}"

    init { manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.reminders_title),
        NotificationManager.IMPORTANCE_DEFAULT).apply { lockscreenVisibility = Notification.VISIBILITY_PRIVATE }) }

    override val capacity get() = MAX_SHOWN
    override fun permitted() = permissionGranted(context)
    private fun active() = manager.activeNotifications.filter { it.tag == tag }.map { it.id }.toSet()
    // Android posts and cancels in its own time, so between two reads this keeps count of what was asked of it.
    private var up: Set<Int>? = null
    private fun up() = up ?: (active() - SUMMARY).also { up = it }
    override fun cancel() { active().forEach { manager.cancel(tag, it) }; manager.cancel(tag, SUMMARY); up = emptySet() }

    override fun showing(keys: Set<String>): Set<String> { up = null; return keys.filter { id(it) in up() }.toSet() }

    override fun remove(keys: Set<String>, waiting: Int) {
        val gone = keys.map(::id).toSet()
        gone.forEach { manager.cancel(tag, it) }
        up = up() - gone
        // Android takes a group's remaining notifications down with its summary, so it goes only with the last one.
        if (up().isEmpty()) manager.cancel(tag, SUMMARY)
        else if (permitted()) try { manager.notify(tag, SUMMARY, summary(waiting)) } catch (_: SecurityException) { cancel() }
    }

    /** One notification per task, so putting one away never hides the others. */
    override fun post(candidates: List<ReminderCandidate>, waiting: Int, silent: Boolean): Set<String>? {
        if (!permitted()) return null
        val showing = up()
        val chosen = candidates.take((MAX_SHOWN - showing.size).coerceAtLeast(0))
        val ids = showing + chosen.map { id(it.key) }
        // Permission can be revoked between the preceding check and this call.
        return try {
            chosen.forEachIndexed { index, candidate ->
                manager.notify(tag, id(candidate.key), reminder(candidate, silent = silent || index > 0))
            }
            up = ids
            if (ids.size > 1) manager.notify(tag, SUMMARY, summary(waiting))
            if (permitted()) chosen.map { it.key }.toSet() else null
        } catch (_: SecurityException) { cancel(); null }
    }

    private fun id(key: String) = key.hashCode().let { if (it == SUMMARY) it - 1 else it }
    private fun waitingText(count: Int) = context.resources.getQuantityString(R.plurals.reminders_waiting, count, count)

    private fun summary(waiting: Int) = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.bun_do)
        .setContentTitle(waitingText(waiting)).setGroup(tag).setGroupSummary(true).setSilent(true).setOnlyAlertOnce(true)
        .setContentIntent(open(null, false)).setAutoCancel(false).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).build()

    private fun reminder(candidate: ReminderCandidate, silent: Boolean): Notification {
        val task = candidate.task
        val brief = TaskBrief.parse(task.description)
        val step = brief.next.ifEmpty { task.step }.take(MAX_TEXT)
        val decide = task.moves >= DECISION_MOVES
        // What to do comes first, also when the task keeps slipping. One line shows when the reminder is closed, the rest when it is open.
        val lines = listOf(if (step.isEmpty()) "" else "${TaskBrief.ARROW} $step", brief.why.take(MAX_TEXT),
            if (decide) context.resources.getQuantityString(R.plurals.task_moved, task.moves, task.moves) else "").filter(String::isNotEmpty)
        val public = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.bun_do)
            .setContentTitle(context.getString(R.string.app_name)).setContentText(waitingText(1))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC).build()
        val builder = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.bun_do)
            .setContentTitle(task.title.take(120).replace('\n', ' '))
            .setContentIntent(open(candidate, false)).setAutoCancel(false).setGroup(tag)
            .setDeleteIntent(broadcast(candidate, ReminderActionWorker.DISMISSED))
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setSortKey("%019d".format(candidate.at.toEpochMilli())).setWhen(candidate.at.toEpochMilli()).setShowWhen(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public)
            .setOnlyAlertOnce(true).setSilent(silent)
        if (lines.isNotEmpty()) builder.setContentText(lines.first().replace('\n', ' ')).setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
        if (task.place.isNotEmpty()) builder.setSubText(task.place)
        if (task.completable) builder.addAction(action(R.string.reminders_done, candidate, ReminderActionWorker.DONE))
        if (decide) {
            builder.addAction(NotificationCompat.Action.Builder(0, context.getString(R.string.reminders_pick_day), open(candidate, true)).build())
            if (task.completable) builder.addAction(action(R.string.task_cancel, candidate, ReminderActionWorker.NOT_NEEDED))
        } else {
            if (task.family) builder.addAction(NotificationCompat.Action.Builder(0, context.getString(R.string.task_move_when), open(candidate, true)).build())
            else builder.addAction(action(R.string.reminders_hour, candidate, ReminderActionWorker.LATER))
            TaskBrief.linksIn(task.description).firstOrNull()?.let { link ->
                val view = PendingIntent.getActivity(context, id(candidate.key),
                    Intent(Intent.ACTION_VIEW, link.url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                builder.addAction(NotificationCompat.Action.Builder(0, context.getString(R.string.reminders_open_link, link.label), view).build())
            }
        }
        return builder.build()
    }

    private fun open(candidate: ReminderCandidate?, move: Boolean): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).setAction(if (move) OpenTask.MOVE else OpenTask.VIEW)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (candidate != null) intent.putExtra("scope", candidate.task.scope).putExtra("task", candidate.task.id)
        return PendingIntent.getActivity(context, candidate?.let { id(it.key) } ?: 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun broadcast(candidate: ReminderCandidate, kind: String): PendingIntent = PendingIntent.getBroadcast(context, 0,
        Intent(context, ReminderReceiver::class.java).setAction(kind)
            .setData("bundo-reminder:${data.lease.owner}/${candidate.key}".toUri()).putExtra("key", candidate.key)
            .putExtra("owner", data.lease.owner).putExtra("scope", candidate.task.scope).putExtra("task", candidate.task.id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    // A locked phone in someone else's hands cannot finish or drop a task. The receiver sees to it before Android 12.
    private fun action(label: Int, candidate: ReminderCandidate, kind: String) = NotificationCompat.Action.Builder(0,
        context.getString(label), broadcast(candidate, kind)).setAuthenticationRequired(kind in ReminderActionWorker.UNLOCKED).build()

    private fun alarm(): PendingIntent = PendingIntent.getBroadcast(context, 0,
        Intent(context, ReminderReceiver::class.java).setAction("fi.bundo.REMINDER_ALARM")
            .setData("bundo-reminder:${data.lease.owner}".toUri())
            .putExtra("owner", data.lease.owner).putExtra("generation", data.lease.generation),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    override fun schedule(at: Instant?) {
        val pending = alarm()
        alarms.cancel(pending)
        if (at != null) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), pending)
    }

    companion object {
        const val CHANNEL = "household-reminders"
        private const val SUMMARY = 1
        // Android drops an app's notifications past about 24. The rest still count in the summary.
        private const val MAX_SHOWN = 8
        private const val MAX_TEXT = 400
        fun permissionGranted(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java)
            return (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
                manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }
        fun stop(context: Context, data: AccountData) {
            AndroidReminders(context, data).apply { cancel(); schedule(null) }
        }
    }
}

class ReminderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext as BunDoApplication
        val data = app.accounts.matching(inputData.getString("owner"), inputData.getString("generation"))
            ?: return Result.success()
        return try {
            ReminderCoordinator(data, AndroidReminders(applicationContext, data)).reconcile()
            Result.success()
        } catch (error: CancellationException) { throw error }
        catch (_: Exception) { Result.retry() }
    }

    companion object {
        fun request(context: Context, data: AccountData) {
            if (data.identity == null || !data.lease.active) return
            WorkManager.getInstance(context).enqueueUniqueWork("reminders-now:${data.lease.owner}",
                ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<ReminderWorker>()
                    .addTag("account:${data.lease.owner}")
                    .setInputData(workDataOf("owner" to data.lease.owner, "generation" to data.lease.generation)).build())
        }
        fun start(context: Context, data: AccountData) {
            if (data.identity == null) return
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("reminders:${data.lease.owner}",
                ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<ReminderWorker>(15, TimeUnit.MINUTES)
                    .addTag("account:${data.lease.owner}")
                    .setInputData(workDataOf("owner" to data.lease.owner, "generation" to data.lease.generation)).build())
            request(context, data)
        }
    }
}

/** Which task a reminder opens. The ids are looked up in the signed-in account, never trusted as content. */
data class OpenTask(val scope: String, val id: String, val move: Boolean) {
    companion object {
        const val VIEW = "fi.bundo.OPEN_TASK"
        const val MOVE = "fi.bundo.MOVE_TASK"
        fun from(intent: Intent?): OpenTask? {
            if (intent?.action != VIEW && intent?.action != MOVE) return null
            return OpenTask(intent.getStringExtra("scope") ?: return null, intent.getStringExtra("task") ?: return null, intent.action == MOVE)
        }
    }
}

/** Runs a reminder's button through the same journal as the app. If the task has changed meanwhile, the
 * reminder simply stays up and the task can be opened instead. */
class ReminderActionWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        // A reminder outlives the process, and with it the lease generation. The account owner is what must match.
        val data = withTimeoutOrNull(15_000) { (applicationContext as BunDoApplication).accounts.active.first { it != null } }
            ?.takeIf { it.lease.active && it.lease.owner == inputData.getString("owner") } ?: return Result.success()
        val scope = inputData.getString("scope") ?: return Result.success()
        try {
            if (inputData.getString("kind") == DISMISSED) {
                val key = inputData.getString("key") ?: return Result.success()
                val task = inputData.getString("task") ?: return Result.success()
                ReminderCoordinator(data, AndroidReminders(applicationContext, data)).dismissed(key, scope, task)
                ReminderWorker.request(applicationContext, data) // Another may have waited for the room.
                return Result.success()
            }
            val workspace = data.database.shared().workspace(scope) ?: return Result.success()
            if (workspace.registration != data.registrationId) return Result.success()
            val repository = SharedRepository(data.database, data.lease, scope, workspace.registration)
            val task = repository.taskStates.first().find { it.getString("id") == inputData.getString("task") }
            val membership = workspace.membership?.let { JSONObject(it) }
            val me = membership?.optString("me")
            // Someone who has left the household no longer holds a task.
            val claimant = task?.nullableString("claimantId")?.takeIf { it in ReminderCoordinator.activeMembers(membership) }
            if (task != null && task.isNull("deletion") && task.optString("lifecycle", "OPEN") == "OPEN") when (inputData.getString("kind")) {
                DONE -> if (claimant == null || claimant == me) repository.act("CompleteTask", task.toString())
                NOT_NEEDED -> if (claimant == null || claimant == me) repository.act("CancelTask", task.toString())
                LATER -> repository.act("SetSnooze", task.toString(), until = Instant.now().plusSeconds(3600).toString())
            }
        } catch (error: CancellationException) { throw error }
        catch (_: Exception) { return Result.success() }
        SharedSyncWorker.request(applicationContext, data)
        ReminderWorker.request(applicationContext, data)
        return Result.success()
    }

    companion object {
        const val DONE = "fi.bundo.REMINDER_DONE"
        const val LATER = "fi.bundo.REMINDER_LATER"
        const val NOT_NEEDED = "fi.bundo.REMINDER_NOT_NEEDED"
        const val DISMISSED = "fi.bundo.REMINDER_DISMISSED"
        val UNLOCKED = listOf(DONE, NOT_NEEDED)
        fun request(context: Context, intent: Intent) {
            val owner = intent.getStringExtra("owner")
            WorkManager.getInstance(context).enqueueUniqueWork(
                "${if (intent.action == DISMISSED) "reminder-dismissed" else "reminder-action"}:${intent.dataString}",
                ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ReminderActionWorker>().addTag("account:$owner")
                    .setInputData(workDataOf("owner" to owner, "kind" to intent.action, "key" to intent.getStringExtra("key"),
                        "scope" to intent.getStringExtra("scope"), "task" to intent.getStringExtra("task"))).build())
        }
    }
}

/** System events carry no household content. The active account is restored through AccountStore. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val accounts = (context.applicationContext as BunDoApplication).accounts
        if (intent.action in ReminderActionWorker.UNLOCKED && Build.VERSION.SDK_INT < 31 &&
            context.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) return
        if (intent.action in ReminderActionWorker.UNLOCKED + ReminderActionWorker.LATER + ReminderActionWorker.DISMISSED) {
            ReminderActionWorker.request(context, intent)
            return
        }
        val data = if (intent.action == "fi.bundo.REMINDER_ALARM")
            accounts.matching(intent.getStringExtra("owner"), intent.getStringExtra("generation"))
        else accounts.active.value
        data?.let { ReminderWorker.request(context, it) }
    }
}
