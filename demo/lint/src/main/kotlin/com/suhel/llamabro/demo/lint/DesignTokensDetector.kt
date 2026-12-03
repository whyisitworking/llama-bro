package com.suhel.llamabro.demo.lint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiMethod
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UCallableReferenceExpression
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UExpression
import org.jetbrains.uast.ULiteralExpression
import org.jetbrains.uast.UParenthesizedExpression
import org.jetbrains.uast.UPrefixExpression
import org.jetbrains.uast.UQualifiedReferenceExpression
import org.jetbrains.uast.USimpleNameReferenceExpression
import org.jetbrains.uast.UastCallKind
import org.jetbrains.uast.UastPrefixOperator

/**
 * The demo's design-system rule (D48, restated by D113): sizes, colours and type come from the theme's tokens anywhere
 * outside the theme, and the app's screens use the design system's components, not Material's widgets or Compose's
 * motion directly. A screen has no design of its own either: it draws no surface, takes no gesture and opens no window,
 * and keeps a part with one use to that use ([OWN]). Read on the syntax tree with calls resolved, so the spellings the
 * old regexes missed (`Dp(12f)`, `Scaffold`, `68.sp`) are caught too. Previews and the share card's off-screen render
 * are not screens.
 */
class DesignTokensDetector :
    Detector(),
    SourceCodeScanner {
    override fun getApplicableUastTypes(): List<Class<out UElement>> =
        listOf(
            UQualifiedReferenceExpression::class.java,
            UCallExpression::class.java,
            UCallableReferenceExpression::class.java,
        )

    override fun createUastHandler(context: JavaContext): UElementHandler? {
        val name = context.file.name
        val pkg = context.uastFile?.packageName.orEmpty()
        val inDesignSystem = pkg.startsWith(DESIGN_SYSTEM)
        val debugOnly = "/src/debug/" in context.file.path.replace('\\', '/') // the component gallery
        if (!pkg.startsWith(DEMO) || debugOnly || EXEMPT_FILES.any { it.matches(name) }) return null
        if (inDesignSystem && EXEMPT_PACKAGES.any { pkg.startsWith("$DESIGN_SYSTEM.$it") }) return null
        val place = "$pkg.${name.removeSuffix(".kt")}".removePrefix("$SCREENS.")
        val file = File(place, inApp = !inDesignSystem, inDemoType = name == "DemoType.kt")
        return object : UElementHandler() {
            override fun visitQualifiedReferenceExpression(node: UQualifiedReferenceExpression) {
                checkReference(context, node)
            }

            override fun visitCallExpression(node: UCallExpression) {
                checkCall(context, node, file)
            }

            override fun visitCallableReferenceExpression(node: UCallableReferenceExpression) {
                val method = node.resolve() as? PsiMethod ?: return
                if (file.inApp) checkUse(context, node, method, method.name.substringBefore('-'), file)
            }
        }
    }

    /** Where a file sits: its [place] among the app's screens ("models.ModelSheet"), or the design system's roles. */
    private class File(val place: String, val inApp: Boolean, val inDemoType: Boolean)

    /** `12.dp`, `14.sp` and `Color.Red`. */
    private fun checkReference(context: JavaContext, node: UQualifiedReferenceExpression) {
        val selector = (node.selector as? USimpleNameReferenceExpression)?.identifier ?: return
        val receiver = node.receiver
        val literal = receiver.unwrapped() as? ULiteralExpression
        if (selector in UNITS && literal != null && (literal.value as? Number)?.toDouble() != 0.0) {
            report(context, NUMBER, node, "A size comes from the theme's scale, not `${node.sourcePsi?.text}`")
        }
        val onColor = (receiver as? USimpleNameReferenceExpression)?.identifier == "Color"
        val namedColour = selector.first().isUpperCase() && selector !in NOT_COLOURS
        if (onColor && namedColour) {
            report(context, COLOUR, node, "A colour comes from DemoColors, not `Color.$selector`")
        }
    }

    /**
     * The literal under parentheses and a unary sign: `(-4).dp` is a size like `4.dp`; `-4.dp` already was reported
     * (Kotlin reads it as `-(4.dp)`).
     */
    private fun UExpression.unwrapped(): UExpression =
        when {
            this is UParenthesizedExpression -> expression.unwrapped()
            this is UPrefixExpression && operator in SIGNS -> operand.unwrapped()
            else -> this
        }

    /** `Color(…)`, `Dp(…)`, a role's `copy(fontSize = …)`, and in a screen Material's widgets and Compose's motion. */
    private fun checkCall(context: JavaContext, node: UCallExpression, file: File) {
        val method = node.resolve()
        val owner = method?.containingClass?.qualifiedName.orEmpty()
        // a constructor call is named <init>; its method is named for the class
        // Kotlin mangles a function with inline-class parameters as `Text-Nvy7gAk`
        val name = (method?.name ?: node.methodName)?.substringBefore('-')
        when {
            isColour(owner, name) -> {
                report(context, COLOUR, node, "A colour comes from DemoColors")
            }

            name == "Dp" && owner.startsWith(UNIT_PACKAGE) -> {
                report(context, NUMBER, node, "A size comes from the theme's scale, not `Dp(…)`")
            }

            !file.inDemoType && isRoleOverride(node, owner, name) -> {
                report(context, ROLE, node, "A type role is used whole: add a role to DemoType instead")
            }

            file.inApp && isWindow(context, node) -> {
                report(context, OWN, node, "A screen opens no window of its own: not `${node.methodName}`")
            }

            file.inApp && method != null -> {
                checkUse(context, node, method, name, file)
            }
        }
    }

    /** What a screen calls, or refers to (`::PrimaryButton`), which comes to the same. */
    private fun checkUse(
        context: JavaContext,
        node: UElement,
        method: PsiMethod,
        name: String?,
        file: File,
    ) {
        val owner = method.containingClass?.qualifiedName.orEmpty()
        when {
            owner.startsWith(MATERIAL_PACKAGE) && method.isComposable() && name !in TYPE_AND_ICONS -> {
                report(context, COMPONENT, node, "A screen uses the design system's components, not Material's `$name`")
            }

            isMotionOrShadow(owner, name) -> {
                report(context, COMPONENT, node, "Motion and elevation come from the design system, not `$name`")
            }

            isOwnDesign(owner, name) -> {
                report(context, OWN, node, "A screen draws nothing and takes no gesture of its own: not `$name`")
            }

            owner.startsWith(DESIGN_SYSTEM) && ONE_USE[name]?.contains(file.place) == false -> {
                report(context, OWN, node, "`$name` has one use: see its rule, or ask for a new pattern")
            }
        }
    }

    // the Color(…) functions and Color's own constructor; both are called by the class's name
    private fun isColour(owner: String, name: String?): Boolean = name == "Color" && owner.startsWith(GRAPHICS_PACKAGE)

    private fun isRoleOverride(node: UCallExpression, owner: String, name: String?): Boolean =
        name == "copy" &&
            owner == TEXT_STYLE &&
            node.valueArguments.any { arg ->
                val argument =
                    arg.sourcePsi
                        ?.parent
                        ?.text
                        ?.trimStart()
                        .orEmpty()
                ROLE_PARTS.any { argument.startsWith(it) }
            }

    private fun isMotionOrShadow(owner: String, name: String?): Boolean =
        (owner.startsWith(ANIMATION_PACKAGE) && name in MOTION) || (name == "shadow" && owner.startsWith(DRAW_PACKAGE))

    private fun isOwnDesign(owner: String, name: String?): Boolean =
        (owner.startsWith(COMPOSE) && name in DRAWING) ||
            (owner.startsWith(WINDOW_PACKAGE) && name in WINDOWS) ||
            (owner == TOAST && name == "makeText")

    /** Whether [node] makes one of the platform's windows, or of a class that is one: not what is called on it. */
    private fun isWindow(context: JavaContext, node: UCallExpression): Boolean {
        if (node.kind != UastCallKind.CONSTRUCTOR_CALL) return false
        val made = node.classReference?.resolve() as? PsiClass ?: node.resolve()?.containingClass ?: return false
        return PLATFORM_WINDOWS.any { context.evaluator.extendsClass(made, it, false) }
    }

    private fun PsiMethod.isComposable(): Boolean = annotations.any { it.qualifiedName == COMPOSABLE }

    private fun report(context: JavaContext, issue: Issue, node: UElement, message: String) =
        context.report(issue, node, context.getLocation(node), message)

    companion object {
        private const val COMPOSABLE = "androidx.compose.runtime.Composable"
        private const val GRAPHICS_PACKAGE = "androidx.compose.ui.graphics"
        private const val UNIT_PACKAGE = "androidx.compose.ui.unit"
        private const val TEXT_STYLE = "androidx.compose.ui.text.TextStyle"
        private const val MATERIAL_PACKAGE = "androidx.compose.material3"
        private const val ANIMATION_PACKAGE = "androidx.compose.animation"
        private const val DRAW_PACKAGE = "androidx.compose.ui.draw"
        private const val COMPOSE = "androidx.compose."
        private const val WINDOW_PACKAGE = "androidx.compose.ui.window"
        private const val PRIORITY = 8

        /** What draws a surface, or makes something a control: the design system's components do both. */
        private val DRAWING =
            setOf(
                "background",
                "border",
                "clip",
                "paint",
                "drawBehind",
                "drawWithContent",
                "drawWithCache",
                "Canvas",
                "BasicText",
                "BasicTextField",
                "clickable",
                "combinedClickable",
                "selectable",
                "toggleable",
                "triStateToggleable",
                "pointerInput",
                "draggable",
                "draggable2D",
                "anchoredDraggable",
                "transformable",
                "dragAndDropSource",
                "dragAndDropTarget",
            )
        private val WINDOWS = setOf("Dialog", "Popup")
        private const val TOAST = "android.widget.Toast"
        private val PLATFORM_WINDOWS =
            listOf(
                "android.app.Dialog",
                "android.app.AlertDialog.Builder",
                "androidx.appcompat.app.AlertDialog.Builder",
                "android.widget.PopupWindow",
                "android.widget.Toast",
            )

        /**
         * The design system's parts that have one use, and the files that are that use, by their package
         * (docs/design/design-system.md, rules 12, 18, 29 and 30). A new file is added only with the owner's approval.
         */
        private val ONE_USE: Map<String, Set<String>> =
            buildMap {
                fun only(files: Set<String>, vararg parts: String) = parts.forEach { put(it, files) }

                // a main button is a page's bottom bar or a sheet's; only a model's card has a foot of its own
                only(
                    setOf("models.ModelSheet"),
                    "ModelDetailsSheet",
                    "PrimaryButton",
                    "SheetHeader",
                    "ModelFactsLine",
                    "AcrossGutter",
                    "OnGutter",
                    "QuantHeader",
                    "QuantRow",
                )
                // a pop-up explains, or asks what no row can
                only(setOf("models.WhatsAModel", "server.PairingDialog", "chat.ModelSwitcherSheet"), "DemoDialog")
                only(setOf("models.WhatsAModel", "server.PairingDialog"), "DialogCard")
                only(setOf("models.WhatsAModel"), "FitKey")
                only(setOf("models.ModelsScreen"), "PickCard", "GroupRow", "SwipeToRemove")
                only(setOf("models.DownloadsScreen"), "DownloadsCard")
                only(setOf("models.DownloadsScreen", "library.LibraryScreen"), "DownloadRow")
                only(setOf("models.ModelSheet", "models.ModelsItems"), "DownloadPanel")
                only(setOf("chat.ModelSwitcherSheet", "models.ModelsItems"), "ModelRow")
                only(setOf("library.LibraryScreen"), "DocumentRow")
                only(
                    setOf("chat.MessageRows"),
                    "UserBubble",
                    "ModelBubble",
                    "OpenReply",
                    "ThoughtFold",
                    "DayLabel",
                    "SwitchDivider",
                    "HeldNote",
                    "ReplyActions",
                    "ReplyAction",
                )
                only(
                    setOf("chat.ChatContent"),
                    "Composer",
                    "DocumentChip",
                    "Thumbnail",
                    "JumpToLatest",
                    "InitialAvatar",
                    "EdgeChip",
                    "ChatDownloadStrip",
                )
                only(setOf("chat.ChatContent", "chat.MessageRows"), "TypingDots")
                only(setOf("chat.ChatContent", "chat.MessageRows", "chat.VoiceHost"), "LimitLine")
                only(setOf("chat.MessageRows", "models.ModelSheet"), "MarkdownText")
                only(setOf("chat.EmptyChat", "chat.MessageRows"), "StarterChips")
                only(setOf("models.ModelsScreen"), "ChipRows")
                only(setOf("chat.EmptyChat"), "Logo")
                only(setOf("chat.EmptyChat", "shell.AppShell"), "EmptyLine")
                only(setOf("chat.PhotoHost"), "PhotoViewerDialog")
                only(setOf("chat.VoiceHost"), "VoiceDialog")
                only(setOf("server.ServerScreen"), "CodeBlock")
                only(setOf("settings.SettingsScreens"), "LayoutPreviewCard")
                only(setOf("settings.GlassScreen"), "GlassPreview", "GlassBackground")
                only(setOf("chat.ChatContent", "server.DockedScreen", "settings.GlassScreen"), "BottomBar")
                only(setOf("shell.ChatListLayout"), "ChatRow", "DemoFab")
                only(setOf("shell.SidebarLayout"), "ChatHistoryList", "DrawerHead", "DrawerFoot", "NavRow")
                only(setOf("shell.AppShell"), "AppCanvas", "DemoDrawer", "BottomTabs")
                // no screen has a use for these yet, and each one that does is the owner's to approve
                only(emptySet(), "ScrollStack", "SheetFrame", "ThinBar")
            }

        private val UNITS = setOf("dp", "sp")
        private val SIGNS = setOf(UastPrefixOperator.UNARY_MINUS, UastPrefixOperator.UNARY_PLUS)

        /** No colour at all: nothing drawn, or the caller's. */
        private val NOT_COLOURS = setOf("Transparent", "Unspecified")

        /** A screen sets text and icons itself, with a DemoType role and a DemoColors ink (D48). */
        private val TYPE_AND_ICONS = setOf("Text", "Icon")
        private val ROLE_PARTS = listOf("fontSize", "fontWeight", "letterSpacing", "lineHeight")
        private val MOTION =
            setOf(
                "tween",
                "spring",
                "keyframes",
                "AnimatedVisibility",
                "animateItem",
                "rememberInfiniteTransition",
                "animateFloatAsState",
                "animateDpAsState",
                "animateColorAsState",
                "animateIntAsState",
                "animateOffsetAsState",
                "animateSizeAsState",
                "animateValueAsState",
                "animateContentSize",
            )

        /** The app's code, and the design system's within it (by package, as the modules are laid out). */
        private const val DEMO = "com.suhel.llamabro.demo"
        private const val DESIGN_SYSTEM = "com.suhel.llamabro.demo.designsystem"
        private const val SCREENS = "com.suhel.llamabro.demo.ui"

        /** The theme defines the tokens and the samples frame pictures. */
        private val EXEMPT_PACKAGES = listOf("foundation", "samples")

        /** Previews frame pictures and the share card renders off screen: neither is a screen. */
        private val EXEMPT_FILES =
            listOf(Regex(".*Previews?\\.kt"), Regex("PreviewSupport\\.kt"), Regex("ShareCard\\.kt"))

        private val IMPLEMENTATION = Implementation(DesignTokensDetector::class.java, Scope.JAVA_FILE_SCOPE)

        private fun issue(id: String, brief: String, explanation: String) =
            Issue.create(id, brief, explanation, Category.CORRECTNESS, PRIORITY, Severity.ERROR, IMPLEMENTATION)

        val NUMBER =
            issue(
                "DemoRawSize",
                "A size outside the theme's scale",
                "Sizes come from DemoSpacing, DemoSize and DemoType, so they rank the same everywhere (D48, D113).",
            )
        val COLOUR =
            issue(
                "DemoRawColour",
                "A colour outside DemoColors",
                "Colours come from DemoColors, so both themes and the contrast tests cover them (D48, D113).",
            )
        val ROLE =
            issue(
                "DemoRoleOverride",
                "A type role changed in place",
                "A DemoType role is used whole; a new look is a new role (D48, D113).",
            )
        val COMPONENT =
            issue(
                "DemoRawComponent",
                "A Material widget or Compose motion in a screen",
                "Screens are built from the design system's components, which carry the theme's shapes, motion and " +
                    "accessibility (D48, D113).",
            )

        val OWN =
            issue(
                "DemoOwnDesign",
                "A screen's own design",
                "Each situation has one pattern (docs/design/design-system.md). A screen puts them together: it " +
                    "draws no surface, takes no gesture and opens no window itself, and a part with one use stays " +
                    "there. " +
                    "When no pattern fits, or two could, stop and ask the owner; an approved one goes into the " +
                    "design system first.",
            )

        val ISSUES = listOf(NUMBER, COLOUR, ROLE, COMPONENT, OWN)
    }
}
