package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The light logo draws the icon's traced outline as it is: only paths, in the icon's 108-unit viewport (D191). */
@RunWith(AndroidJUnit4::class)
class LogoOutlineTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theOutlineIsPathsInTheIconsViewportWithNoTransformedGroup() {
        lateinit var outline: ImageVector
        rule.setContent { outline = ImageVector.vectorResource(R.drawable.logo_llama_outline) }
        rule.waitForIdle()
        assertEquals(108f, outline.viewportWidth, 0f)
        assertEquals(108f, outline.viewportHeight, 0f)
        assertTrue("it has a path", outline.untransformedPaths().isNotEmpty())
    }

    @Test
    fun aGroupThatMovesItsPathsFailsLoudly() {
        val moved =
            ImageVector
                .Builder(defaultWidth = 108.dp, defaultHeight = 108.dp, viewportWidth = 108f, viewportHeight = 108f)
                .apply {
                    group(translationX = 4f) { path(fill = SolidColor(Color.White)) { moveTo(0f, 0f) } }
                }.build()
        assertThrows(IllegalStateException::class.java) { moved.untransformedPaths() }
    }
}
