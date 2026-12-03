package com.suhel.llamabro.demo.designsystem.foundation

import androidx.compose.ui.unit.dp

/**
 * The size scale: every height, width and icon size a component uses, so related elements rank the same way on every
 * screen (docs/design/demo-app.md, section 8.6). Heights follow Material 3: a 48 dp touch target, 40 dp controls,
 * 48 dp buttons, 56 dp fields, 48 (dense), 56 and 72 dp list rows, a 64 dp top bar and an 80 dp navigation bar. Icons
 * come in two sizes: [icon] for actions and leading icons, [iconSmall] for marks inside text (a chevron, a check, a
 * remove cross).
 */
object DemoSize {
    /** An action or a leading icon. */
    val icon = 24.dp

    /** A mark inside a line of text, or on a thumbnail: one size for every small glyph. */
    val iconSmall = 18.dp

    /**
     * A close or a delete glyph's drawing sits 5 dp inside its [icon] box (both Material paths span 5 to 19 of 24).
     * Trailing controls line up by what is drawn, so an icon button's box ends 7 dp from the card while a text
     * action's ends 16 dp from it (D218).
     */
    val trailingGlyphInset = 5.dp

    /** As [trailingGlyphInset], for the copy glyph, whose drawing spans 2 to 21 of 24. */
    val copyGlyphInset = 3.dp

    /** As [trailingGlyphInset], for the fold's chevron, whose drawing spans 6 to 18 of 24, pointing up or down. */
    val foldGlyphInset = 6.dp

    /** The progress ring in a row's [icon]-sized leading slot, centred in it (D218). */
    val rowRing = 20.dp

    /**
     * A model's fit symbol: one box and one visual weight for all five figures (models-screen design). It grows with
     * the font up to [fitSymbolMax], so at large font it still reads beside the name.
     */
    val fitSymbol = 20.dp
    val fitSymbolMax = 32.dp

    /**
     * A capability or fact icon on a model row's quiet line, as tall as its small text (D254); it grows with the font
     * up to [capabilityIconMax].
     */
    val capabilityIcon = 14.dp
    val capabilityIconMax = 21.dp

    /**
     * Every button, primary or quiet, bordered or not: one touch target tall, so a pinned foot of
     * 64 dp holds one with 8 dp above and below.
     */
    val button = 48.dp

    /** The minimum touch target of anything tappable (Material, WCAG 2.5.8). */
    val target = 48.dp

    /** A compact control: an icon button's circle, a bordered button, an avatar. */
    val control = 40.dp

    /**
     * A circle of the message bar's button row (+, Think, send) and its glyph (D73): smaller than [control] so the
     * filled send reads lighter, still centred in a [target].
     */
    val barCircle = 36.dp
    val barGlyph = 20.dp

    /**
     * How far a finger that holds the message bar's mic slides to the start to cancel the recording, and how far above
     * the mic's centre the lock is drawn and reached (D192). Chosen: the cancel, which can't be undone, is the longer
     * slide, and the lock's near edge clears a one-line bar by the gap between things that float. A touch at the
     * top of the mic's target is still 56 dp from it, so a finger that only drifts doesn't reach it.
     */
    val slideToCancel = 120.dp
    val slideToLock = 80.dp

    /** A text field, a primary button, a one-line list row. */
    val field = 56.dp

    /** A two-line list row. */
    val rowTwoLine = 72.dp

    /** The top app bar. */
    val topBar = 64.dp

    /** The bottom navigation bar, and its selected tab's indicator (Material's 64 x 32 dp pill). */
    val navBar = 80.dp
    val navIndicatorWidth = 64.dp
    val navIndicatorHeight = 32.dp

    /** An attached picture's thumbnail. */
    val thumbnail = 64.dp

    /** A picture in a message: 4:3. */
    val messageImageWidth = 168.dp

    /** The widest a document's chip is. */
    val documentChipWidth = 280.dp
    val messageImageHeight = 126.dp

    /** The colours under the Glass page's sample. */
    val glassColoursHeight = 120.dp

    /** The brand mark in an empty state. */
    val markEmpty = 72.dp

    /** A starter chip (Material's 32 dp chip). */
    val chip = 32.dp

    /** The remove control on an attached picture: a scrim circle the size of an icon. */
    val badge = 24.dp

    /** A tag (a quant name, a "Recommended" badge): one line of small text in a pill. */
    val tag = 20.dp

    /** A download's ring, and its stroke. */
    val ring = 28.dp
    val ringStroke = 3.5.dp

    /**
     * The download panel's ring drawn around its Pause / Resume / Try again glyph (models-page design §4.5), centred in
     * a [target]: [panelRing] with a [panelGlyph] in the card's 64 dp foot, [panelRingCompact] with a
     * [panelGlyphCompact] on a model row, where the panel is one target tall.
     */
    val panelRing = 40.dp
    val panelGlyph = 20.dp
    val panelRingCompact = 34.dp
    val panelGlyphCompact = 16.dp

    /** Progress tracks: a thin line under a title, a download bar. */
    val trackThin = 2.dp
    val track = 4.dp

    /** A typing dot: three of them stand in for a reply until its first word. */
    val dot = 6.dp

    /** A markdown list's bullet: a disc, a ring or a square by depth, drawn rather than a glyph (D74). */
    val bullet = 6.dp

    /**
     * A voice message's level bars (D76): each bar [levelBar] wide with [levelGap] between, at most [levelHeight] tall
     * (one line of body text, so recording keeps the bar's height), and a sent clip's bars [voiceWaveWidth] across.
     */
    val levelBar = 3.dp
    val levelGap = 2.dp
    val levelHeight = 24.dp
    val voiceWaveWidth = 136.dp

    /**
     * Voice mode (D100, D191): the logo at the voice view's size, the voice view's mic and its glyph, and the window
     * height under which the logo sits beside the words.
     * Chosen: the logo leads the view as the hero logo leads the first run (D161), the mic is Material's large
     * floating button rounded to a circle, and a landscape phone is about 330 dp tall after its bars where the
     * portrait column needs about 470 dp before any words.
     */
    val logoVoice = 152.dp
    val talkButton = 80.dp
    val talkGlyph = 32.dp
    val voiceTwoPaneHeight = 480.dp

    /**
     * How far content fades at the end of a scroll that has more beyond it (a wide table, a sheet's page, a long
     * dialog): enough to read as "continues", not to hide a line.
     */
    val edgeFade = 24.dp

    /** A divider and an outline. */
    val hairline = 1.dp

    /** How much of a reply's last line fades while it is written (D253): about a word. */
    val fadeEnd = 32.dp

    /** How far below its place a message just sent starts its rise (D253). */
    val rise = 12.dp

    /** Between a model row's fact icon and its number, closer than two facts, so each reads as one (D251). */
    val factGap = 2.dp

    /**
     * The "this is chosen" outline (D125, narrowed by D183), in the accent on the chosen thing's own shape: a picture
     * card's (a layout choice). A radio mark's ring is drawn at this width too; every other choice is filled.
     */
    val selectedStroke = 2.dp

    /** A choice's radio mark (Material's 20 dp circle) and the dot inside it when chosen. */
    val radioMark = 20.dp
    val radioDot = 10.dp

    /** A sheet's drag handle. */
    val handleWidth = 32.dp
    val handleHeight = 4.dp

    /** The small drawing of an app layout in Settings › Appearance: a canvas, a dot, and lines of text. */
    object LayoutDrawing {
        val height = 120.dp
        val dot = 18.dp
        val avatar = 12.dp
        val line = 6.dp
        val lineGap = 8.dp
    }

    /** The widest a reading column grows on a tablet (D48). */
    val contentMaxWidth = 640.dp

    /** A navigation drawer and the sidebar. */
    val drawerWidth = 320.dp

    /** The tallest an expandable sheet (a model's card) opens before its content is pulled up to full screen. */
    val sheetCompactHeight = 560.dp

    /**
     * How far above a list's resting top the blur under a floating header (a search field) starts to ease out (D222).
     * Nearer, the blur there is wide enough to reach the list's first line at rest and streaks it upward; farther, a
     * line just under the header shows sharp.
     */
    val headerFade = 36.dp

    /**
     * An expandable sheet's pinned foot, at least (models-page design §4): one [button] with 8 dp above and below, so
     * nothing above it moves when its action changes.
     */
    val sheetFoot = 64.dp
}
