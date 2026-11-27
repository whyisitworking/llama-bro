package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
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
 * in the soft ink while it is empty, the [unit] muted at its end, and the decimal keyboard ending with Done. It
 * only takes text; what the number must be is the caller's to say, in a line under it.
 */
@Composable
fun NumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    unit: String,
    modifier: Modifier = Modifier,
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
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            singleLine = true,
            textStyle = DemoType.body.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            decorationBox = { field ->
                Box {
                    if (value.isEmpty()) Text(label, color = colors.soft, style = DemoType.body, maxLines = 1)
                    field()
                }
            },
        )
        Text(unit, color = colors.muted, style = DemoType.body, maxLines = 1)
    }
}
