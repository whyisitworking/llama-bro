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
}
