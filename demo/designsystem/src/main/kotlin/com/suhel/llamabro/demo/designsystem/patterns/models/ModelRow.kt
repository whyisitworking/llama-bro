package com.suhel.llamabro.demo.designsystem.patterns.models

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.VerticalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.IconActionStyle
import com.suhel.llamabro.demo.designsystem.components.RadioMark
import com.suhel.llamabro.demo.designsystem.components.onFirstLine
import com.suhel.llamabro.demo.designsystem.components.rowAlignment
import com.suhel.llamabro.demo.designsystem.effects.FadeThrough
import com.suhel.llamabro.demo.designsystem.effects.foldExit
import com.suhel.llamabro.demo.designsystem.effects.rememberLast
import com.suhel.llamabro.demo.designsystem.effects.rowSizeSpec
import com.suhel.llamabro.demo.designsystem.effects.unfoldEnter
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import com.suhel.llamabro.demo.designsystem.layout.scaledWithText
import kotlin.math.min

/**
 * One model, wherever a list shows one (models-page design §3, the "ultra subtle" design, D123, D251): two lines,
 * the fit symbol on the right of the first.
 *
 * 1. The [name] (Regular, in the ink whatever the model can do: its fit symbol says it can't chat; never the first
 *    thing cut), with the fit symbol centred on its first line.
 * 2. One muted line, its facts as small icons with their numbers, in one fixed order and an even gap apart, with no
 *    dots between them (D254): the [size] (the whole download's), a Hugging Face result's [downloads], a phone when a
 *    size of it is [onPhone], the [capabilities] as soft light icons, the [state] word ("Default"), and last the
 *    [maker], which is what shortens when the line is long. A screen reader hears the line as words.
 * 3. The [download] footer, a compact [DownloadPanel], in every download stage, so a row keeps one height while its
 *    download changes. When the download lands or goes, the footer fades and folds away together, and when one
 *    starts it unfolds, then fades in, on [rowSizeSpec], the spec the list moves the row's neighbours with.
 *
 * It is a row of a list ([com.suhel.llamabro.demo.designsystem.components.GroupedList], or a
 * [com.suhel.llamabro.demo.designsystem.components.GroupRow] in a lazy one). With [selected] it chooses the model
 * rather than opening it: a [RadioMark] before its words, and a radio button to a screen reader; its list's dividers
 * then start at [com.suhel.llamabro.demo.designsystem.components.DividerInset.Choice].
 *
 * [onLongClick] is the row's second action (the chat's switcher: "Use for new chats"). [onInfo] adds an info action
 * beside the fit symbol, its own 48 dp tap over the lines, "About [name]" to a screen reader (the switcher opens the
 * model's card with it): the row keeps the page's height and the fit column's right edge.
 *
 * At normal size a row is one height with or without a state and before or after its fit is known. At large font
 * ([isLargeText]) the fit moves under the name, so the name keeps the row's width; the maker and size may take two
 * lines rather than cut the size, and the icons and marks take a line under them, whose height eases as it comes and
 * goes.
 */
@Composable
@Suppress("LongParameterList") // the row's typed slots, one parameter each (models-page design §3)
fun ModelRow(
    name: String,
    fit: FitLevel?,
    fitDescription: String,
    maker: String?,
    size: String?,
    state: String?,
    capabilities: List<Pair<ImageVector, String>>,
    downloads: String?,
    modifier: Modifier = Modifier,
    onPhone: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onInfo: (() -> Unit)? = null,
    download: (@Composable () -> Unit)? = null,
    selected: Boolean? = null,
) {
    val large = isLargeText()
    val still = animationsDisabled()
    // the row's sides are its text inset less RowBleed, so the download footer's 48 dp targets fit inside it while
    // their marks meet the text's edges (F130); the lines take the bleed back
    val side = RowInset - RowBleed
    val action =
        when {
            onClick == null && onLongClick == null -> {
                Modifier
            }

            selected == null -> {
                Modifier.combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick)
            }

            else -> {
                Modifier
                    .combinedClickable(
                        role = Role.RadioButton,
                        onClick = onClick ?: {},
                        onLongClick = onLongClick,
                    ).semantics { this.selected = selected }
            }
        }
    Row(
        // the room above and below is the lines' own, so the info action's 48 dp, centred on line 1, stays inside
        // the lines' layout as F130 needs, reaching into that room
        modifier.fillMaxWidth().then(action).padding(horizontal = side),
        // at large font the lines are always more than two: the mark stays by the name
        verticalAlignment = rowAlignment(large),
    ) {
        if (selected != null) {
            val edges = Modifier.padding(start = RowBleed, end = DemoSpacing.item - RowBleed)
            RadioMark(selected, edges.onFirstLine(large))
        }
        val lines: @Composable () -> Unit = {
            RowLines(
                RowContent(name, fit, fitDescription, maker, size, state, capabilities, downloads, onPhone),
                large,
                still,
                download,
                info = onInfo != null,
                Modifier.fillMaxWidth().padding(vertical = RowInset),
            )
        }
        Box(Modifier.weight(1f)) {
            if (onInfo == null) {
                lines()
            } else {
                InfoOverLines(lines) {
                    IconAction(DemoIcons.Info, "About $name", onInfo, style = IconActionStyle.Quiet)
                }
            }
        }
    }
}

/** The row's words and marks, as [ModelRow] takes them. */
private class RowContent(
    val name: String,
    val fit: FitLevel?,
    val fitDescription: String,
    val maker: String?,
    val size: String?,
    val state: String?,
    val capabilities: List<Pair<ImageVector, String>>,
    val downloads: String?,
    val onPhone: Boolean,
)

private const val ON_PHONE = "On phone"

/** The row's inner inset, every row's: its text starts where its list's dividers do. */
private val RowInset = DemoSpacing.item

/** Where the info action's glyph sits, from [InfoSpot]: before the fit symbol, centred on the lines. */
private val InfoCentreX = VerticalAlignmentLine(::min)
private val InfoCentreY = HorizontalAlignmentLine(::min)

/**
 * The info action's place, beside the fit symbol: an empty box that marks its centre, so the
 * action's 48 dp target is drawn over the row there ([InfoOverLines]) and the row keeps its lines' height and width.
 */
@Composable
private fun InfoSpot() {
    Box(
        Modifier.size(scaledWithText(DemoSize.fitSymbol, DemoSize.fitSymbolMax)).layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val centre = mapOf(InfoCentreX to placeable.width / 2, InfoCentreY to placeable.height / 2)
            layout(placeable.width, placeable.height, centre) { placeable.place(0, 0) }
        },
    )
}

/**
 * The row's [lines] with the info [action] over them, centred on the [InfoSpot]: the target reaches over the lines
 * above and below rather than adding a column or a taller line, and it stays inside this layout, the card's content,
 * so a screen reader gets its whole 48 dp (F130).
 */
@Composable
private fun InfoOverLines(lines: @Composable () -> Unit, action: @Composable () -> Unit) {
    Layout(contents = listOf(lines, action)) { (linesMeasurables, actionMeasurables), constraints ->
        val placed = linesMeasurables.single().measure(constraints)
        val target = actionMeasurables.single().measure(Constraints())
        val x = placed[InfoCentreX]
        val y = placed[InfoCentreY]
        layout(placed.width, placed.height) {
            placed.place(0, 0)
            if (x != AlignmentLine.Unspecified && y != AlignmentLine.Unspecified) {
                target.place(
                    (x - target.width / 2).coerceIn(0, (placed.width - target.width).coerceAtLeast(0)),
                    (y - target.height / 2).coerceIn(0, (placed.height - target.height).coerceAtLeast(0)),
                )
            }
        }
    }
}

/** The row's lines and its download footer: everything but the card and the info action. */
@Composable
private fun RowLines(
    content: RowContent,
    large: Boolean,
    still: Boolean,
    download: (@Composable () -> Unit)?,
    info: Boolean,
    modifier: Modifier,
) {
    Column(modifier) {
        val inset = Modifier.padding(horizontal = RowBleed).fillMaxWidth()
        if (large) {
            Column(inset, verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline)) {
                Name(content.name)
                RightSlot(content, info)
                // the facts and marks take a line of their own; a mark arriving or leaving eases its height
                Row(
                    Modifier.animateContentSize(if (still) snap() else rowSizeSpec()),
                    horizontalArrangement = FactArrangement,
                    verticalAlignment = Alignment.CenterVertically,
                ) { Facts(content) }
                content.maker?.let {
                    // at large font a long maker wraps rather than cuts
                    Text(
                        it,
                        color = LocalDemoColors.current.muted,
                        style = DemoType.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            // the lines are at least a target tall, so the info action's 48 dp sits whole over the row (F130)
            Column(
                inset.heightIn(min = DemoSize.target),
                verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline),
            ) {
                // the fit symbol on the name's first line, wherever the name wraps (D251)
                Row(horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block)) {
                    Box(Modifier.weight(1f)) { Name(content.name) }
                    Box(Modifier.height(titleLine()), contentAlignment = Alignment.Center) { RightSlot(content, info) }
                }
                Row(
                    Modifier.heightIn(min = scaledWithText(DemoSize.capabilityIcon, DemoSize.capabilityIconMax)),
                    horizontalArrangement = FactArrangement,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Facts(content)
                    content.maker?.let { maker ->
                        Text(
                            maker,
                            Modifier.weight(1f, fill = false),
                            color = LocalDemoColors.current.muted,
                            style = DemoType.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        CompositionLocalProvider(LocalEdgeBleed provides RowBleed) { DownloadFooter(download, still) }
    }
}

/** The height of the name's first line, which the fit symbol is centred on. */
@Composable
private fun titleLine(): Dp = with(LocalDensity.current) { DemoType.title.lineHeight.toDp() }

/** Between line 2's items, every one alike: a fact, a capability icon, the state word, the maker (D254). */
private val FactSpacing = DemoSpacing.block

/**
 * Line 2's arrangement: [FactSpacing] between the items that are there, and none for one that draws nothing (a fact
 * fading in or out, held empty), so every gap on the line is the same whatever the row has (D254).
 */
private val FactArrangement =
    object : Arrangement.Horizontal {
        override val spacing = FactSpacing

        override fun Density.arrange(
            totalSize: Int,
            sizes: IntArray,
            layoutDirection: LayoutDirection,
            outPositions: IntArray,
        ) {
            val gap = FactSpacing.roundToPx()
            var x = 0
            sizes.forEachIndexed { i, size ->
                outPositions[i] = if (layoutDirection == LayoutDirection.Ltr) x else totalSize - x - size
                if (size > 0) x += size + gap
            }
        }
    }

/**
 * Line 2's facts before the maker, in their fixed order, each heard as words ("1.2M downloads", "On phone"); a fact
 * or the state word that changes fades through.
 */
@Composable
private fun Facts(content: RowContent) {
    content.size?.let { IconFact(DemoIcons.Storage, it, it) }
    FadeThrough(content.downloads) { shown -> shown?.let { IconFact(DemoIcons.Download, it, "$it downloads") } }
    if (content.onPhone) FactIcon(DemoIcons.OnPhone, ON_PHONE)
    if (content.capabilities.isNotEmpty()) {
        val spoken = content.capabilities.joinToString(", ") { it.second }
        Row(
            Modifier.clearAndSetSemantics { contentDescription = spoken },
            horizontalArrangement = FactArrangement,
            verticalAlignment = Alignment.CenterVertically,
        ) { HintIcons(content.capabilities) }
    }
    FadeThrough(content.state) { shown -> shown?.let { SoftItem(it) } }
}

/** A fact as a small soft icon and its number ("6.6 GB"), heard as [spoken]. */
@Composable
private fun IconFact(icon: ImageVector, text: String, spoken: String) {
    Row(
        Modifier.clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DemoSize.factGap),
    ) {
        FactIcon(icon, null)
        Text(text, color = LocalDemoColors.current.muted, style = DemoType.bodySmall, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun FactIcon(icon: ImageVector, description: String?) {
    val size = scaledWithText(DemoSize.capabilityIcon, DemoSize.capabilityIconMax)
    Icon(icon, contentDescription = description, tint = LocalDemoColors.current.soft, modifier = Modifier.size(size))
}

/** The name: Regular, in the ink; two lines before it is ever cut. */
@Composable
private fun Name(name: String) {
    Text(
        name,
        color = LocalDemoColors.current.ink,
        style = DemoType.title,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The fit symbol, with the info action's place before it when the row has one. */
@Composable
private fun RightSlot(content: RowContent, info: Boolean) {
    if (info) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(DemoSpacing.item),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InfoSpot()
            FitBox(content.fit, content.fitDescription)
        }
    } else {
        FitBox(content.fit, content.fitDescription)
    }
}

/** How far a row's footer reaches past the text's edges: a small glyph's inset in its 48 dp target. */
private val RowBleed = (DemoSize.target - DemoSize.iconSmall) / 2

/**
 * The download footer under the lines, a [DemoSpacing.block] below them. Present from the first frame of a row in a
 * download state. It unfolds and then fades in when a download starts (its glyphs are never shown cut by the growing
 * row), and fades and folds away together when the download lands or goes, keeping its last panel while it leaves.
 */
@Composable
private fun DownloadFooter(download: (@Composable () -> Unit)?, still: Boolean) {
    val last = rememberLast(download)
    // the list motion's order (D120): the footer unfolds once what leaves has faded and its panel fades in from
    // halfway; leaving, the panel fades out before the fold starts, so its ✕ is never drawn half cut
    AnimatedVisibility(
        visible = download != null,
        enter = if (still) EnterTransition.None else unfoldEnter(),
        exit = if (still) ExitTransition.None else foldExit(),
    ) {
        Column {
            Spacer(Modifier.height(DemoSpacing.block))
            (download ?: last.value)?.invoke()
        }
    }
}

/** The fit symbol's box, its size held while the fit is unknown so the line doesn't change when it lands. */
@Composable
private fun FitBox(fit: FitLevel?, description: String, modifier: Modifier = Modifier) {
    Box(
        modifier.size(scaledWithText(DemoSize.fitSymbol, DemoSize.fitSymbolMax)),
        contentAlignment = Alignment.Center,
    ) {
        if (fit != null) FitSymbol(fit, description)
    }
}
