package com.suhel.llamabro.demo.lint

import com.android.tools.lint.checks.infrastructure.TestFiles.java
import com.android.tools.lint.checks.infrastructure.TestFiles.kotlin
import com.android.tools.lint.checks.infrastructure.TestLintTask.lint
import org.junit.Test

class DesignTokensDetectorTest {
    // just enough of Compose for calls to resolve
    private val stubs =
        arrayOf(
            kotlin(
                """
                package androidx.compose.runtime
                annotation class Composable
                """,
            ).indented(),
            kotlin(
                """
                package androidx.compose.ui.unit
                @JvmInline value class Dp(val value: Float)
                class TextUnit
                val Int.dp: Dp get() = Dp(toFloat())
                val Int.sp: TextUnit get() = TextUnit()
                """,
            ).indented(),
            kotlin(
                """
                package androidx.compose.ui.graphics
                class Color(val value: Long) { companion object { val Red = Color(1) } }
                """,
            ).indented(),
            kotlin(
                """
                package androidx.compose.ui.text
                import androidx.compose.ui.unit.TextUnit
                class TextStyle { fun copy(fontSize: TextUnit? = null, color: Long = 0): TextStyle = this }
                """,
            ).indented(),
            kotlin(
                """
                package androidx.compose.material3
                import androidx.compose.runtime.Composable
                @Composable fun Scaffold(content: () -> Unit) {}
                """,
            ).indented(),
            // the tests run without the Android SDK
            java(
                """
                package android.widget;
                public class Toast {
                    public static final int LENGTH_SHORT = 0;
                    public static Toast makeText(Object context, CharSequence text, int duration) { return null; }
                    public void show() {}
                }
                """,
            ).indented(),
            java(
                """
                package android.app;
                public class Dialog {
                    public void show() {}
                    public void dismiss() {}
                }
                """,
            ).indented(),
            java(
                """
                package android.widget;
                public class PopupWindow {
                    public void dismiss() {}
                }
                """,
            ).indented(),
            kotlin(
                """
                package androidx.compose.ui
                interface Modifier { companion object : Modifier }
                """,
            ).indented(),
            kotlin(
                """
                package androidx.compose.foundation
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.Modifier
                fun Modifier.background(color: Long): Modifier = this
                fun Modifier.border(width: Long): Modifier = this
                fun Modifier.clickable(onClick: () -> Unit): Modifier = this
                fun Modifier.combinedClickable(onClick: () -> Unit): Modifier = this
                @Composable fun Canvas(modifier: Modifier) {}
                """,
            ).indented(),
            kotlin(
                """
                package androidx.compose.foundation.layout
                import androidx.compose.ui.Modifier
                fun Modifier.fillMaxWidth(): Modifier = this
                """,
            ).indented(),
            kotlin(
                """
                package androidx.compose.ui.draw
                import androidx.compose.ui.Modifier
                fun Modifier.clip(shape: Long): Modifier = this
                """,
            ).indented(),
            kotlin(
                """
                package androidx.compose.ui.input.pointer
                import androidx.compose.ui.Modifier
                fun Modifier.pointerInput(key: Any): Modifier = this
                """,
            ).indented(),
            kotlin(
                """
                package androidx.compose.ui.window
                import androidx.compose.runtime.Composable
                @Composable fun Dialog(onDismissRequest: () -> Unit) {}
                @Composable fun Popup(onDismissRequest: () -> Unit) {}
                """,
            ).indented(),
            kotlin(
                """
                package com.suhel.llamabro.demo.designsystem.components
                import androidx.compose.runtime.Composable
                @Composable fun DemoDialog(title: String) {}
                @Composable fun ListRow(title: String) {}
                """,
            ).indented(),
            kotlin(
                """
                package com.suhel.llamabro.demo.designsystem.patterns.sheets
                import androidx.compose.runtime.Composable
                @Composable fun ModelDetailsSheet(facts: () -> Unit) {}
                """,
            ).indented(),
            kotlin(
                """
                package com.suhel.llamabro.demo.designsystem.patterns.models
                import androidx.compose.runtime.Composable
                @Composable fun PickCard(name: String) {}
                """,
            ).indented(),
        )

    // each source declares `package x`, replaced with the package its path names
    private fun check(path: String, source: String) =
        lint()
            .files(*stubs, kotlin(path, source.trimIndent().replace("package x", "package ${packageOf(path)}")))
            .issues(*DesignTokensDetector.ISSUES.toTypedArray())
            .allowMissingSdk()

    @Test fun aScreenWithANumberIsReported() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/ui/Screen.kt",
            """
            package x
            import androidx.compose.ui.unit.dp
            fun gap() = 12.dp
            fun none() = 0.dp
            """,
        ).run().expectErrorCount(1).expectContains("DemoRawSize")
    }

    @Test fun aScreensOwnSurfaceOrGestureIsReportedAndItsLayoutIsNot() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/ui/Screen.kt",
            """
            package x
            import androidx.compose.foundation.Canvas
            import androidx.compose.foundation.background
            import androidx.compose.foundation.border
            import androidx.compose.foundation.clickable
            import androidx.compose.foundation.combinedClickable
            import androidx.compose.foundation.layout.fillMaxWidth
            import androidx.compose.runtime.Composable
            import androidx.compose.ui.Modifier
            import androidx.compose.ui.draw.clip
            import androidx.compose.ui.input.pointer.pointerInput
            val card = Modifier.clip(1).background(2).border(3)
            val button = Modifier.clickable {}
            val held = Modifier.combinedClickable {}
            val dragged = Modifier.pointerInput(1)
            val wide = Modifier.fillMaxWidth()
            @Composable fun Drawing() = Canvas(Modifier)
            """,
        ).run().expectErrorCount(7).expectContains("DemoOwnDesign")
    }

    @Test fun aScreensOwnWindowOrToastIsReported() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/ui/Screen.kt",
            """
            package x
            import android.widget.Toast
            import androidx.compose.runtime.Composable
            import androidx.compose.ui.window.Dialog
            import androidx.compose.ui.window.Popup
            @Composable fun Windows() {
                Dialog {}
                Popup {}
            }
            fun say(context: Any) = Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show()
            """,
        ).run().expectErrorCount(3).expectContains("DemoOwnDesign")
    }

    @Test fun aPartWithOneUseIsReportedAnywhereElse() {
        val source =
            """
            package x
            import androidx.compose.runtime.Composable
            import com.suhel.llamabro.demo.designsystem.components.DemoDialog
            import com.suhel.llamabro.demo.designsystem.components.ListRow
            import com.suhel.llamabro.demo.designsystem.patterns.models.PickCard
            import com.suhel.llamabro.demo.designsystem.patterns.sheets.ModelDetailsSheet
            @Composable fun Parts() {
                DemoDialog("What's a model?")
                ModelDetailsSheet {}
                PickCard("Qwen3.5 4B")
                ListRow("A row")
            }
            """
        check("src/main/kotlin/com/suhel/llamabro/demo/ui/Screen.kt", source)
            .run()
            .expectErrorCount(3)
            .expectContains("DemoOwnDesign")
        // each file may use its own part, and not the others'
        for (file in listOf("WhatsAModel", "ModelSheet", "ModelsScreen")) {
            check("src/main/kotlin/com/suhel/llamabro/demo/ui/models/$file.kt", source).run().expectErrorCount(2)
        }
    }

    @Test fun aReferenceIsReportedAsACallIs() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/ui/Screen.kt",
            """
            package x
            import androidx.compose.foundation.background
            import androidx.compose.ui.Modifier
            import com.suhel.llamabro.demo.designsystem.patterns.models.PickCard
            val part = ::PickCard
            val fill = Modifier::background
            """,
        ).run().expectErrorCount(2).expectContains("DemoOwnDesign")
    }

    /** Any window of the platform's, however it is named: each one made, and a class that is one, but no call on it. */
    @Test fun aWindowIsReportedOnceWhereItIsMade() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/ui/Screen.kt",
            """
            package x
            import android.app.Dialog
            import android.widget.PopupWindow
            class Own : Dialog()
            fun open(made: Dialog) {
                Dialog().show()
                Own().dismiss()
                PopupWindow().dismiss()
                made.dismiss()
            }
            """,
        ).run().expectErrorCount(4).expectContains("DemoOwnDesign")
    }

    /** A file of the same name elsewhere is not that part's one use. */
    @Test fun aPartsOneUseIsItsFileAndItsPackage() {
        val source =
            """
            package x
            import androidx.compose.runtime.Composable
            import com.suhel.llamabro.demo.designsystem.patterns.models.PickCard
            @Composable fun Part() = PickCard("Qwen3.5 4B")
            """
        check("src/main/kotlin/com/suhel/llamabro/demo/ui/models/ModelsScreen.kt", source).run().expectClean()
        check("src/main/kotlin/com/suhel/llamabro/demo/ui/chat/ModelsScreen.kt", source).run().expectErrorCount(1)
    }

    @Test fun theDesignSystemDrawsItsOwnParts() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/designsystem/components/Card.kt",
            """
            package x
            import androidx.compose.foundation.background
            import androidx.compose.foundation.clickable
            import androidx.compose.ui.Modifier
            val card = Modifier.background(1).clickable {}
            """,
        ).run().expectClean()
    }

    @Test fun aNegativeOrParenthesisedNumberIsReportedLikeAnyOther() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/ui/Screen.kt",
            """
            package x
            import androidx.compose.ui.unit.dp
            fun inParentheses() = (-4).dp
            fun negated() = -4.dp
            fun plus() = (+4).dp
            fun neither() = (0).dp
            """,
        ).run().expectErrorCount(3).expectContains("DemoRawSize")
    }

    @Test fun aColourOutsideTheThemeIsReportedAndTheThemeIsNot() {
        val source =
            """
            package x
            import androidx.compose.ui.graphics.Color
            val a = Color(0xFF00FF00)
            val b = Color.Red
            """
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/designsystem/components/Chip.kt",
            source,
        ).run().expectErrorCount(2)
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/designsystem/foundation/DemoColors.kt",
            source,
        ).run().expectClean()
    }

    @Test fun aRoleChangedInPlaceIsReportedButAColourChangeIsNot() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/designsystem/components/Label.kt",
            """
            package x
            import androidx.compose.ui.text.TextStyle
            import androidx.compose.ui.unit.sp
            fun a(s: TextStyle) = s.copy(fontSize = 14.sp)
            fun b(s: TextStyle) = s.copy(color = 1)
            """,
        ).run().expectContains("DemoRoleOverride").expectErrorCount(2) // the role override and its 14.sp
    }

    @Test fun aMaterialWidgetInAScreenIsReportedButNotInTheDesignSystem() {
        val source =
            """
            package x
            import androidx.compose.material3.Scaffold
            fun screen() = Scaffold {}
            """
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/ui/Screen.kt",
            source,
        ).run().expectErrorCount(1).expectContains("DemoRawComponent")
        check("src/main/kotlin/com/suhel/llamabro/demo/designsystem/components/Frame.kt", source).run().expectClean()
    }

    @Test fun previewsAreNotScreens() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/ui/ScreenPreviews.kt",
            """
            package x
            import androidx.compose.ui.unit.dp
            fun frame() = 360.dp
            """,
        ).run().expectClean()
    }

    private fun packageOf(path: String) =
        path.removePrefix("src/main/kotlin/").substringBeforeLast('/').replace('/', '.')
}
