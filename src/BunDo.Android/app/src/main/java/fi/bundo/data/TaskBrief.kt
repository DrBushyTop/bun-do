package fi.bundo.data

/**
 * What a reminder needs besides the title: why the task matters, the next concrete step and its links.
 *
 * The brief lives inside the ordinary description, so every client and the server keep working unchanged:
 * free text is the reason, the last line starting with an arrow is the next step, and lines holding only
 * an address are links.
 */
data class TaskBrief(val why: String = "", val next: String = "", val links: String = "") {
    fun compose(): String {
        val step = next.trim().replace(Regex("\\s*\\R\\s*"), " ")
        val addresses = links.lines().map { address(it.trim()) }.filter(String::isNotEmpty).distinct().joinToString("\n")
        return listOf(why.trim(), if (step.isEmpty()) "" else "$ARROW $step", addresses)
            .filter(String::isNotEmpty).joinToString("\n\n")
    }

    companion object {
        const val ARROW = "→"
        private val url = Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE)
        private val bareHost = Regex("(?:[\\w-]+\\.)+[a-z]{2,}/\\S*|www\\.(?:[\\w-]+\\.)+[a-z]{2,}", RegexOption.IGNORE_CASE)
        private val brackets = mapOf(')' to '(', ']' to '[', '}' to '{')

        fun parse(description: String): TaskBrief {
            val lines = description.lines()
            val step = lines.indexOfLast { it.trimStart().startsWith(ARROW) && it.trim().length > ARROW.length }
            val links = lines.filter(::isAddress)
            val why = lines.filterIndexed { index, line -> index != step && !isAddress(line) }.joinToString("\n")
                .replace(Regex("\\n[ \\t]*\\n(?:[ \\t]*\\n)+"), "\n\n").trim()
            return TaskBrief(why, lines.getOrNull(step)?.trim()?.removePrefix(ARROW)?.trim().orEmpty(),
                links.joinToString("\n") { it.trim() })
        }

        /** Every address in the text, including those written inside a sentence. */
        fun linksIn(description: String): List<TaskLink> = addresses(description).map(::TaskLink)

        internal fun addresses(text: String): List<String> = url.findAll(text)
            .map { withoutPunctuation(it.value) }
            .filter { it.substringAfter("://").isNotEmpty() }.distinct().toList()

        internal fun withoutLinks(text: String) = addresses(text).sortedByDescending(String::length).fold(text) { rest, link -> rest.replace(link, " ") }
            .replace(Regex("\\(\\s*\\)|\\[\\s*\\]|<\\s*>"), " ")
            .replace(Regex("\\s+"), " ").trim()

        /** The sentence around an address owns its closing marks, but a bracket opened inside the address belongs to it. */
        private fun withoutPunctuation(address: String): String {
            var end = address.length
            while (end > 0) {
                val last = address[end - 1]
                val opening = brackets[last]
                val part = address.substring(0, end)
                if (last !in ".,;:!?'" && (opening == null || part.count { it == last } <= part.count { it == opening })) break
                end--
            }
            return address.substring(0, end)
        }

        private fun isAddress(line: String) = line.trim().let { it.isNotEmpty() && url.matches(it) }
        private fun address(line: String) = if (bareHost.matches(line)) "https://$line" else line
    }
}

/** A linked ticket, pull request or page, named the way people say it. */
data class TaskLink(val url: String) {
    enum class Kind { TICKET, CHANGE, PAGE }

    val host: String = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        .substringAfterLast('@').lowercase().removePrefix("www.")
    private val path = url.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBefore('#')

    val kind: Kind
    val label: String

    init {
        val azure = host == "dev.azure.com" || host.endsWith(".visualstudio.com")
        fun find(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE).find(path)?.groupValues
        val item = if (azure) find("_workitems/edit/(\\d+)") else null
        val azureChange = if (azure) find("pullrequest/(\\d+)") else null
        val gitHub = if (host == "github.com") find("^[^/]+/([^/]+)/(pull|issues)/(\\d+)") else null
        val issue = when {
            host == "linear.app" -> find("/issue/([a-z][a-z0-9]*-\\d+)")
            host.endsWith(".atlassian.net") -> find("browse/([a-z][a-z0-9]*-\\d+)")
            else -> null
        }
        kind = when {
            azureChange != null || gitHub?.get(2)?.lowercase() == "pull" -> Kind.CHANGE
            item != null || gitHub != null || issue != null -> Kind.TICKET
            else -> Kind.PAGE
        }
        label = when {
            item != null -> "AB#${item[1]}"
            azureChange != null -> "PR ${azureChange[1]}"
            gitHub != null -> "${gitHub[1]} #${gitHub[3]}"
            issue != null -> issue[1].uppercase()
            else -> host
        }
    }
}
