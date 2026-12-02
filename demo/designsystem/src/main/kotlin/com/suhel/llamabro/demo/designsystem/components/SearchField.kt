package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalBackdrop
import com.suhel.llamabro.demo.designsystem.effects.glass.glass
import com.suhel.llamabro.demo.designsystem.effects.rememberLoop
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled

/**
 * A single-line field on the surface with the soft shadow and no edge (D122): a 56 dp pill (Material's search bar)
 * with the magnifier, 24 dp, at its start, 16 dp from the edge and 16 dp from the text ("Search any model", "Search
 * chats"). While [loading], a band sweeps along the field's own bottom edge, drawn inside the field so nothing around
 * it moves; it is muted, as the accent is kept for the primary action and a download's bar. With animations off the
 * band holds still in the middle. [trailing] is the field's own action at its end, after the clear ✕ (a search's
 * filters, an [IconAction]); it stays whether or not there is text, so typing moves nothing.
 * [onClear] is what the ✕ does, emptying the field unless said.
 * A secret is a [SecretField].
 */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
    loading: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClear: () -> Unit = { onValueChange("") },
) {
    FieldPill(
        value,
        onValueChange,
        placeholder,
        modifier,
        icon = DemoIcons.Search,
        secret = false,
        loading = loading,
        onAction = onSearch,
        onClear = onClear,
        trailing = trailing,
    )
}

/**
 * A field for a secret (a token): masked, never suggested or corrected, ending with Done ([onDone]), the key icon at
 * its start, and no clear ✕, so nothing of it is shown or offered back (D185). Otherwise a [SearchField]'s pill.
 */
@Composable
fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onDone: (() -> Unit)? = null,
) {
    FieldPill(
        value,
        onValueChange,
        placeholder,
        modifier,
        icon = DemoIcons.Key,
        secret = true,
        loading = false,
        onAction = onDone,
        onClear = null,
        trailing = null,
    )
}

/**
 * The pill [SearchField] and [SecretField] share: [onAction] is the keyboard's Search, or Done for a [secret], and
 * [onClear] the ✕'s, null for none.
 */
@Composable
private fun FieldPill(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier,
    icon: ImageVector,
    secret: Boolean,
    loading: Boolean,
    onAction: (() -> Unit)?,
    onClear: (() -> Unit)?,
    trailing: (@Composable () -> Unit)?,
) {
    val colors = LocalDemoColors.current
    val loadingWords = stringResource(R.string.ds_loading)
    val shape = CircleShape
    val sweep = if (loading && !animationsDisabled()) rememberLoop(DemoMotion.SWEEP_MILLIS) else null
    // floating over a page (Models, Chats, the drawer), a pill of glass (D148); elsewhere a raised surface
    val backdrop = LocalBackdrop.current
    Row(
        modifier
            .then(
                if (backdrop != null) {
                    Modifier.glass(backdrop, LocalGlass.current.panel).clip(shape)
                } else {
                    Modifier.softShadow(shape, colors).clip(shape).background(colors.surface)
                },
            ).then(
                if (loading) {
                    Modifier
                        .semantics { stateDescription = loadingWords }
                        .drawWithContent {
                            drawContent()
                            val line = DemoSize.trackThin.toPx()
                            val band = size.width * DemoMotion.SWEEP_WIDTH_FRACTION
                            val start =
                                sweep?.let { -band + it.value * (size.width + band) } ?: ((size.width - band) / 2)
                            drawRect(colors.muted, Offset(start, size.height - line), Size(band, line))
                        }
                } else {
                    Modifier
                },
            ).heightIn(min = DemoSize.field)
            .padding(horizontal = DemoSpacing.item),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.item),
    ) {
        Icon(icon, contentDescription = null, tint = colors.muted, modifier = Modifier.size(DemoSize.icon))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            textStyle = DemoType.body.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.accent),
            // a secret (the token) is masked, never suggested or corrected and ends with Done; a search with Search
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions =
                if (secret) {
                    KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    )
                } else {
                    KeyboardOptions(imeAction = ImeAction.Search)
                },
            keyboardActions =
                KeyboardActions(onSearch = { onAction?.invoke() }, onDone = { onAction?.invoke() }),
            decorationBox = { field ->
                Box {
                    // the hint is the field's least important text: soft, so typed words read over it (D123)
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            color = colors.soft,
                            style = DemoType.body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
            },
        )
        // whenever there is text, a quiet ✕ clears it; a secret keeps no such shortcut
        val clear = onClear?.takeIf { value.isNotEmpty() }
        if (clear != null || trailing != null) {
            // the field's actions sit together, their 48 dp targets touching rather than an item's gap apart, and
            // the last glyph keeps the field's inset as the leading icon does: the target's own inset isn't added twice
            Row(
                Modifier.offset(x = (DemoSize.target - DemoSize.icon) / 2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (clear != null) {
                    IconAction(
                        DemoIcons.Close,
                        stringResource(R.string.ds_clear),
                        clear,
                        style = IconActionStyle.Quiet,
                    )
                }
                trailing?.invoke()
            }
        }
    }
}
