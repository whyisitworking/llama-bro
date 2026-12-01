package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * A setting that is on or off ("Sees images"): a [ListRow] whose whole width toggles it, with a switch at its end and
 * its caveat as the [subtitle], muted and never cut. A screen reader hears one switch with the title and its state. The
 * switch is the one accent (on: the accent track; off: a muted ring on the surface), so it adds no colour (D123).
 */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: ImageVector? = null,
) {
    ListRow(
        title,
        modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        subtitle = subtitle,
        leading = leading,
        control = { DemoSwitch(checked) },
        wrapSubtitle = true,
    )
}

/** The switch of a [SwitchRow], alone: the one accent, with no colour of its own (D123). The caller toggles it. */
@Composable
fun DemoSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    Switch(
        checked = checked,
        onCheckedChange = null,
        modifier = modifier,
        colors =
            SwitchDefaults.colors(
                checkedThumbColor = colors.onAccent,
                checkedTrackColor = colors.accent,
                checkedBorderColor = colors.accent,
                uncheckedThumbColor = colors.muted,
                uncheckedTrackColor = colors.surface,
                uncheckedBorderColor = colors.muted,
            ),
    )
}
