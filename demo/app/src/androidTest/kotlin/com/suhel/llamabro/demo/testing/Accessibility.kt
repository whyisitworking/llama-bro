package com.suhel.llamabro.demo.testing

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityViewCheckResult
import com.google.android.apps.common.testing.accessibility.framework.checks.SpeakableTextPresentCheck
import com.google.android.apps.common.testing.accessibility.framework.checks.TouchTargetSizeCheck
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityValidator
import com.google.android.apps.common.testing.accessibility.framework.uielement.ViewHierarchyElement
import org.hamcrest.Description
import org.hamcrest.TypeSafeMatcher

/**
 * Every screen test turns Compose's own accessibility checks on (Accessibility Test Framework: touch target size,
 * contrast, content descriptions): a violation fails the test at its next interaction.
 *
 * One kind of result is set aside: a size or label result for a row a scrolling list shows only part of. Compose
 * reports a node's bounds already clipped, so a row that shows only a sliver reads as a tiny target with its label
 * out of sight; the same row, scrolled in, is checked whole. Two things cut a row:
 * - the scroller's own edge. ATF's own `isAgainstScrollableEdge` misses it, as the row's clipped bounds stop short of
 *   the edge its group reaches;
 * - a bar floating over the list (the Chat list layout's tab bar): Compose leaves out what another node covers, so a
 *   row slid under the bar is reported as the sliver beside it, its edge on the bar's edge (F193).
 */
@OptIn(ExperimentalTestApi::class)
fun ComposeTestRule.withAccessibilityChecks() =
    apply {
        enableAccessibilityChecks(
            AccessibilityValidator().setRunChecksFromRootView(true).setSuppressingResultMatcher(CutByAScrollingEdge),
        )
    }

private object CutByAScrollingEdge : TypeSafeMatcher<AccessibilityViewCheckResult>() {
    private val sizeChecks = setOf(TouchTargetSizeCheck::class.java, SpeakableTextPresentCheck::class.java)

    override fun matchesSafely(result: AccessibilityViewCheckResult): Boolean {
        val element = result.element ?: return false
        if (result.accessibilityHierarchyCheck !in sizeChecks) return false
        val reaching: List<ViewHierarchyElement> =
            generateSequence<ViewHierarchyElement>(
                element,
            ) { it.parentView }.toList()
        val scroller: ViewHierarchyElement = reaching.drop(1).firstOrNull { it.isScrollable == true } ?: return false
        return cutByTheScroller(reaching, scroller) || cutByAFloatingBar(element, reaching, scroller)
    }

    /** The node, or the group it sits in, reaches the nearest scroller's top or bottom edge: the scroller has cut it. */
    private fun cutByTheScroller(reaching: List<ViewHierarchyElement>, scroller: ViewHierarchyElement): Boolean {
        val edge = scroller.boundsInScreen
        return reaching.takeWhile { it !== scroller }.any {
            val bounds = it.boundsInScreen
            bounds.top <= edge.top || bounds.bottom >= edge.bottom
        }
    }

    /**
     * A node outside the scroller lies on [element]'s top or bottom edge, across its width: a bar over the list, under
     * which the rest of the row is.
     */
    private fun cutByAFloatingBar(
        element: ViewHierarchyElement,
        reaching: List<ViewHierarchyElement>,
        scroller: ViewHierarchyElement,
    ): Boolean {
        val cut = element.boundsInScreen
        val outside = reaching.takeLastWhile { it !== scroller }.toSet() // the scroller's ancestors hold it
        return descendants(reaching.last()).any { other ->
            if (other in outside || generateSequence(other) { it.parentView }.any { it === scroller }) return@any false
            val bar = other.boundsInScreen
            (bar.bottom == cut.top || bar.top == cut.bottom) && bar.left <= cut.left && bar.right >= cut.right
        }
    }

    private fun descendants(root: ViewHierarchyElement): Sequence<ViewHierarchyElement> =
        sequence {
            yield(root)
            for (i in 0 until root.childViewCount) yieldAll(descendants(root.getChildView(i)))
        }

    override fun describeTo(description: Description) {
        description.appendText("a size or label result for a node cut by a scrolling container's edge or a bar over it")
    }
}
