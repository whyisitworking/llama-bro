package com.suhel.llamabro.demo.designsystem.effects.glass

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import com.suhel.llamabro.demo.designsystem.foundation.BarGlass
import com.suhel.llamabro.demo.designsystem.foundation.GlassStyle
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * A page that glass can be drawn over (D148): the layer the page is recorded into ([page], null before Android 12,
 * where nothing can blur), the colour it is drawn on, and where it sits on the screen, so a piece of glass anywhere
 * over it finds the part under itself. Made with [rememberBackdrop]; the page is the content of [backdropSource].
 */
@Stable
class Backdrop internal constructor(internal val page: GraphicsLayer?, val pageColor: Color) {
    internal var origin by mutableStateOf(Offset.Zero)
}

/**
 * Whether this phone draws a chip's or a panel's glass as a fill ([GlassStyle.bareVeil]) instead of a lens: before
 * Android 13, which has no runtime shaders.
 */
val GlassFillsInstead: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU

/** Whether this phone veils a bar's page without blurring it ([BarGlass.bareVeil]): before Android 12. */
val BarsVeilInstead: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S

/** A [Backdrop] for a page drawn on [pageColor]. */
@Composable
fun rememberBackdrop(pageColor: Color = LocalDemoColors.current.canvas): Backdrop {
    val page = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) rememberGraphicsLayer() else null
    return remember(page, pageColor) { Backdrop(page, pageColor) }
}

/**
 * Makes this content [backdrop]'s page: drawn as usual and recorded once per frame for the glass over it. Glass must
 * not be inside its own page: what it draws would draw itself.
 */
fun Modifier.backdropSource(backdrop: Backdrop): Modifier {
    val page = backdrop.page ?: return this
    // on the screen, as glass finds itself: glass in another window (a sheet's, D176) lines up with the page too
    return onGloballyPositioned { backdrop.origin = it.positionOnScreen() }
        .drawWithContent {
            page.record { this@drawWithContent.drawContent() }
            drawLayer(page)
        }
}

/**
 * The page under the floating layer the content is on (either of a [FloatingFrame]'s bars, its overlay, the Chat list
 * tabs), null off one: the glass there (a [TopBar]'s chips, the message bar, a floating field, a FAB) is drawn over it.
 */
internal val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/**
 * The whole window's page, for the bottom sheets' glass (D176), provided by [WindowGlass]. Only glass in a window of
 * its own (a sheet's) may read it: everything in the app's window is inside this page, so glass there drawing it would
 * draw itself. Internal, so the app can't. Null leaves the sheets plain.
 */
internal val LocalWindowBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/**
 * The app's window as the page under its bottom sheets' glass (D176): [content] fills the window and is recorded once a
 * frame, for the sheets, which open in windows of their own, to draw it as any glass does. Put it at the app's root,
 * around everything a sheet can open over.
 */
@Composable
fun WindowGlass(content: @Composable BoxScope.() -> Unit) {
    val window = rememberBackdrop()
    CompositionLocalProvider(LocalWindowBackdrop provides window) {
        Box(Modifier.fillMaxSize().backdropSource(window), content = content)
    }
}
