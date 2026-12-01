package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.patterns.models.ink

/**
 * The mark of one choice among several: a ring, with a dot in the accent when [selected] (models audit S21: an
 * outline alone didn't say a choice was made). Muted when it can't be chosen ([enabled] false). It only draws; the row
 * it sits in is the target and says whether it is selected.
 */
@Composable
internal fun RadioMark(selected: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = LocalDemoColors.current
    val ink =
        when {
            !enabled -> colors.hairline
            selected -> colors.accent
            else -> colors.muted
        }
    Box(
        modifier.testTag(DsTags.RADIO_MARK).size(DemoSize.radioMark).border(DemoSize.selectedStroke, ink, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.size(DemoSize.radioDot).background(ink, CircleShape))
    }
}
