package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/** A multi-line text box for longer writing (custom instructions), on the surface with the soft shadow. */
@Composable
fun TextArea(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    minLines: Int = 4,
) {
    val colors = LocalDemoColors.current
    val shape = DemoShapes.card
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        minLines = minLines,
        textStyle = DemoType.body.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.accent),
        decorationBox = { field ->
            Box(
                Modifier
                    .softShadow(shape, colors)
                    .clip(shape)
                    .background(colors.surface)
                    .padding(DemoSpacing.item),
            ) {
                if (value.isEmpty()) Text(placeholder, color = colors.muted, style = DemoType.body)
                field()
            }
        },
    )
}
