package com.suhel.llamabro.demo.designsystem.foundation

/**
 * The opacities that mean something (D179). Animation curves (the typing dots, the glow, the glass press) stay local
 * to what draws them, named there; only an opacity a reader learns belongs here.
 */
object DemoAlpha {
    /**
     * What a thing that can't be used is drawn at, wherever it appears (a disabled button, a size already on the
     * phone): Material's disabled content opacity.
     */
    const val DISABLED = 0.38f

    /** The sheet scrim in the light theme. */
    const val SCRIM_LIGHT = 0.30f

    /** The sheet scrim in the dark theme. */
    const val SCRIM_DARK = 0.50f

    /** A control drawn on a photo (the ✕ on an attached picture). */
    const val PHOTO_SCRIM = 0.60f

    /**
     * Inline code's tint: the ink at this share, laid over whatever is under the text, so the code stays marked on a
     * tinted ground too (a table's shaded row), as GitHub's translucent code tint does.
     */
    const val CODE_TINT = 0.07f

    /**
     * A table's shaded row: the ink at this share (light, dark) over the surface the table sits on, so it stays one
     * step off a reply bubble's raised surface and the page alike, never a recess.
     */
    const val ZEBRA_LIGHT = 0.035f
    const val ZEBRA_DARK = 0.03f
}
