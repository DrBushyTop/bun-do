package fi.bundo

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule

/** The first tap on a listed task opens it in place, the next one opens its page. */
internal fun ComposeTestRule.openTask(title: String) {
    // A task saved a moment ago may still be on its way to the list.
    waitUntil(10_000) { runCatching { onNodeWithTag("queue").performScrollToNode(hasText(title)) }.isSuccess }
    onAllNodes(hasText(title) and hasAnyAncestor(hasTestTag("queue"))).onFirst().performScrollTo().performClick()
    waitForIdle()
    if (onAllNodesWithTag("task-detail-content").fetchSemanticsNodes().isEmpty())
        onNodeWithTag("queue-details").performScrollTo().performClick()
    waitUntil(5_000) { onAllNodesWithTag("task-detail-content").fetchSemanticsNodes().isNotEmpty() }
}
