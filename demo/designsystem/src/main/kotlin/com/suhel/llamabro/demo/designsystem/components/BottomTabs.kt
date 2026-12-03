package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.suhel.llamabro.demo.designsystem.effects.glass.Backdrop
import com.suhel.llamabro.demo.designsystem.effects.glass.Edge
import com.suhel.llamabro.demo.designsystem.effects.glass.FloatingLayer
import com.suhel.llamabro.demo.designsystem.effects.glass.glass
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.layout.vertical

/** One of the chat list layout's bottom tabs. */
@Immutable
data class BottomTab(
    val label: String,
    val icon: ImageVector,
    /** A dot on the icon, and these words to a screen reader: something under the tab is running (D247). */
    val mark: String? = null,
)

/**
 * The chat list layout's bottom tabs (Chats, Models, Library, Server, Settings), floating over the page's bottom
 * (D148): a pill of glass on the gutter, above the navigation bar, over the page that is [backdrop] (the screens under
 * it, blurred under the tabs' layer and bent through the pill); the selected one's icon sits in a soft accent pill.
 */
@Composable
fun BottomTabs(
    tabs: List<BottomTab>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
) {
    val colors = LocalDemoColors.current
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        FloatingLayer(Edge.Bottom, colors.surface, backdrop, overKeyboard = false) {
            Row(
                Modifier
                    .widthIn(max = DemoSize.contentMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = DemoSpacing.gutter, vertical = DemoSpacing.block)
                    .glass(backdrop, LocalGlass.current.panel)
                    .clip(CircleShape)
                    .height(DemoSize.navBar)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { index, tab -> Tab(tab, index == selected) { onSelect(index) } }
            }
        }
    }
}

@Composable
private fun RowScope.Tab(tab: BottomTab, on: Boolean, onSelect: () -> Unit) {
    val colors = LocalDemoColors.current
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .selectable(selected = on, role = Role.Tab, onClick = onSelect)
            .then(if (tab.mark != null) Modifier.semantics { stateDescription = tab.mark } else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(width = DemoSize.navIndicatorWidth, height = DemoSize.navIndicatorHeight)
                .then(if (on) Modifier.background(colors.accentSoft, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                tab.icon,
                contentDescription = null,
                tint = if (on) colors.accent else colors.muted,
                modifier = Modifier.size(DemoSize.icon),
            )
            if (tab.mark != null) {
                // on the glyph's top-end corner, as an icon button's (IconAction)
                Box(Modifier.size(DemoSize.icon), contentAlignment = Alignment.TopEnd) {
                    Box(Modifier.size(DemoSize.dot).background(colors.accent, CircleShape))
                }
            }
        }
        Text(
            tab.label,
            Modifier.padding(top = DemoSpacing.inline),
            color = if (on) colors.ink else colors.muted,
            style = if (on) DemoType.labelSmall else DemoType.bodySmall,
        )
    }
}
