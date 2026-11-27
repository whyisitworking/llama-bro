package com.suhel.llamabro.demo.designsystem.patterns.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/** The drawn sidebar's shade in the layout picture: part of the drawing, not a token. */
private const val SIDEBAR_SHADE = 0.7f

/** The two app layouts of demo design §4.2. */
enum class LayoutKind { Sidebar, ChatList }

/** A layout choice in Settings › Appearance: a small drawing of the layout over its [title] and [subtitle]. */
@Composable
fun LayoutPreviewCard(
    kind: LayoutKind,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalDemoColors.current
    val shape = DemoShapes.card
    Column(
        modifier
            .softShadow(shape, colors)
            .clip(shape)
            .background(colors.surface)
            .border(DemoSize.selectedStroke, if (selected) colors.accent else colors.surface, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(DemoSpacing.item),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(DemoSize.LayoutDrawing.height)
                .clip(DemoShapes.chip)
                .background(colors.canvas),
        ) {
            when (kind) {
                LayoutKind.Sidebar -> {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .weight(0.34f)
                            .alpha(SIDEBAR_SHADE)
                            .background(colors.hairline),
                    )
                    Box(Modifier.fillMaxHeight().weight(0.66f), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(DemoSize.LayoutDrawing.dot).background(colors.accentSoft, CircleShape))
                    }
                }

                LayoutKind.ChatList -> {
                    Column(
                        Modifier.fillMaxSize().padding(DemoSpacing.block),
                        verticalArrangement =
                            Arrangement.spacedBy(
                                DemoSize.LayoutDrawing.lineGap,
                                Alignment.CenterVertically,
                            ),
                    ) {
                        repeat(4) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(
                                            DemoSize.LayoutDrawing.avatar,
                                        ).background(colors.accentSoft, CircleShape),
                                )
                                Box(
                                    Modifier
                                        .padding(start = DemoSpacing.block)
                                        .weight(1f)
                                        .height(DemoSize.LayoutDrawing.line)
                                        .background(colors.hairline, CircleShape),
                                )
                            }
                        }
                    }
                }
            }
        }
        Text(
            title,
            Modifier.padding(top = DemoSpacing.block),
            color = colors.ink,
            style = DemoType.title,
        )
        Text(subtitle, color = colors.muted, style = DemoType.bodyMedium)
    }
}
