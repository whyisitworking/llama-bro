package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * A row that is removed by swiping it to the start. The swipe only asks: [onRemove] is called and the row springs
 * back, so the screen can confirm first. Swiping is not the only way: a screen reader gets a "[label]" action. Not
 * [enabled], the row neither swipes nor offers the action, but stays the same node: a list's row whose model lands on
 * the phone keeps its composition, so its footer folds away and its pill fades in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeToRemove(
    label: String,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** The row's own corners, so the swipe's ground matches the card it uncovers (a model row's, D123). */
    shape: Shape = DemoShapes.card,
    content: @Composable () -> Unit,
) {
    val colors = LocalDemoColors.current
    // the state keeps the callback it was made with (Material saves it), and a list's row can outlive its first
    // entry (a suggestion that is got and lands is one composition): the swipe calls the latest [onRemove]
    val remove by rememberUpdatedState(onRemove)

    // The swipe only asks: `confirmValueChange` answers "no" so the row springs back while the screen confirms. The
    // callback is deprecated in favour of dynamic anchors, but the replacements tried (an effect on `currentValue`,
    // with `reset()`) left the row stuck after a second swipe on the phone; this one is the tested behaviour.
    @Suppress("DEPRECATION")
    val state =
        androidx.compose.material3.rememberSwipeToDismissBoxState(
            confirmValueChange = { target ->
                if (target == SwipeToDismissBoxValue.EndToStart) remove()
                false
            },
        )
    SwipeToDismissBox(
        state = state,
        modifier =
            modifier.semantics {
                if (enabled) {
                    customActions =
                        listOf(
                            CustomAccessibilityAction(label) {
                                onRemove()
                                true
                            },
                        )
                }
            },
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = enabled,
        gesturesEnabled = enabled,
        backgroundContent = {
            // only while the row is being pulled: at rest the label would sit in the tree, unseen, for a screen reader
            // to read
            if (state.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(shape)
                        .background(colors.canvas)
                        .padding(end = DemoSpacing.item),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    // a removal speaks in the danger colour, on a ground the contrast test holds it to 4.5:1 against
                    Text(label, color = colors.danger, style = DemoType.label)
                }
            }
        },
        content = { content() },
    )
}
