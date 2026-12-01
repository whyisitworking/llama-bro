package com.suhel.llamabro.demo.designsystem.foundation

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.suhel.llamabro.demo.designsystem.R

/** The weights the sans has an entry for: the ladder is 400, 500 and 600 (D180). A sans role uses one of these. */
internal val SansWeights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold)

/** The weights the serif has an entry for: the same ladder as the sans (D180). */
internal val SerifWeights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold)

/**
 * Source Serif 4 (SIL OFL, res/raw/source_serif_4_ofl.txt) for the two hero roles, a card's name, the sidebar's
 * title and a reply's running text (D150); [Figtree] for the rest. Google ships it as one variable font, so Regular,
 * Medium and SemiBold are three weights of the same file.
 */
@OptIn(ExperimentalTextApi::class)
private fun sourceSerif(opticalSize: TextUnit?): FontFamily =
    FontFamily(
        // each weight its own instance of the variable font, never a synthesised bold
        SerifWeights.map { weight ->
            val axes =
                listOfNotNull(FontVariation.weight(weight.weight), opticalSize?.let { FontVariation.opticalSizing(it) })
            Font(R.font.source_serif_4, weight, variationSettings = FontVariation.Settings(*axes.toTypedArray()))
        },
    )

/** The serif at its default optical size: the hero roles, a card's name, the sidebar's title. */
private val SourceSerif = sourceSerif(null)

/**
 * The serif cut for reading at a reply's size (D150): Source Serif 4's optical-size axis at 17, its text design, with
 * sturdier hairlines and looser fit than the display cut, for minutes of reading.
 */
private val SourceSerifText = sourceSerif(17.sp)

/** The serif cut for a reply's headings (D150): the display design, finer and tighter, as headings are set. */
private val SourceSerifDisplay = sourceSerif(24.sp)

/**
 * Figtree (SIL OFL, res/raw/figtree_ofl.txt), the app's sans (D150, in place of D125's Geist): a friendly geometric
 * face, open and warm, for a calmer read. One variable font, with an entry for every weight a sans role uses (Regular,
 * Medium, SemiBold: the weight ladder, D180), so each renders at its own weight, not a synthesis.
 */
@OptIn(ExperimentalTextApi::class)
private val Figtree =
    FontFamily(
        SansWeights.map { weight ->
            Font(
                R.font.figtree,
                weight,
                variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
            )
        },
    )

/**
 * The type roles of the design system (docs/design/demo-app.md, section 8.2): Material 3's scale (size, line height,
 * tracking from `TypeScaleTokens`) in Figtree (D150), the serif where D48 and D150 say. A screen names a role and
 * never a size, a weight or a tracking: a role carries all of them, so the same kind of text is the same everywhere.
 *
 * The weight ladder (D180) has three rungs, 400 Regular for reading, 500 Medium for a label or a row's title, 600
 * SemiBold for a title or a heading, and every face has an entry for each, so none is synthesised.
 *
 * | Role | Size / line | Weight | Face |
 * |---|---|---|---|
 * | [displayHero] | 28 / 36 | Medium | serif |
 * | [sheetTitle] | 22 / 28 | SemiBold | serif |
 * | [sidebarTitle] | 22 / 28 | Regular | serif |
 * | [screenTitle] | 18 / 24 | SemiBold | sans |
 * | [title] | 16 / 24 | Medium | sans |
 * | [rowLine] | 15 / 20 | Medium | sans |
 * | [quietLabel] | 13 / 20 | Medium | sans, no tracking |
 * | [label] | 14 / 20 | Medium | sans |
 * | [labelSmall] | 12 / 16 | Medium | sans |
 * | [body], [voiceCaption] | 16 / 24, 22 / 28 | Regular | sans |
 * | [bodyMedium], [bodySmall], [pageBody] | 14 / 20, 12 / 16, 13 / 24 | Regular | sans |
 * | [glance] | 64 / 72 | SemiBold | sans |
 * | [glanceLarge] | 96 / 104 | SemiBold | sans |
 * | [tableHeader] | 16 / 24 | SemiBold | sans |
 * | [code] | 14 / 20 | Regular | monospace |
 *
 * A reply (D181), on GitHub's heading ladder over the 17 sp text, headings in the display cut of the serif:
 *
 * | Role | Size / line | Weight | Face |
 * |---|---|---|---|
 * | [replyBody] | 17 / 28 | Regular | serif (text cut) |
 * | [replyH1] / [replyH2] / [replyH3] | 28 / 36, 24 / 32, 21 / 28 | SemiBold | serif (display cut) |
 * | [replyH4] / [replyH5] / [replyH6] | 17 / 28, 15 / 24, 14 / 20 | SemiBold | serif (text cut) |
 */
object DemoType {
    val displayHero =
        TextStyle(
            fontFamily = SourceSerif,
            fontWeight = FontWeight.Medium,
            fontSize = 28.sp,
            lineHeight = 36.sp,
            letterSpacing = 0.sp,
        )
    val sheetTitle =
        TextStyle(
            fontFamily = SourceSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            letterSpacing = 0.sp,
        )

    /** A top bar's title: 18 sp (D150), smaller than Material's 22, so the name sits quietly in its floating pill. */
    val screenTitle = sans(FontWeight.SemiBold, size = 18, line = 24, tracking = 0.0)
    val title = sans(FontWeight.Medium, size = 16, line = 24, tracking = 0.2)
    val body = sans(FontWeight.Normal, size = 16, line = 24, tracking = 0.5)

    /**
     * A reply's running text in the serif (D150): a step larger than [body] on a generous line, so a long answer reads
     * like a well-set page while the controls around it stay in the sans.
     */
    val replyBody =
        TextStyle(
            fontFamily = SourceSerifText,
            fontWeight = FontWeight.Normal,
            fontSize = 17.sp,
            lineHeight = 28.sp,
            letterSpacing = 0.sp,
        )

    /*
     * A reply's headings (D180, D181), GitHub's ladder (1em text, h1 2em, h2 1.5em, h3 1.25em, h4 1em, h5 .875em, h6
     * .85em) on the 17 sp text, all SemiBold (600): H1 to H3 in the serif's display cut, H4 to H6 in its text cut.
     * Light on a dark ground reads heavier, so no level goes past SemiBold.
     */

    /** A reply's H1: 2em is 34 sp, capped at the largest reading role ([displayHero]) for a 360 dp column. */
    val replyH1 = serifHeading(FontWeight.SemiBold, size = 28, line = 36)

    /** A reply's H2: 1.5em is 25.5 sp, set at 24. */
    val replyH2 = serifHeading(FontWeight.SemiBold, size = 24, line = 32)

    /** A reply's H3: 1.25em is 21.25 sp, set at 21. */
    val replyH3 = serifHeading(FontWeight.SemiBold, size = 21, line = 28)

    /** A reply's H4: the text's size, one rung heavier than it. */
    val replyH4 = replyBody.copy(fontWeight = FontWeight.SemiBold)

    /** A reply's H5: .875em is 14.9 sp, set at 15. */
    val replyH5 = replyBody.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 24.sp)

    /** A reply's H6 (drawn muted): .85em is 14.45 sp, set at 14. */
    val replyH6 = replyBody.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp)

    /** A footnote's number in a reply: raised and small. */
    val replyRaised = SpanStyle(fontSize = 0.7.em, baselineShift = BaselineShift.Superscript)

    /** A run of inline code in a reply: the monospace at 85% of the text around it (GitHub's). */
    val replyInlineCode = SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.85.em)

    val bodyMedium = sans(FontWeight.Normal, size = 14, line = 20, tracking = 0.2)
    val bodySmall = sans(FontWeight.Normal, size = 12, line = 16, tracking = 0.4)
    val label = sans(FontWeight.Medium, size = 14, line = 20, tracking = 0.1)
    val labelSmall = sans(FontWeight.Medium, size = 12, line = 16, tracking = 0.5)

    /**
     * The app's name at the head of the sidebar (D126): [sheetTitle]'s size in Regular, its serif, so
     * it names the place without the weight of a title.
     */
    val sidebarTitle =
        TextStyle(
            fontFamily = SourceSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            letterSpacing = 0.sp,
        )

    /**
     * A one-line row of a long list, the sidebar's chats and places (D126): a step under [body], so a run of titles
     * reads as a list rather than as a column of headings.
     */
    val rowLine = sans(FontWeight.Medium, size = 15, line = 20, tracking = 0.1)

    /** A quiet section label in sentence case ("On this phone"), a model page's headings and "About": no tracking. */
    val quietLabel = sans(FontWeight.Medium, size = 13, line = 20, tracking = 0.0)

    /** A model's page under its card: small and airy, so the app's own lines read first (D123). */
    val pageBody = sans(FontWeight.Normal, size = 13, line = 24, tracking = 0.2)

    /**
     * The reply's caption in voice mode (D100): a step over [screenTitle] in Regular, a long caption read at arm's
     * length without the weight of a title. Chosen; Material has no role for live captions.
     */
    val voiceCaption = sans(FontWeight.Normal, size = 22, line = 28, tracking = 0.0)

    /**
     * A number read across a desk, the pairing code: SemiBold as the key figure, on the sans's digits. Chosen; the
     * scale's next step down is [displayHero] at 28 sp, too small to read across a desk.
     */
    val glance = sans(FontWeight.SemiBold, size = 64, line = 72, tracking = 0.0)

    /**
     * The docked view's speed, read across a room: [glance] half as large again, the scale's largest role. The
     * view draws a figure too wide for its place smaller, so the line height is relative and shrinks with it.
     */
    val glanceLarge =
        sans(FontWeight.SemiBold, size = 96, line = 104, tracking = 0.0).copy(lineHeight = (104f / 96f).em)

    /** A table's header cells in a reply: [title]'s size, one rung heavier (GitHub's 600). */
    val tableHeader = sans(FontWeight.SemiBold, size = 16, line = 24, tracking = 0.2)

    /** A reply's thoughts when opened: [bodyMedium] in italics. */
    val thought = bodyMedium.copy(fontStyle = FontStyle.Italic)

    /** Code blocks and inline code: the system monospace at the [bodyMedium] size. */
    val code =
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.2.sp,
        )

    private fun serifHeading(weight: FontWeight, size: Int, line: Int) =
        TextStyle(
            fontFamily = SourceSerifDisplay,
            fontWeight = weight,
            fontSize = size.sp,
            lineHeight = line.sp,
            letterSpacing = 0.sp,
        )

    private fun sans(weight: FontWeight, size: Int, line: Int, tracking: Double) =
        TextStyle(
            fontFamily = Figtree,
            fontWeight = weight,
            fontSize = size.sp,
            lineHeight = line.sp,
            letterSpacing = tracking.sp,
        )
}

/**
 * Lengths in sp: they grow with the text they hold, so they are not in [DemoSize] (the model sheet's
 * [com.suhel.llamabro.demo.designsystem.patterns.models.QuantRow]).
 */
object DemoMeasure {
    /** The quantisation table's size column. */
    val quantSizeColumn = 68.sp

    /** The quantisation table's fit column. */
    val quantFitColumn = 96.sp

    /** A stacked quant row's line. */
    val quantStackedLine = 18.sp
}
