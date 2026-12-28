package fi.bundo

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule

/** The first tap on a listed task opens it in place, the next one opens its page. */
internal fun ComposeTestRule.openTask(title: String) {
    onNodeWithTag("queue").performScrollToNode(hasText(title))
    onAllNodes(hasText(title) and hasAnyAncestor(hasTestTag("queue"))).onFirst().performScrollTo().performClick()
    waitForIdle()
    if (onAllNodesWithTag("task-detail-content").fetchSemanticsNodes().isEmpty())
        onNodeWithTag("queue-details").performScrollTo().performClick()
    waitUntil(5_000) { onAllNodesWithTag("task-detail-content").fetchSemanticsNodes().isNotEmpty() }
}
