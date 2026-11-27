package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.onPhotoScrim
import com.suhel.llamabro.demo.designsystem.foundation.photoScrim

/**
 * A picture attached to the message being written, inside the message bar: 64 dp with a 12 dp corner, a soft fill
 * while it decodes, and a ✕ on a scrim 4 dp in from its top end to take it back. The ✕'s 48 dp target is the
 * picture's top-end corner, inside the picture: a target reaching past it would be clipped to the picture's bounds for
 * accessibility services, which would then report it smaller than 48 dp (F130).
 */
@Composable
fun Thumbnail(
    picture: ImageBitmap?,
    description: String,
    removeLabel: String,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalDemoColors.current
    Box(modifier.size(DemoSize.thumbnail)) {
        Box(Modifier.matchParentSize().clip(DemoShapes.card).background(colors.bubble)) {
            picture?.let {
                Image(
                    it,
                    contentDescription = description,
                    Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(DemoSize.target)
                .clip(DemoShapes.card)
                .clickable(role = Role.Button, onClick = onRemove),
            contentAlignment = Alignment.TopEnd,
        ) {
            Box(
                Modifier
                    .padding(DemoSpacing.inline)
                    .size(DemoSize.badge)
                    .background(colors.photoScrim, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    DemoIcons.Close,
                    contentDescription = removeLabel,
                    tint = colors.onPhotoScrim,
                    modifier = Modifier.size(DemoSize.iconSmall),
                )
            }
        }
    }
}
