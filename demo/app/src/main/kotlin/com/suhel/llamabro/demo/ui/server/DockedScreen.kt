package com.suhel.llamabro.demo.ui.server

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.BottomBar
import com.suhel.llamabro.demo.designsystem.layout.Inline
import com.suhel.llamabro.demo.designsystem.layout.Screen
import com.suhel.llamabro.demo.designsystem.layout.Stack
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.ui.Screens

/** The window's brightness while docked: low enough for a bedside table, still readable across a desk. */
internal const val DOCKED_BRIGHTNESS = 0.1f

/**
 * The docked view, stateful: the Server page's state through its view model (docs/design/server.md §3). Back, or the
 * end of serving, returns to the Server page.
 */
@Composable
fun DockedScreen(screens: Screens, onBack: () -> Unit) {
    val vm = viewModel(key = "server") { screens.serverViewModel() }
    val docked by vm.docked.collectAsStateWithLifecycle()
    docked?.let { DockedHost(it, onBack) }
    PairingQuestion(vm)
}

/**
 * The docked view with its window: the screen kept on and dim while it is shown, restored when it leaves, and a way
 * back once serving has ended ([docked] is [Docked.Ended]).
 */
@Composable
internal fun DockedHost(docked: Docked, onBack: () -> Unit) {
    DockedWindow()
    val back by rememberUpdatedState(onBack)
    LaunchedEffect(docked is Docked.Ended) { if (docked is Docked.Ended) back() }
    DockedContent(docked as? Docked.Showing, onBack)
}

/** Keeps the screen on and sets [DOCKED_BRIGHTNESS] while composed; the window's own values come back after. */
@Composable
private fun DockedWindow() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val params = window.attributes
        val brightness = params.screenBrightness
        val wasOn = params.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = DOCKED_BRIGHTNESS }
        onDispose {
            if (!wasOn) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.attributes = window.attributes.apply { screenBrightness = brightness }
        }
    }
}

/**
 * The docked view, stateless: the speed to read from across a room, then the address, the requests and how much the
 * phone throttles, in the middle of the screen, over the last request at its bottom. The speed leads because
 * it is the figure a person checks; the others are states. The figures scroll where they don't fit over the foot.
 */
@Composable
fun DockedContent(docked: Docked.Showing?, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Screen(
        topBar = {
            TopBar(stringResource(R.string.server_docked), onBack)
        },
        modifier = modifier.testTag("docked_page"),
        centred = true,
        bottomBar = { if (docked != null) BottomBar { Foot(docked) } },
    ) {
        if (docked == null) return@Screen
        // the layout follows the window, not this body: a scrolling body is measured without a height limit
        val size = LocalWindowInfo.current.containerSize
        val density = LocalDensity.current
        val wide =
            with(density) { dockedLayoutFor(size.width.toDp(), size.height.toDp()) } == DockedLayout.Wide
        if (wide) {
            Inline(
                DemoSpacing.item,
                Modifier.fillMaxWidth().testTag("docked_wide"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Speed(docked, Modifier.weight(1f))
                States(docked, Modifier.weight(1f))
            }
        } else {
            Stack(DemoSpacing.section, Modifier.fillMaxWidth().testTag("docked_tall")) {
                Speed(docked, Modifier.fillMaxWidth())
                States(docked, Modifier.fillMaxWidth())
            }
        }
    }
}

/** The newest request, once there is one. */
@Composable
private fun Foot(docked: Docked.Showing) {
    val colors = LocalDemoColors.current
    Stack(DemoSpacing.inline, Modifier.fillMaxWidth(), Alignment.CenterHorizontally) {
        docked.last?.let { last ->
            Text(
                last,
                color = colors.muted,
                style = DemoType.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("docked_last"),
            )
        }
    }
}

/** How the docked numbers are laid out: stacked in a window taller than wide, side by side in one wider than tall. */
internal enum class DockedLayout { Tall, Wide }

/** A phone docked sideways is wider than tall; three stacked numbers would push the last request off its screen. */
internal fun dockedLayoutFor(width: Dp, height: Dp): DockedLayout =
    if (width > height) DockedLayout.Wide else DockedLayout.Tall

/** The last request's speed, or in words that there is none yet; before any request, only that there has been none. */
@Composable
private fun Speed(docked: Docked.Showing, modifier: Modifier) {
    val label = stringResource(if (docked.asked) R.string.server_tokens_per_second else R.string.server_status)
    Figure(label, modifier.testTag("docked_speed")) { color ->
        val speed = docked.speed
        if (speed == null) {
            Value(stringResource(if (docked.asked) R.string.server_no_speed else R.string.server_no_requests), color)
        } else {
            // a figure never breaks or loses a digit: one too wide for its place (a large font) is drawn smaller
            Text(
                speed,
                color = color,
                style = DemoType.glanceLarge,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                autoSize =
                    TextAutoSize.StepBased(
                        minFontSize = DemoType.screenTitle.fontSize,
                        maxFontSize = DemoType.glanceLarge.fontSize,
                    ),
            )
        }
    }
}

/**
 * Where the server answers, read across a room as the status under it is (D248), then the requests being answered
 * and, when the phone says, how much it throttles; those two are stacked at large text.
 */
@Composable
private fun States(docked: Docked.Showing, modifier: Modifier) {
    val figures: @Composable (Modifier) -> Unit = { each ->
        Figure(stringResource(R.string.server_active_requests), each.testTag("docked_requests")) { color ->
            Value(docked.busy.resolve(), color)
        }
        docked.heat?.let { heat ->
            Figure(stringResource(R.string.common_throttling), each.testTag("docked_throttling")) { color ->
                Value(heat.resolve(), color)
            }
        }
    }
    Stack(DemoSpacing.item, modifier) {
        docked.url?.let { url ->
            Figure(
                stringResource(R.string.server_address),
                Modifier.fillMaxWidth().testTag("docked_address"),
            ) { color ->
                Value(url, color)
            }
        }
        if (isLargeText()) {
            Stack(DemoSpacing.item, Modifier.fillMaxWidth()) { figures(Modifier.fillMaxWidth()) }
        } else {
            Inline(DemoSpacing.item, Modifier.fillMaxWidth()) { figures(Modifier.weight(1f)) }
        }
    }
}

/** What a value counts ([label]) over the [value], read as one by a screen reader. */
@Composable
private fun Figure(label: String, modifier: Modifier, value: @Composable (Color) -> Unit) {
    val colors = LocalDemoColors.current
    Stack(DemoSpacing.inline, modifier.semantics(mergeDescendants = true) {}, Alignment.CenterHorizontally) {
        Text(label, color = colors.muted, style = DemoType.bodyMedium, textAlign = TextAlign.Center)
        value(colors.ink)
    }
}

@Composable
private fun Value(text: String, color: Color) {
    Text(text, color = color, style = DemoType.screenTitle, textAlign = TextAlign.Center)
}
