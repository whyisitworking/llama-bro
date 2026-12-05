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
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.uast.UAnnotated
import org.jetbrains.uast.UAnnotation
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UExpression
import org.jetbrains.uast.ULiteralExpression
import org.jetbrains.uast.UPolyadicExpression
import org.jetbrains.uast.UThrowExpression
import org.jetbrains.uast.getParentOfType
import org.jetbrains.uast.skipParenthesizedExprUp

/**
 * The demo speaks the phone's language (D264): every word the person reads is a string resource, so a new screen can't
 * bring English back unseen. A string literal that reads as words (a run of letters with a space, or a capitalised
 * word) in the app's or the design system's main code is an error, unless it is not the person's to read: a log line,
 * an exception's message, a test tag, a regex, an annotation's argument, or a
 * declaration marked `@Untranslated` with its reason (a prompt the model reads, an API term, a licence). Previews,
 * preview data and the gallery's samples frame pictures, so they are left out.
 */
class HardcodedTextDetector :
    Detector(),
    SourceCodeScanner {
    override fun getApplicableUastTypes(): List<Class<out UElement>> =
        listOf(ULiteralExpression::class.java, UPolyadicExpression::class.java)

    override fun createUastHandler(context: JavaContext): UElementHandler? {
        val name = context.file.name
        val pkg = context.uastFile?.packageName.orEmpty()
        val path = context.file.path.replace('\\', '/')
        val exempt =
            !pkg.startsWith(DEMO) ||
                "/src/main/" !in path ||
                EXEMPT_FILES.any { it.matches(name) } ||
                EXEMPT_PACKAGES.any { pkg.startsWith(it) }
        if (exempt) return null
        return object : UElementHandler() {
            override fun visitLiteralExpression(node: ULiteralExpression) {
                // a template's parts are visited as one, through the template
                if (node.uastParent is UPolyadicExpression) return
                check(node)
            }

            override fun visitPolyadicExpression(node: UPolyadicExpression) {
                // a template or a concatenation of strings, once at its outermost
                if (node.uastParent is UPolyadicExpression) return
                if (node.operands.none { (it as? ULiteralExpression)?.value is String }) return
                check(node)
            }

            private fun check(node: UExpression) {
                val text = wordsOf(node) ?: return
                if (readsAsWords(text) && !isExempt(node)) {
                    context.report(
                        ISSUE,
                        node,
                        context.getLocation(node),
                        "Words the person reads come from a string resource (D264), not `\"${text.take(PREVIEW)}\"`",
                    )
                }
            }
        }
    }

    /** The literal text of a string or template, its `${…}` parts left out; null for a string with none of its own. */
    private fun wordsOf(node: UExpression): String? =
        when (node) {
            is ULiteralExpression -> {
                node.value as? String
            }

            is UPolyadicExpression -> {
                node.operands
                    .filterIsInstance<ULiteralExpression>()
                    .mapNotNull { it.value as? String }
                    .joinToString(" ")
            }

            else -> {
                null
            }
        }?.takeIf { it.isNotBlank() }

    private fun readsAsWords(text: String): Boolean = WORDS.containsMatchIn(text) || CAPITALISED.matches(text.trim())

    private fun isExempt(node: UElement): Boolean {
        if (node.getParentOfType<UAnnotation>() != null) return true
        if (node.getParentOfType<UThrowExpression>() != null) return true
        if (isUntranslated(node)) return true
        var parent: UElement? = skipParenthesizedExprUp(node.uastParent)
        while (parent != null) {
            if (parent is UCallExpression && parent.methodName in NOT_SHOWN_CALLS) return true
            if (parent is UCallExpression && parent.receiverType?.canonicalText in NOT_SHOWN_RECEIVERS) return true
            parent = parent.uastParent
        }
        return false
    }

    /**
     * Inside a declaration (or file) marked `@Untranslated`. A Kotlin property's annotation sits on the property, which
     * UAST's field doesn't carry, so the property's own annotations are read too.
     */
    private fun isUntranslated(node: UElement): Boolean {
        var at: UElement? = node
        while (at != null) {
            if (at is UAnnotated &&
                at.uAnnotations.any { it.qualifiedName?.endsWith(UNTRANSLATED) == true }
            ) {
                return true
            }
            val property = at.sourcePsi as? KtProperty
            if (property != null && property.annotationEntries.any { it.shortName?.asString() == UNTRANSLATED }) {
                return true
            }
            at = at.uastParent
        }
        return false
    }

    companion object {
        private const val DEMO = "com.suhel.llamabro.demo"
        private const val UNTRANSLATED = "Untranslated"
        private const val PREVIEW = 40
        private const val PRIORITY = 6

        /** A word, a space, a word: "Try again", "is using more memory". */
        private val WORDS = Regex("""\p{L}{2,}\s+\p{L}""")

        /** One capitalised word, alone: "Settings", "Glass". */
        private val CAPITALISED = Regex("""\p{Lu}\p{Ll}+[.!?:]?""")

        /** The gallery's samples and the benchmark build's seeding frame pictures and data, not screens. */
        private val EXEMPT_PACKAGES = listOf("$DEMO.designsystem.samples", "$DEMO.benchmark")

        /** Previews and their made-up data frame pictures. */
        private val EXEMPT_FILES =
            listOf(Regex(".*Previews?\\.kt"), Regex(".*PreviewData\\.kt"), Regex("PreviewSupport\\.kt"))

        /** Calls whose text nobody reads in the app: logs, checks, traces, test tags, patterns. */
        private val NOT_SHOWN_CALLS =
            setOf(
                "d",
                "i",
                "w",
                "e",
                "v",
                "wtf", // Log
                "require",
                "requireNotNull",
                "check",
                "checkNotNull",
                "error",
                "assert",
                "trace",
                "beginSection",
                "traceAsync",
                "testTag",
                "Regex",
                "toRegex",
                "Exception",
                "IllegalStateException",
                "IllegalArgumentException",
                "IOException",
                "UnsupportedOperationException",
            )

        private val NOT_SHOWN_RECEIVERS = setOf("android.util.Log")

        private val IMPLEMENTATION = Implementation(HardcodedTextDetector::class.java, Scope.JAVA_FILE_SCOPE)

        val ISSUE =
            Issue.create(
                "DemoHardcodedText",
                "Words the person reads come from string resources",
                "The demo is translated (D264): text on screen, in notifications and read by a screen reader is a " +
                    "string resource (or a UiText that names one), so every language shows it. Text that is not the " +
                    "app's to translate (a prompt the model reads, an API term, a licence) sits in a declaration " +
                    "marked `@Untranslated` with its reason.",
                Category.I18N,
                PRIORITY,
                Severity.ERROR,
                IMPLEMENTATION,
            )
    }
}
