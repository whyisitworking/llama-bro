package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * A short number with its unit ("1.5" B): a [DemoSize.target]-tall box on a hairline outline, the [label] ("From")
 * in the soft ink while it is empty, the [unit], if it has one, muted at its end, and the decimal keyboard ending with
 * Done ([onDone]). A screen reader hears its [description], the label unless it needs more words ("Temperature, 0 to
 * 2"). It only takes text; what the number must be is the caller's to say, in a line under it.
 */
@Composable
fun NumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    unit: String?,
    modifier: Modifier = Modifier,
    description: String = label,
    onDone: (() -> Unit)? = null,
) {
    val colors = LocalDemoColors.current
    val shape = DemoShapes.chip
    Row(
        modifier
            .clip(shape)
            .border(DemoSize.hairline, colors.hairline, shape)
            .heightIn(min = DemoSize.target)
            .padding(horizontal = DemoSpacing.compact),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f).semantics { contentDescription = description },
            singleLine = true,
            textStyle = DemoType.body.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            // without one, Done closes the keyboard, as it does in any field
            keyboardActions = if (onDone != null) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
            decorationBox = { field ->
                Box {
                    if (value.isEmpty()) Text(label, color = colors.soft, style = DemoType.body, maxLines = 1)
                    field()
                }
            },
        )
        if (unit != null) Text(unit, color = colors.muted, style = DemoType.body, maxLines = 1)
    }
}
