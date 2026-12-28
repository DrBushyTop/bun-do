package fi.bundo.data

import androidx.room.withTransaction
import fi.bundo.reminders.ReminderMoves
import java.util.UUID
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

data class SharedRequest(val worker: String, val workspace: SharedWorkspace, val envelope: String?)
data class ChecklistDraft(val taskId: String, val title: String, val text: String, val details: String? = null)

/** No transaction spans a network call. The Room worker token fences every response apply. */
class SharedRepository(
    private val database: InboxDatabase,
    private val lease: DataLease,
    val scope: String,
    private val registration: String,
) : TaskEditorRepository {
    private val dao = database.shared()
    val taskStates = combine(dao.projection(scope), dao.observeAllIntents(), dao.observeWorkspace(scope)) { rows, intents, state ->
        SharedTaskActions.ordered(rows, intents, state)
    }
    override val tasks = taskStates.map { rows -> rows.map(SharedProtocol::inbox) }
    override val drafts = dao.drafts(scope).map { rows -> rows.filterNot { it.key.startsWith("checklist:") || it.key.startsWith("lists:") || it.key.startsWith("visibility:") }.map { EditorDraft(it.key, it.title, it.description, it.savedAt, it.details) } }
    internal val adventure = combine(dao.observeWorkspace(scope), dao.observeBase(scope), dao.observeAllIntents()) { state, base, intents ->
        state?.takeIf { it.blocked == null }?.adventure?.let { saved ->
            AdventureSnapshot.read(JSONObject(saved)).project(state, base.map { JSONObject(it.snapshot) }, intents.filter { it.scope == scope }.sortedBy { it.sequence.toULong() })
        }
    }
    /** How many times each task has been postponed on this phone. */
    val moves = database.reminders().observeMoves().map { ReminderMoves.counts(it, scope) }
    val workspace = dao.observeWorkspace(scope)
    val problems = dao.problems(scope)
    val recovery = dao.observeRecovery(scope)
    val canonical = dao.observeBase(scope).map { rows ->
        rows.filter { JSONObject(it.snapshot).optString("entityType") != "PURGED_TASK" }.associate { it.id to it.snapshot }
    }

    /** The displayed snapshot binds confirmation and dependencies to what the user actually saw. */
    suspend fun act(kind: String, displayed: String, confirmedClaimant: String? = null,
        after: String? = null, before: String? = null, until: String? = null, instructions: String? = null,
        expectedOrder: List<String>? = null) =
        recordAction(kind, displayed, confirmedClaimant, after, before, until, instructions, expectedOrder = expectedOrder)

    /** A successful server round trip is required before admitting a schedule change.
     * Once admitted, its immutable outbox entry survives an ambiguous delivery like other commands. */
    suspend fun changeRepeat(displayed: String, blueprint: String?, checkConnection: suspend () -> Unit): String {
        checkConnection()
        return recordAction(if (blueprint == null) "StopRepeat" else "ConfigureRepeat", displayed, repeat = blueprint, schedule = true)
    }

    private suspend fun recordAction(kind: String, displayed: String, confirmedClaimant: String? = null,
        after: String? = null, before: String? = null, until: String? = null, instructions: String? = null,
        repeat: String? = null, schedule: Boolean = false, expectedOrder: List<String>? = null) = lease.access {
        require(kind in SharedTaskActions.kinds && kind !in SharedChecklistActions.splitKinds &&
            (kind !in SharedTaskActions.repeatKinds || schedule))
        database.withTransaction {
            val state = current()
            check(state.blocked == null && dao.recoveryState(scope) == null)
            if (expectedOrder != null) {
                require(kind == "MoveTask")
                val roots = SharedTaskActions.ordered(dao.projectionRows(scope, state.projectionGeneration), dao.intents(scope), state)
                    .filter { it.isNull("parentId") && it.isNull("deletion") && it.optString("lifecycle", "OPEN") == "OPEN" }
                    .map { it.getString("id") }
                check(roots == expectedOrder) { "Queue changed" }
            }
            val task = JSONObject(displayed)
            check(if (kind == "RestoreTask") task.optJSONObject("deletion")?.optBoolean("purging") == false
                else task.isNull("deletion"))
            val id = task.getString("id")
            check(sameJson(task, JSONObject(checkNotNull(dao.task(scope, id)).snapshot))) { "Task changed" }
            val me = JSONObject(checkNotNull(state.membership)).getString("me")
            val sequence = state.nextSequence.toULong()
            check(sequence < ULong.MAX_VALUE)
            val tasks = projected(state)
            val prior = dao.intents(scope).filter { SharedTaskActions.pending(it, state.revision) &&
                SharedChecklistActions.writes(it, task, tasks).isNotEmpty() }
            val payload = JSONObject().put("taskId", id)
            if (kind in SharedTaskActions.repeatKinds) {
                check(task.isNull("parentId"))
                check(prior.isEmpty()) { "Sync this task first" }
                repeat?.let { value ->
                    val blueprint = JSONObject(value)
                    require(InboxLimits.valid(blueprint.getString("title"), blueprint.nullableString("description").orEmpty()))
                    for (key in listOf("frequency", "weekday", "zoneId", "title", "description")) payload.put(key, blueprint.get(key))
                }
            }
            if (kind in SharedTaskActions.cleanupKinds) payload.put("requestId", task.optJSONObject("cleanup")?.opt("id") ?: JSONObject.NULL)
            if (kind == "RequestSplit") payload.put("instructions", instructions ?: JSONObject.NULL)
            if (kind == "SetListPinned") payload.put("pinned", !task.optBoolean("listPinned"))
            if (kind == "CompleteTask") payload.put("confirmedClaimantId", confirmedClaimant ?: JSONObject.NULL)
            if (kind == "MoveTask") payload.put("expectedParentId", task.opt("parentId") ?: JSONObject.NULL)
                .put("afterTaskId", after ?: JSONObject.NULL).put("beforeTaskId", before ?: JSONObject.NULL)
            if (kind == "SetSnooze") payload.put("until", checkNotNull(until))
            val action = SharedTaskActions.capture(kind, task, prior, payload, me, tasks, registration)
            dao.saveIntent(SharedIntent(scope, sequence.toString(), id, kind, task.getString("title"), task.nullableString("description"),
                false, false, task.human("title"), task.human("description"), task.decimal("deletionVersion").toString(),
                prior.lastOrNull()?.sequence, SharedProtocol.context(), taskAction = action))
            val next = state.copy(nextSequence = (sequence + 1u).toString(), journalVersion = state.journalVersion + 1)
            dao.saveWorkspace(next)
            rebuild(next)
            if (kind == "SetSnooze") recordMove(id)
            lease.check()
            sequence.toString()
        }
    }

    private suspend fun recordMove(id: String) = database.reminders().delivered(
        listOf(System.currentTimeMillis().let { ReminderDelivery(ReminderMoves.key(scope, id, it), it) }))

    /** Takes back the latest hiding of a task, returning to [until] when it was already hidden before that.
     * A delay taken back at once was never a delay. */
    suspend fun undoSnooze(displayed: String, until: String?) {
        val earlier = until?.takeIf { java.time.Instant.parse(it) > java.time.Instant.now() }
        if (earlier == null) act("ClearSnooze", displayed) else act("SetSnooze", displayed, until = earlier)
        lease.access {
            // Hiding it again counted as a move of its own.
            repeat(if (earlier == null) 1 else 2) { database.reminders().forgetLastMove(ReminderMoves.task(scope, JSONObject(displayed).getString("id"))) }
            lease.check()
        }
    }

    /** Changes only what differs between [shown] and [details]: the deadline, the urgency or both. A change that
     * arrived while a picker was open is kept. An unfinished text draft of the same task keeps its own basis. */
    suspend fun changeDue(id: String, shown: String, details: String): String = lease.access {
        database.withTransaction {
            val state = current()
            check(state.blocked == null && dao.recoveryState(scope) == null)
            val basis = editBasis(id, state)
            val task = basis.getJSONObject("task")
            check(task.isNull("deletion"))
            val before = JSONObject(shown); val next = JSONObject(details); val latest = SharedTaskDetails.values(task, state)
            if (!sameJson(before.opt("due"), next.opt("due"))) {
                check(sameJson(before.opt("due"), latest.opt("due"))) { "Task changed" }
                latest.put("due", next.opt("due"))
            }
            if (before.optBoolean("urgent") != next.optBoolean("urgent")) latest.put("urgent", next.optBoolean("urgent"))
            commitInTransaction(EditorDraft(id, task.getString("title"), task.nullableString("description").orEmpty(), details = latest.toString()),
                removeDraft = false, currentBasis = basis)
        }
    }

    /** Puts back the deadline a move replaced, unless it has been changed again since. Neither the move nor taking it back counts as a delay. */
    suspend fun undoDue(id: String, moved: String, before: String) {
        changeDue(id, moved, before)
        fun due(details: String) = JSONObject(details).optJSONObject("due")
        lease.access {
            repeat(listOf(due(before) to moved, due(moved) to before).count { (old, next) -> SharedTaskDetails.postponed(old, next) }) {
                database.reminders().forgetLastMove(ReminderMoves.task(scope, id)) }
            lease.check()
        }
    }

    private suspend fun projected(state: SharedWorkspace) = dao.projectionRows(scope, state.projectionGeneration)
        .associate { it.id to JSONObject(it.snapshot) }

    suspend fun checklistDraft(id: String): ChecklistDraft = lease.access {
        database.withTransaction {
            val state = current()
            check(state.blocked == null && dao.recoveryState(scope) == null)
            val key = "checklist:$id"
            val saved = dao.draft(scope, key)
            if (saved != null) return@withTransaction ChecklistDraft(id, saved.title, saved.description, saved.details)
            val tasks = projected(state)
            val task = checkNotNull(tasks[id])
            check(task.isNull("parentId") && task.isNull("deletion"))
            val kind = if (task.optBoolean("isChecklist")) "AddChildren" else "SplitTask"
            val pending = dao.intents(scope).filter { SharedTaskActions.pending(it, state.revision) }
            val action = SharedTaskActions.capture(kind, task, pending, JSONObject().put("taskId", id),
                JSONObject(checkNotNull(state.membership)).getString("me"), tasks, registration)
            dao.saveDraft(SharedDraft(scope, key, task.getString("title"), "", System.currentTimeMillis(),
                JSONObject().put("kind", kind).put("action", JSONObject(action)).toString()))
            ChecklistDraft(id, task.getString("title"), "")
        }
    }

    suspend fun saveChecklistDraft(draft: ChecklistDraft) = lease.access {
        require(draft.text.length <= 16000)
        database.withTransaction {
            check(current().blocked == null)
            val saved = checkNotNull(dao.draft(scope, "checklist:${draft.taskId}"))
            dao.saveDraft(saved.copy(description = draft.text, details = draft.details, savedAt = System.currentTimeMillis()))
        }
    }

    suspend fun commitChecklist(id: String) = lease.access {
        database.withTransaction {
            val state = current()
            check(state.blocked == null && dao.recoveryState(scope) == null)
            val saved = checkNotNull(dao.draft(scope, "checklist:$id"))
            val items = SharedSplitPreview.items(ChecklistDraft(id, saved.title, saved.description, saved.details))
            require(SharedSplitPreview.valid(items))
            val basis = JSONObject(checkNotNull(saved.basis))
            val action = basis.getJSONObject("action")
            action.getJSONObject("payload").put("items", JSONArray(items))
            saved.details?.let { action.put("preview", JSONObject(it)) }
            val sequence = state.nextSequence.toULong()
            check(sequence < ULong.MAX_VALUE)
            val intent = SharedIntent(scope, sequence.toString(), id, basis.getString("kind"), saved.title,
                items.joinToString("\n"), false, false, "0", "0", "0", null, SharedProtocol.context(), taskAction = action.toString())
            dao.saveIntent(intent)
            val next = state.copy(nextSequence = (sequence + 1u).toString(), journalVersion = state.journalVersion + 1)
            dao.saveWorkspace(next)
            rebuild(next)
            dao.deleteDraft(scope, saved.key)
            lease.check()
        }
    }

    suspend fun requestSplit(draft: ChecklistDraft) {
        saveChecklistDraft(draft)
        val instructions = draft.details?.let(::JSONObject)?.optString("instructions").orEmpty()
        require(InboxLimits.length(instructions) <= 2000)
        val displayed = lease.access { checkNotNull(dao.task(scope, draft.taskId)).snapshot }
        act("RequestSplit", displayed, instructions = instructions)
    }

    suspend fun manualChecklist(draft: ChecklistDraft): ChecklistDraft = lease.access {
        database.withTransaction {
            val state = current()
            check(state.blocked == null && dao.recoveryState(scope) == null)
            val saved = checkNotNull(dao.draft(scope, "checklist:${draft.taskId}"))
            val tasks = projected(state)
            val task = checkNotNull(tasks[draft.taskId])
            check(task.isNull("parentId") && task.isNull("deletion") && task.optString("lifecycle", "OPEN") == "OPEN")
            val kind = if (task.optBoolean("isChecklist")) "AddChildren" else "SplitTask"
            val action = SharedTaskActions.capture(kind, task, dao.intents(scope).filter { SharedTaskActions.pending(it, state.revision) },
                JSONObject().put("taskId", draft.taskId), JSONObject(checkNotNull(state.membership)).getString("me"), tasks, registration)
            val details = draft.details?.let(::JSONObject) ?: JSONObject()
            val text = SharedSplitPreview.items(draft).joinToString("\n")
            details.remove("rows"); details.remove("sourceDescription")
            val updated = saved.copy(title = task.getString("title"), description = text, details = details.toString(),
                basis = JSONObject().put("kind", kind).put("action", JSONObject(action)).toString())
            dao.saveDraft(updated)
            ChecklistDraft(draft.taskId, updated.title, updated.description, updated.details)
        }
    }

    suspend fun adoptSplit(id: String): ChecklistDraft = lease.access {
        database.withTransaction {
            val state = current()
            check(state.blocked == null && dao.recoveryState(scope) == null)
            val task = JSONObject(checkNotNull(dao.task(scope, id)).snapshot)
            val saved = checkNotNull(dao.draft(scope, "checklist:$id"))
            val updated = SharedSplitPreview.adopt(saved, task, JSONObject(checkNotNull(state.membership)).getString("me"), registration)
            dao.saveDraft(updated)
            ChecklistDraft(id, updated.title, updated.description, updated.details)
        }
    }

    suspend fun undoDelete(id: String, sequence: String) {
        val displayed = lease.access {
            val task = JSONObject(checkNotNull(dao.task(scope, id)).snapshot)
            val group = task.getJSONObject("deletion").getString("groupId")
            check(group == "$registration:$sequence" || group == "pending:$sequence") { "Deletion changed" }
            task.toString()
        }
        act("RestoreTask", displayed)
    }

    /** Undo belongs to this completion, never to a later completion by this or another client. */
    suspend fun undoCompletion(id: String, sequence: String) {
        val displayed = lease.access {
            database.withTransaction {
                val state = current()
                val task = JSONObject(checkNotNull(dao.task(scope, id)).snapshot)
                check(task.optString("lifecycle") == "COMPLETED" && task.isNull("deletion"))
                val intents = dao.intents(scope)
                val completion = checkNotNull(intents.find { it.sequence == sequence && it.taskId == id && it.kind == "CompleteTask" })
                check(completion.status in listOf("PENDING", "SUBMITTED", "ACCEPTED"))
                val tasks = projected(state)
                val pendingLifecycle = intents.filter { SharedTaskActions.pending(it, state.revision) &&
                    "lifecycle" in SharedChecklistActions.writes(it, task, tasks) }
                val receipt = completion.receipt?.let(::JSONObject)?.let { SharedChecklistActions.receiptTask(it, id) }
                if (receipt == null) check(pendingLifecycle.lastOrNull()?.sequence == sequence)
                else {
                    check(task.optString("lifecycleVersion") == receipt.optString("lifecycleVersion"))
                    check(pendingLifecycle.none { it.sequence.toULong() > sequence.toULong() })
                }
                task.toString()
            }
        }
        // recordAction rechecks the exact snapshot and all domain preconditions after the read.
        act("ReopenTask", displayed)
    }

    /** Undo a new capture only while nobody has changed or started using it. */
    suspend fun undoCapture(id: String) {
        val displayed = lease.access {
            database.withTransaction {
                current()
                check(dao.intents(scope).any { it.taskId == id && it.kind == "CreateTask" &&
                    it.status in listOf("PENDING", "SUBMITTED", "ACCEPTED") &&
                    SharedProtocol.taskId(registration, it.sequence) == id })
                val task = JSONObject(checkNotNull(dao.task(scope, id)).snapshot)
                check(task.isNull("lastChange") && task.isNull("deletion") && task.isNull("claimantId") &&
                    task.optString("lifecycle", "OPEN") == "OPEN" && !task.optBoolean("isChecklist") && task.isNull("repeat"))
                task.toString()
            }
        }
        act("DeleteTask", displayed)
    }

    /** Only terminal variants can be dismissed. Pending identities must still obtain their outcome. */
    suspend fun dismiss(sequence: String) = lease.access {
        database.withTransaction {
            current()
            val intent = checkNotNull(dao.intents(scope).find { it.sequence == sequence })
            check(intent.status in listOf("REJECTED", "BLOCKED_DEPENDENCY", "QUARANTINED"))
            dao.saveIntent(intent.copy(status = "DISMISSED"))
        }
    }

    /** Confirmation is bound to the exact canonical state displayed, not a receipt's old conflict value. */
    suspend fun reapply(sequence: String, displayed: String) = lease.access {
        database.withTransaction {
            val state = current()
            check(state.blocked == null && dao.recoveryState(scope) == null)
            val intents = dao.intents(scope)
            val retained = checkNotNull(intents.find { it.sequence == sequence })
            check(retained.status in listOf("REJECTED", "BLOCKED_DEPENDENCY", "QUARANTINED"))
            check(retained.kind == "EditTask")
            check(intents.none { it.taskId == retained.taskId && it.status in listOf("PENDING", "SUBMITTED") })
            val task = JSONObject(checkNotNull(dao.baseTask(scope, state.baseGeneration, retained.taskId)).snapshot)
            check(sameJson(task, JSONObject(displayed)))
            check(task.isNull("deletion"))
            val next = state.nextSequence.toULong()
            check(next < ULong.MAX_VALUE)
            val intent = SharedIntent(scope, next.toString(), retained.taskId, "EditTask",
                if (retained.titleChanged) retained.title else task.getString("title"),
                if (retained.descriptionChanged) retained.description else task.nullableString("description"),
                retained.titleChanged, retained.descriptionChanged, task.human("title"), task.human("description"),
                task.decimal("deletionVersion").toString(), null, SharedProtocol.context(),
                details = SharedTaskDetails.reapply(retained, task, state))
            dao.saveIntent(intent)
            dao.saveIntent(retained.copy(status = "DISMISSED"))
            dao.saveWorkspace(state.copy(nextSequence = (next + 1u).toString(), journalVersion = state.journalVersion + 1))
            rebuild(state)
            lease.check()
        }
    }

    private suspend fun current(): SharedWorkspace = checkNotNull(dao.workspace(scope)).also {
        lease.check()
        check(it.registration == registration)
    }

    override suspend fun draft(key: String): EditorDraft = lease.access {
        database.withTransaction {
            check(current().blocked == null)
            val saved = dao.draft(scope, key)
            if (saved != null) EditorDraft(key, saved.title, saved.description, saved.savedAt, saved.details)
            else if (key == InboxRepository.NEW_DRAFT) EditorDraft(key, details = SharedTaskDetails.values(null, current()).toString())
            else {
                val basis = editBasis(key, current())
                val task = SharedProtocol.inbox(basis.getJSONObject("task"))
                dao.saveDraft(SharedDraft(scope, key, task.title, task.description, System.currentTimeMillis(), basis.toString(), SharedTaskDetails.values(basis.getJSONObject("task"), current()).toString()))
                EditorDraft(key, task.title, task.description, details = SharedTaskDetails.values(basis.getJSONObject("task"), current()).toString())
            }
        }
    }

    override suspend fun saveDraft(draft: EditorDraft) = lease.access {
        database.withTransaction {
            check(current().blocked == null)
            val saved = dao.draft(scope, draft.key)
            val basis = if (saved != null) saved.basis else
                if (draft.key == InboxRepository.NEW_DRAFT) null else editBasis(draft.key, current()).toString()
            dao.saveDraft(SharedDraft(scope, draft.key, draft.title, draft.description,
                draft.savedAt.takeIf { it > 0 } ?: System.currentTimeMillis(), basis, draft.details))
        }
    }

    /** Keep the displayed values and the exact local operation that supplied each group's precondition. */
    private suspend fun editBasis(id: String, state: SharedWorkspace): JSONObject {
        val task = JSONObject(checkNotNull(dao.task(scope, id)).snapshot)
        val pending = dao.intents(scope).filter {
            it.status in listOf("PENDING", "SUBMITTED", "ACCEPTED") &&
            (it.receipt == null || JSONObject(it.receipt).decimal("effectRevision") > state.revision.toULong()) }
        val tasks = projected(state)
        fun after(group: String) = pending.lastOrNull { group in SharedChecklistActions.writes(it, task, tasks) }?.sequence ?: JSONObject.NULL
        return JSONObject().put("task", task)
            .put("titleAfterSequence", after("title")).put("descriptionAfterSequence", after("description"))
            .put("deletionAfterSequence", after("deletion"))
            .put("dueAfterSequence", after("due")).put("urgentAfterSequence", after("urgent"))
    }

    override suspend fun commit(draft: EditorDraft): String = commit(draft, removeDraft = true)

    private suspend fun commit(draft: EditorDraft, removeDraft: Boolean): String = lease.access {
        database.withTransaction { commitInTransaction(draft, removeDraft) }
    }

    /** RecordingStore already holds this account lease and transaction. Keep text and its
     * committed-audio marker in that same transaction without reacquiring the lease mutex. */
    internal suspend fun captureRecordingInTransaction(text: String, capturedAt: Long, review: VoiceDraft? = null, captureContext: String? = null): String {
        check(database.inTransaction())
        lease.check()
        val original = VoiceDraft.from(text)
        val due = review?.dueDate?.takeIf(String::isNotEmpty)?.let { chosen ->
            val time = chosen.substringAfter('T', "")
            SharedTaskDetails.values(null, current()).let { it.put("due", JSONObject().put("kind", if (time.isEmpty()) "DATE_ONLY" else "DATE_TIME")
                .put("localDate", chosen.substringBefore('T')).put("localTime", time.ifEmpty { JSONObject.NULL }).put("zoneId", it.getString("zoneId"))) }.toString()
        }
        val id = commitInTransaction(EditorDraft(InboxRepository.NEW_DRAFT, original.title, original.description, details = due), removeDraft = false,
            captureContext = captureContext ?: SharedProtocol.context(java.time.Instant.ofEpochMilli(capturedAt)))
        // Keep verbatim capture provenance while applying the user's accepted review atomically.
        if (review != null && (review.title != original.title || review.description != original.description))
            commitInTransaction(EditorDraft(id, review.title, review.description), removeDraft = false)
        if (!review?.items.isNullOrEmpty()) {
            val items = review!!.items
            require(SharedSplitPreview.valid(items))
            val state = current()
            val tasks = projected(state)
            val task = checkNotNull(tasks[id])
            val pending = dao.intents(scope).filter { SharedTaskActions.pending(it, state.revision) }
            val action = SharedTaskActions.capture("SplitTask", task, pending,
                JSONObject().put("taskId", id).put("items", JSONArray(items)),
                JSONObject(checkNotNull(state.membership)).getString("me"), tasks, registration)
            val sequence = state.nextSequence.toULong()
            check(sequence < ULong.MAX_VALUE)
            dao.saveIntent(SharedIntent(scope, sequence.toString(), id, "SplitTask", review.title,
                items.joinToString("\n"), false, false, "0", "0", "0", null, SharedProtocol.context(), taskAction = action))
            val next = state.copy(nextSequence = (sequence + 1u).toString(), journalVersion = state.journalVersion + 1)
            dao.saveWorkspace(next)
            rebuild(next)
        }
        return id
    }

    private suspend fun commitInTransaction(draft: EditorDraft, removeDraft: Boolean, captureContext: String? = null,
        currentBasis: JSONObject? = null): String {
        require(InboxLimits.valid(draft.title, draft.description) && SharedTaskDetails.valid(draft.details))
        val state = current()
        check(state.blocked == null)
        val sequence = state.nextSequence.toULong()
        check(sequence < ULong.MAX_VALUE)
        val creating = draft.key == InboxRepository.NEW_DRAFT
        val id = if (creating) SharedProtocol.taskId(registration, sequence.toString()) else draft.key
        val saved = if (creating || currentBasis != null) null else dao.draft(scope, id)
        // A pre-baseline draft remains exportable but cannot be silently rebased on a new shared value.
        val basis = if (creating) null else if (saved != null) JSONObject(checkNotNull(saved.basis))
            else currentBasis ?: editBasis(id, state)
        val old = basis?.getJSONObject("task")
        val titleChanged = creating || old!!.getString("title") != draft.title
        val descriptionChanged = creating || old!!.nullableString("description").orEmpty() != draft.description
        val detailEdit = SharedTaskDetails.intent(draft, old, basis, SharedTaskActions.ordered(dao.projectionRows(scope, state.projectionGeneration), dao.intents(scope), state), state)
        if (!titleChanged && !descriptionChanged && detailEdit == null) {
            if (currentBasis == null) dao.deleteDraft(scope, draft.key)
            return id
        }
        if (SharedTaskDetails.postponed(old?.optJSONObject("due"), detailEdit)) recordMove(id)
        val prior = dao.intents(scope).lastOrNull { it.taskId == id && it.status in listOf("PENDING", "SUBMITTED", "ACCEPTED") &&
            (it.receipt == null || JSONObject(it.receipt).decimal("effectRevision") > state.revision.toULong()) }
        val intent = SharedIntent(scope, sequence.toString(), id, if (creating) "CreateTask" else "EditTask",
            draft.title, draft.description, titleChanged, descriptionChanged,
            old?.human("title") ?: "0", old?.human("description") ?: "0", old?.decimal("deletionVersion")?.toString() ?: "0",
            prior?.sequence, captureContext ?: SharedProtocol.context(),
            titleAfterSequence = basis?.nullableString("titleAfterSequence"),
            descriptionAfterSequence = basis?.nullableString("descriptionAfterSequence"),
            deletionAfterSequence = basis?.nullableString("deletionAfterSequence"), details = detailEdit)
        dao.saveIntent(intent)
        dao.saveWorkspace(state.copy(nextSequence = (sequence + 1u).toString(), journalVersion = state.journalVersion + 1))
        if (removeDraft) dao.deleteDraft(scope, draft.key)
        if (dao.recoveryState(scope) == null) rebuild(state)
        else {
            val visible = if (creating) SharedProtocol.optimistic(intent)
                else JSONObject(checkNotNull(dao.task(scope, id)).snapshot)
                    .put("title", draft.title).put("description", draft.description)
            if (!creating) SharedTaskDetails.projectEdit(visible, intent)
            dao.saveProjection(SharedProjection(scope, id, visible.toString(), state.projectionGeneration))
        }
        lease.check()
        return id
    }

    /** Both commands enter the durable journal together, so a crash cannot lose the selected items. */
    internal suspend fun startList(value: SavedHouseholdList, standing: Boolean): String = lease.access {
        require(value.valid())
        database.withTransaction {
            check(current().blocked == null && dao.recoveryState(scope) == null)
            val id = commitInTransaction(EditorDraft(InboxRepository.NEW_DRAFT, value.title, value.notes.orEmpty(),
                details = JSONObject().put("listKind", if (standing) "STANDING" else "FINITE").toString()), removeDraft = false)
            val state = current()
            val tasks = projected(state)
            val task = checkNotNull(tasks[id])
            val payload = JSONObject().put("taskId", id).put("items", JSONArray(value.items.map { it.title }))
                .put("notes", JSONArray(value.items.map { it.notes ?: JSONObject.NULL }))
            val action = SharedTaskActions.capture("SplitTask", task, dao.intents(scope).filter { SharedTaskActions.pending(it, state.revision) },
                payload, JSONObject(checkNotNull(state.membership)).getString("me"), tasks, registration)
            val sequence = state.nextSequence.toULong()
            check(sequence < ULong.MAX_VALUE)
            dao.saveIntent(SharedIntent(scope, sequence.toString(), id, "SplitTask", value.title,
                value.items.joinToString("\n") { it.title }, false, false, "0", "0", "0", null, SharedProtocol.context(), taskAction = action))
            val next = state.copy(nextSequence = (sequence + 1u).toString(), journalVersion = state.journalVersion + 1)
            dao.saveWorkspace(next)
            rebuild(next)
            dao.deleteDraft(scope, "lists:preview")
            lease.check()
            id
        }
    }

    internal suspend fun listDraft(key: String): String? = lease.access { dao.draft(scope, "lists:$key")?.description }
    internal suspend fun saveListDraft(key: String, json: String?) = lease.access {
        check(current().blocked == null)
        if (json == null) dao.deleteDraft(scope, "lists:$key")
        else dao.saveDraft(SharedDraft(scope, "lists:$key", "", json, System.currentTimeMillis()))
    }
    internal suspend fun applyListLibrary(workspace: SharedWorkspace, snapshot: JSONObject): Boolean = lease.access {
        database.withTransaction {
            val state = current()
            if (state.blocked != null || dao.recoveryState(scope) != null) return@withTransaction false
            check(workspace.scope == state.scope && workspace.epoch == state.epoch && workspace.registration == state.registration)
            check(snapshot.getString("workspaceId") == state.workspaceId && snapshot.getString("stateEpoch") == state.epoch)
            val library = snapshot.getJSONObject("library")
            val version = library.decimal("version")
            val values = library.getJSONArray("lists")
            require(values.length() <= 32)
            val parsed = (0 until values.length()).map { SavedHouseholdList.read(values.getJSONObject(it)) }
            require(parsed.all { it.valid() } && parsed.map { it.id }.distinct().size == parsed.size)
            val prior = state.listLibrary?.let(::JSONObject)
            if (prior == null || version > prior.decimal("version") || version == prior.decimal("version") && sameJson(prior, library))
                dao.saveWorkspace(state.copy(listLibrary = library.toString()))
            lease.check()
            true
        }
    }

    internal suspend fun visibilityPreview(id: String, target: SharedWorkspace): VisibilityPreview = lease.access {
        database.withTransaction {
            val state = current()
            check(state.blocked == null && dao.recoveryState(scope) == null)
            check(dao.intents(scope).none { SharedTaskActions.pending(it, state.revision) })
            val root = JSONObject(checkNotNull(dao.baseTask(scope, state.baseGeneration, id)).snapshot)
            val childIds = root.optJSONArray("childOrder")?.let { items -> (0 until items.length()).map(items::getString) }.orEmpty()
            val ids = listOf(id) + childIds
            check(dao.allDrafts().none { it.scope == scope && (it.key in ids || it.key.removePrefix("checklist:") in ids) })
            val tasks = ids.map { taskId -> JSONObject(checkNotNull(dao.baseTask(scope, state.baseGeneration, taskId)).snapshot) }
            VisibilityPreview(state, target, tasks)
        }
    }

    internal suspend fun saveVisibilityRequest(request: JSONObject) = lease.access {
        database.withTransaction {
            val key = "visibility:${request.getString("transferId")}"
            val existing = dao.draft(scope, key)
            if (existing != null) {
                check(sameJson(JSONObject(existing.description), request))
                return@withTransaction
            }
            val state = current()
            check(state.revision == request.getString("expectedRevision") && state.blocked == null)
            check(dao.intents(scope).none { SharedTaskActions.pending(it, state.revision) })
            dao.saveDraft(SharedDraft(scope, key, "", request.toString(), System.currentTimeMillis()))
        }
    }

    /** Imports copy selected text into new commands; never copy old envelopes, IDs or sequences. */
    suspend fun copyText(title: String, description: String, capturedAt: Long? = null, captureContext: String? = null): String =
        commit(EditorDraft(InboxRepository.NEW_DRAFT, title, description, details = JSONObject()
            .put("due", JSONObject.NULL).put("urgent", false).put("anonymousCapture", true)
            .put("originalCapture", SharedTaskDetails.importedCapture(capturedAt, captureContext)).toString()), removeDraft = false)

    override suspend fun placement(id: String): String? = lease.access {
        dao.task(scope, id)?.snapshot?.let(::JSONObject)?.nullableString("initialPlacement")
    }

    suspend fun prepare(now: Long, boot: Int): SharedRequest? = prepare(now, boot, journeyOnly = false)

    internal suspend fun prepareJourney(now: Long, boot: Int): SharedRequest? = prepare(now, boot, journeyOnly = true)

    private suspend fun prepare(now: Long, boot: Int, journeyOnly: Boolean): SharedRequest? = lease.access {
        database.withTransaction {
            val state = current()
            if (state.blocked != null || state.worker != null && state.workerBoot == boot && state.workerUntil > now)
                return@withTransaction null
            if (journeyOnly && dao.recoveryState(scope) != null) return@withTransaction null
            val intents = dao.intents(scope)
            var next = if (journeyOnly) null else intents.firstOrNull { it.status in listOf("PENDING", "SUBMITTED") }
            if (dao.recoveryState(scope) != null) next = null
            if (next != null && next.frozen == null) {
                val receipts = intents.filter { it.receipt != null }.associate { it.sequence to JSONObject(it.receipt!!) }
                if (SharedProtocol.dependencies(next).all { it in receipts }) {
                    next = next.copy(frozen = SharedProtocol.freeze(state, next, receipts), status = "SUBMITTED")
                    dao.saveIntent(next)
                } else next = null
            }
            val worker = UUID.randomUUID().toString()
            dao.saveWorkspace(state.copy(worker = worker, workerUntil = now + 150_000, workerBoot = boot))
            lease.check()
            SharedRequest(worker, state, next?.frozen)
        }
    }

    internal suspend fun applyJourney(request: SharedRequest, snapshot: JSONObject): Boolean = lease.access {
        database.withTransaction {
            val state = current()
            if (state.worker != request.worker || state.blocked != null || dao.recoveryState(scope) != null)
                return@withTransaction false
            check(request.workspace.scope == state.scope && request.workspace.epoch == state.epoch &&
                request.workspace.workspaceId == state.workspaceId && request.workspace.registration == state.registration)
            dao.saveWorkspace(state.copy(progress = SharedProgress.accept(state.progress, snapshot)))
            lease.check()
            true
        }
    }

    internal suspend fun applyAdventure(request: SharedRequest, snapshot: JSONObject): Boolean =
        acceptAdventure(request.workspace, request.worker, snapshot)

    /** Artwork and read-only ideas never own the task/command worker. */
    internal suspend fun prepareAdventureRead(): SharedWorkspace? = lease.access {
        current().takeIf { it.blocked == null && dao.recoveryState(scope) == null }
    }

    internal suspend fun applyAdventureRead(workspace: SharedWorkspace, snapshot: JSONObject): Boolean =
        acceptAdventure(workspace, null, snapshot)

    private suspend fun acceptAdventure(workspace: SharedWorkspace, worker: String?, snapshot: JSONObject): Boolean = lease.access {
        database.withTransaction {
            val state = current()
            if (worker != null && state.worker != worker || state.blocked != null || dao.recoveryState(scope) != null) return@withTransaction false
            check(workspace.scope == state.scope && workspace.epoch == state.epoch &&
                workspace.workspaceId == state.workspaceId && workspace.registration == state.registration)
            val parsed = AdventureSnapshot.read(snapshot)
            check(parsed.workspaceId == state.workspaceId && parsed.epoch == state.epoch)
            val prior = state.adventure?.let { AdventureSnapshot.read(JSONObject(it)) }
            if (prior == null || parsed.revision > prior.revision || parsed.revision == prior.revision && sameJson(snapshot, JSONObject(state.adventure)))
                dao.saveWorkspace(state.copy(adventure = snapshot.toString(), adventureFetchedAt = System.currentTimeMillis()))
            lease.check()
            true
        }
    }

    internal suspend fun artworkChoice(id: String): AdventureChoice? = lease.access {
        val state = current()
        if (state.blocked != null || dao.recoveryState(scope) != null) return@access null
        val snapshot = state.adventure?.let { AdventureSnapshot.read(JSONObject(it)) } ?: return@access null
        (listOfNotNull(snapshot.active) + snapshot.proposals).firstOrNull { it.id == id }
    }

    internal suspend fun guidedCreation(): GuidedCreation? = lease.access { current().adventureCreation?.let(GuidedCreation::read) }

    internal suspend fun saveGuidedPlan(request: SharedRequest, snapshot: JSONObject, draft: GuidedDraft) {
        check(applyAdventure(request, snapshot))
        lease.access { database.withTransaction {
            val state = current()
            check(state.worker == request.worker && state.adventureCreation?.let(GuidedCreation::read)?.stage !in listOf("APPROVED", "QUEUED"))
            val parsed = AdventureSnapshot.read(snapshot)
            check(parsed.active == null && parsed.creation == null)
            dao.saveWorkspace(state.copy(adventureCreation = GuidedCreation(java.util.UUID.randomUUID().toString(),
                parsed.revision.toString(), draft, "REVIEW").json().toString()))
        } }
    }
    internal suspend fun approveGuidedCreation(draft: GuidedDraft) = lease.access {
        database.withTransaction {
            val state = current(); check(state.blocked == null && dao.recoveryState(scope) == null)
            val local = GuidedCreation.read(checkNotNull(state.adventureCreation)); check(local.stage == "REVIEW")
            GuidedDraft.read(draft.json())
            val snapshot = AdventureSnapshot.read(JSONObject(checkNotNull(state.adventure)))
            check(snapshot.active == null && snapshot.creation == null)
            dao.saveWorkspace(state.copy(adventureCreation = local.copy(draft = draft, version = snapshot.revision.toString(), stage = "APPROVED").json().toString()))
        }
    }
    internal suspend fun queueGuidedCreation(request: SharedRequest, id: String): GuidedCreation = lease.access {
        database.withTransaction {
            val state = current(); check(state.worker == request.worker && state.blocked == null && dao.recoveryState(scope) == null)
            val local = GuidedCreation.read(checkNotNull(state.adventureCreation)); check(local.id == id)
            if (local.stage == "QUEUED") return@withTransaction local
            check(local.stage == "APPROVED")
            val remote = AdventureSnapshot.read(JSONObject(checkNotNull(state.adventure))).creation!!
            check(remote.getString("id") == id && remote.getString("registrationId") == registration)
            // Use the reservation's approved content, not a late local edit.
            val approved = GuidedDraft.read(remote.getJSONObject("draft"))
            val roots = approved.phases.map { phase -> phase.rootId ?: commitInTransaction(
                EditorDraft(InboxRepository.NEW_DRAFT, checkNotNull(phase.taskTitle), ""), false) }
            val queued = local.copy(draft = approved, stage = "QUEUED", roots = roots)
            dao.saveWorkspace(current().copy(adventureCreation = queued.json().toString()))
            queued
        }
    }
    internal suspend fun endGuidedCreation(request: SharedRequest, id: String) = lease.access {
        database.withTransaction {
            val state = current(); check(state.worker == request.worker)
            if (state.adventureCreation?.let(GuidedCreation::read)?.id == id) dao.saveWorkspace(state.copy(adventureCreation = null))
        }
    }
    internal suspend fun stopGuidedCreation(request: SharedRequest, id: String) = lease.access {
        database.withTransaction {
            val state = current(); check(state.worker == request.worker)
            val local = state.adventureCreation?.let(GuidedCreation::read)
            if (local?.id == id && local.stage == "QUEUED")
                dao.saveWorkspace(state.copy(adventureCreation = local.copy(stage = "ENDED").json().toString()))
        }
    }
    internal suspend fun resetUnstartedGuidedCreation(request: SharedRequest) = lease.access {
        database.withTransaction {
            val state = current(); check(state.worker == request.worker)
            val local = state.adventureCreation?.let(GuidedCreation::read) ?: return@withTransaction
            if (local.stage == "APPROVED") dao.saveWorkspace(state.copy(adventureCreation = local.copy(stage = "REVIEW").json().toString()))
        }
    }
    internal suspend fun clearCancelledGuidedCreation(id: String) = lease.access {
        database.withTransaction {
            val state = current()
            val snapshot = state.adventure?.let { AdventureSnapshot.read(JSONObject(it)) }
            check(snapshot?.creation == null)
            if (state.adventureCreation?.let(GuidedCreation::read)?.id == id) dao.saveWorkspace(state.copy(adventureCreation = null))
        }
    }
    internal suspend fun discardGuidedReview() = lease.access {
        database.withTransaction {
            val state = current()
            check(state.adventureCreation?.let(GuidedCreation::read)?.stage in listOf("REVIEW", "ENDED"))
            dao.saveWorkspace(state.copy(adventureCreation = null))
        }
    }

    internal suspend fun acknowledgeAdventure(id: String, seal: Boolean): Boolean = lease.access {
        database.withTransaction {
            val state = current()
            if (state.blocked != null || dao.recoveryState(scope) != null) return@withTransaction false
            val saved = state.adventure?.let { AdventureSnapshot.read(JSONObject(it)) } ?: return@withTransaction false
            if (saved.active?.id != id || (if (seal) state.adventureSeal else state.adventureBow) == id) return@withTransaction false
            val projected = saved.project(state, dao.base(scope).map { JSONObject(it.snapshot) }, dao.intents(scope))
            if (!projected.complete) return@withTransaction false
            dao.saveWorkspace(if (seal) state.copy(adventureSeal = id) else state.copy(adventureBow = id))
            true
        }
    }

    suspend fun release(request: SharedRequest) = lease.access {
        database.withTransaction {
            val state = current()
            if (state.worker == request.worker) dao.saveWorkspace(state.copy(worker = null, workerUntil = 0))
        }
    }

    suspend fun block(request: SharedRequest, reason: String) = blockAccess(request, reason, false)

    internal suspend fun blockAdventureRead(workspace: SharedWorkspace, reason: String) =
        blockAccess(SharedRequest("", workspace, null), reason, true)

    private suspend fun blockAccess(request: SharedRequest, reason: String, artwork: Boolean) = lease.access {
        database.withTransaction {
            val state = current()
            if (!artwork && state.worker != request.worker) return@withTransaction
            if (state.scope != request.workspace.scope || state.epoch != request.workspace.epoch ||
                state.workspaceId != request.workspace.workspaceId || state.registration != request.workspace.registration) return@withTransaction
            dao.saveWorkspace(state.copy(blocked = reason, worker = null, listLibrary = null, progress = null, adventure = null, adventureBow = null, adventureSeal = null, adventureCreation = null))
            for (intent in dao.intents(scope)) {
                val quarantine = intent.status in listOf("PENDING", "SUBMITTED") ||
                    intent.status == "ACCEPTED" && intent.receipt?.let { JSONObject(it).decimal("effectRevision") > state.revision.toULong() } == true
                val receipt = if (reason == "FORBIDDEN") intent.receipt?.let {
                    JSONObject(it).put("task", JSONObject.NULL).put("relatedTasks", JSONObject.NULL).toString()
                } else intent.receipt
                if (reason == "FORBIDDEN" && intent.status == "ACCEPTED" && !quarantine) {
                    dao.deleteIntent(scope, intent.sequence)
                    continue
                }
                dao.saveIntent(intent.copy(receipt = receipt,
                    taskAction = if (reason == "FORBIDDEN") SharedSplitPreview.forbiddenAction(intent.taskAction) else intent.taskAction,
                    title = if (reason == "FORBIDDEN" && !intent.titleChanged) "" else intent.title,
                    description = if (reason == "FORBIDDEN" && !intent.descriptionChanged && intent.kind !in SharedChecklistActions.splitKinds) null else intent.description,
                    status = if (quarantine) "QUARANTINED" else intent.status,
                    problem = if (quarantine) reason else intent.problem))
            }
            if (reason == "FORBIDDEN") {
                dao.clearBase(scope)
                dao.deleteRecovery(scope)
                // Draft baselines can include remote values, while their edited text remains recoverable.
                for (draft in dao.allDrafts().filter { it.scope == scope }) {
                    val checklist = draft.key.startsWith("checklist:")
                    val original = draft.basis?.let(::JSONObject)?.optJSONObject("task")
                    val retained = if (checklist) SharedSplitPreview.forbiddenDraft(draft) else draft
                    dao.saveDraft(retained.copy(basis = null, details = SharedTaskDetails.authoredDraft(retained.details, original),
                        title = if (checklist || original?.getString("title") == draft.title) "" else draft.title,
                        description = if (!checklist && original?.nullableString("description").orEmpty() == draft.description) "" else retained.description))
                }
            }
            dao.clearProjection(scope)
            lease.check()
        }
    }

    /** Throws before commit for incomplete pages, invalid receipts and expired account/worker generations. */
    suspend fun apply(request: SharedRequest, response: JSONObject): Boolean = lease.access {
        database.withTransaction {
            val state = current()
            check(state.worker == request.worker && state.cursor == request.workspace.cursor && state.epoch == request.workspace.epoch)
            check(response.getString("workspaceId") == state.workspaceId && response.getString("stateEpoch") == state.epoch)
            val after = response.decimal("afterRevision")
            val through = response.decimal("throughRevision")
            val target = response.decimal("targetRevision")
            val head = response.decimal("headRevision")
            require(after == state.revision.toULong() && after <= through && through <= target && target <= head)
            require(response.getBoolean("hasMore") == (through < target))
            var expected = after
            val groups = response.getJSONArray("groups")
            for (index in 0 until groups.length()) {
                val group = groups.getJSONObject(index)
                check(expected < ULong.MAX_VALUE)
                require(group.decimal("revision") == expected + 1u)
                val parts = group.getJSONArray("parts")
                require(group.getInt("partCount") == 1 && parts.length() == 1)
                val part = parts.getJSONObject(0)
                require(part.getInt("partIndex") == 0)
                val payload = part.getString("payload")
                require(sha256(payload) == group.getString("digest"))
                val tasks = JSONArray(payload)
                val ids = part.getJSONArray("entityIds")
                require(tasks.length() == ids.length())
                val seen = mutableSetOf<String>()
                for (t in 0 until tasks.length()) {
                    val task = tasks.getJSONObject(t)
                    SharedProtocol.validateTask(task, expected + 1u)
                    val id = task.getString("id")
                    require(id == ids.getString(t) && seen.add(id))
                    // Keep the small marker until the next snapshot so older accepted receipts
                    // remain provably applied. Never project its removed content back into a task.
                    dao.saveBase(SharedBase(scope, id, task.toString(), state.baseGeneration))
                }
                expected++
            }
            require(expected == through)
            val intents = dao.intents(scope).associateBy { it.sequence }
            val receipts = response.getJSONArray("receipts")
            for (index in 0 until receipts.length()) {
                val receipt = receipts.getJSONObject(index)
                val operationId = receipt.getString("operationId")
                require(operationId.startsWith("$registration:"))
                val intent = checkNotNull(intents[operationId.removePrefix("$registration:")])
                require(intent.frozen != null && sha256(intent.frozen) == receipt.getString("fingerprint"))
                require(receipt.decimal("effectRevision") in 1uL..head)
                if (intent.receipt != null) require(sameJson(JSONObject(intent.receipt), receipt))
                val code = receipt.getString("code")
                if (code == "ACCEPTED") {
                    val task = receipt.getJSONObject("task")
                    SharedChecklistActions.validateReceipt(receipt)
                    require(task.getString("id") == intent.taskId)
                    SharedTaskDetails.validateReceipt(intent, task)
                    if (intent.titleChanged) require(task.getString("title") == intent.title)
                    if (intent.descriptionChanged) require(task.nullableString("description") == intent.description)
                }
                dao.saveIntent(intent.copy(receipt = receipt.toString(), status = when (code) {
                    "ACCEPTED" -> "ACCEPTED"; "BLOCKED_DEPENDENCY" -> code; else -> "REJECTED"
                }, problem = code.takeUnless { it == "ACCEPTED" }))
            }
            val base = dao.base(scope).associate { it.id to JSONObject(it.snapshot) }
            val updated = dao.intents(scope)
            for (intent in updated.filter { it.status == "ACCEPTED" }) {
                val receipt = JSONObject(checkNotNull(intent.receipt))
                if (receipt.decimal("effectRevision") <= through && receipt.decimal("effectRevision") > state.snapshotRevision.toULong())
                    require(SharedChecklistActions.receiptTasks(receipt).all { SharedProtocol.containsEffect(base[it.getString("id")], it) })
            }
            var acknowledged = state.acknowledged.toULong()
            for (intent in updated.filter { it.sequence.toULong() > acknowledged }) {
                if (intent.sequence.toULong() != acknowledged + 1u || intent.receipt == null ||
                    JSONObject(intent.receipt).decimal("effectRevision") > through) break
                acknowledged++
            }
            val next = state.copy(revision = through.toString(), cursor = response.getString("cursor"),
                acknowledged = acknowledged.toString(), worker = null, workerUntil = 0,
                membership = response.optJSONObject("membership")?.toString() ?: state.membership,
                progress = SharedProgress.accept(state.progress, response.optJSONObject("progress")))
            dao.saveWorkspace(next)
            rebuild(next)
            lease.check()
            response.getBoolean("hasMore") || updated.any { it.status in listOf("PENDING", "SUBMITTED") } ||
                acknowledged > state.acknowledged.toULong()
        }
    }

    internal suspend fun rebuild(state: SharedWorkspace) {
        val rebuilding = dao.recoveryState(scope) != null
        val base = dao.generationBase(scope, if (rebuilding) state.projectionGeneration else state.baseGeneration)
        val intents = dao.intents(scope)
        val replay = SharedProjectionReplay.replay(base.map { JSONObject(it.snapshot) }, intents, state.revision.toULong())
        for (intent in intents) if (replay.problems.containsKey(intent.sequence) && intent.problem != replay.problems[intent.sequence])
            dao.saveIntent(intent.copy(problem = replay.problems[intent.sequence]))
        dao.clearProjectionGeneration(scope, state.projectionGeneration)
        if (state.blocked == null) for ((id, task) in replay.tasks)
            dao.saveProjection(SharedProjection(scope, id, task.toString(), state.projectionGeneration))
    }
}
