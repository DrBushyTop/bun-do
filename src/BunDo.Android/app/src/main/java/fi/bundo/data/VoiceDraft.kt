package fi.bundo.data

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** Durable review text. No shared task exists until the user accepts this draft. */
data class VoiceDraft(val transcript: String, val title: String, val description: String = "", val items: List<String> = emptyList(), val revisionInstruction: String = "",
    /** An ISO date, or date and time, empty when the person said there is none, null while nobody has chosen. */
    val dueDate: String? = null) {
    // Preserve raw lines while typing; trim only when displaying or submitting a complete draft.
    fun normalized() = copy(title = title.trim(), items = items.map(String::trim).filter(String::isNotEmpty))
    /** The day shown for this draft: the person's choice, or else what was said on the day [spoken]. */
    fun due(spoken: LocalDate): String {
        if (dueDate != null) return dueDate
        val said = QuickEntry.parse(title, spoken).takeIf { it.date != null } ?: QuickEntry.parse(transcript, spoken)
        return said.iso()
    }
    /** Settles the day. Words like "tomorrow" leave the title only when they are the date, and links move beside it. */
    fun withDue(spoken: LocalDate): VoiceDraft {
        val due = due(spoken)
        val quick = QuickEntry.parse(title, spoken).takeIf { it.date != null && (it.iso() == due || it.time == null && it.iso() == due.substringBefore('T')) }
            ?: return copy(dueDate = due)
        return copy(title = quick.title, dueDate = due, description = if (quick.links.isEmpty()) description else
            TaskBrief.parse(description).let { it.copy(links = (it.links.lines() + quick.links).joinToString("\n")) }.compose())
    }
    /** What an AI revision becomes. A day already shown stays, unless the revised title names another. */
    fun revised(result: VoiceDraft, instruction: String, spoken: LocalDate): VoiceDraft {
        val before = QuickEntry.parse(title, spoken); val after = QuickEntry.parse(result.title, spoken)
        val renamed = after.date != null && (after.date != before.date || dueDate == null && after.time != null)
        return result.copy(transcript = transcript, revisionInstruction = instruction,
            dueDate = if (renamed) null else dueDate ?: due(spoken).ifEmpty { null })
    }
    private fun QuickEntry.iso() = listOfNotNull(date, time).joinToString("T")
    val valid: Boolean get() = InboxLimits.valid(title, description) && itemsValid
    val itemsValid: Boolean get() = items.isEmpty() || SharedSplitPreview.valid(items)
    fun json(): String = JSONObject().put("transcript", transcript).put("title", title)
        .put("description", description).put("items", JSONArray(items)).put("revisionInstruction", revisionInstruction)
        .apply { if (dueDate != null) put("dueDate", dueDate) }.toString()
    companion object {
        fun from(text: String): VoiceDraft {
            val title = text.take(text.offsetByCodePoints(0, minOf(InboxLimits.length(text), InboxLimits.TITLE)))
                .replace('\n', ' ').replace('\r', ' ')
            return VoiceDraft(text, title, if (title == text) "" else text)
        }
        fun parse(json: String): VoiceDraft {
            val value = JSONObject(json)
            val rows = value.getJSONArray("items")
            return VoiceDraft(value.getString("transcript"), value.getString("title"), value.getString("description"),
                (0 until rows.length()).map(rows::getString), value.optString("revisionInstruction"),
                if (value.has("dueDate")) value.getString("dueDate") else null)
        }
    }
}

internal fun VoiceRecording.recoveryTexts(prefix: String = ""): List<RecoveryText> {
    if (state != "REVIEW" || review == null) return emptyList()
    val draft = VoiceDraft.parse(review)
    var remaining = listOf(draft.title, draft.description, draft.items.joinToString("\n"), draft.transcript, draft.revisionInstruction)
        .filter(String::isNotBlank).distinct().joinToString("\n\n")
    val result = mutableListOf<RecoveryText>()
    while (remaining.isNotEmpty()) {
        val end = remaining.offsetByCodePoints(0, minOf(InboxLimits.length(remaining), InboxLimits.DESCRIPTION))
        result += RecoveryText("${prefix}voice-draft:$id:${result.size}", "", remaining.substring(0, end), createdAt)
        remaining = remaining.substring(end)
    }
    return result
}
