package com.suhel.llamabro.demo.designsystem.layout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import com.suhel.llamabro.demo.designsystem.components.PrimaryButton
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * The bottom of a chat screen, as a [FloatingFrame]'s bottom (which keeps it clear of the navigation bar and the
 * keyboard): the parts stacked a [DemoSpacing.block] apart on the gutter, [DemoSpacing.block] above and below. The
 * message bar and what sits above it (a limit, an edit line) are in it, so they share the gutter with the messages and
 * never stick out past them.
 */
@Composable
fun BottomBar(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier
                .widthIn(max = ContentMaxWidth)
                .fillMaxWidth()
                .gutterContainer()
                .padding(horizontal = DemoSpacing.gutter, vertical = DemoSpacing.block),
        ) {
            Column(Modifier.fillMaxWidth().gutterEdge(), Arrangement.spacedBy(DemoSpacing.block), content = content)
        }
    }
}

/**
 * The bottom bar of a page whose one primary action is always the next step ("Add a document", "Rebuild the index"):
 * the [label]ed [PrimaryButton] across the bar. When something stands in the way, [blockedBy] says what ("You can add
 * documents once BGE Small is here."): the button is off and the words sit centred above it in the muted ink, so a
 * disabled button is never a mystery. The bar's height changes with the reason, which belongs to the state and not to
 * a gesture. Disabled, the button is the flat hairline pill with muted text, 4.6:1 in light and 5.4:1 in dark.
 */
@Composable
fun PageActionBar(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    blockedBy: String? = null,
    /** False where what it needs is plain from the page: an empty field, nothing changed. */
    enabled: Boolean = true,
    /** The button's own test tag. */
    tag: String = "",
) {
    BottomBar(modifier) {
        if (blockedBy != null) {
            Text(
                blockedBy,
                Modifier.fillMaxWidth(),
                color = LocalDemoColors.current.muted,
                style = DemoType.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
        PrimaryButton(label, onClick, Modifier.fillMaxWidth().testTag(tag), enabled = enabled && blockedBy == null)
    }
}
