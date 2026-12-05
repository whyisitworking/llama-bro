package com.suhel.llamabro.demo.ui.models

import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.patterns.models.FitLevel
import com.suhel.llamabro.demo.models.FitLabel
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.uiText

/** The word a fit label shows (demo design §8.6). */
fun FitLabel.text(): UiText =
    uiText(
        when (this) {
            FitLabel.RunsGreat -> R.string.models_fit_runs_great
            FitLabel.RunsWell -> R.string.models_fit_runs_well
            FitLabel.SlowHere -> R.string.models_fit_slow_here
            FitLabel.TooBig -> R.string.models_fit_too_big
        },
    )

/** The pace figure a row shows for this label. */
fun FitLabel.level(): FitLevel =
    when (this) {
        FitLabel.RunsGreat -> FitLevel.Great
        FitLabel.RunsWell -> FitLevel.Well
        FitLabel.SlowHere -> FitLevel.Slow
        FitLabel.TooBig -> FitLevel.TooBig
    }
