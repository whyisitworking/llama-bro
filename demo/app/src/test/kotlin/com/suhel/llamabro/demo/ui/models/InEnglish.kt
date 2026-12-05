package com.suhel.llamabro.demo.ui.models

import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.english

// The Models area's values as the English build words them, so a test can still compare them with English (D264).

/** The panel this line draws, in English. */
val DownloadLine.inEnglish: DownloadView get() = DownloadView(stage, quant, fraction, text { it.english })

/** This foot with its words in English: a Get's lead and time. */
val CardFoot.inEnglish: CardFoot
    get() = if (this is CardFoot.Get) copy(lead = lead.english.asUiText(), time = time?.english?.asUiText()) else this

/** This problem with its words in English. */
val Problem.inEnglish: Problem get() = Problem(lead.english.asUiText(), text.english.asUiText())

/** This question with its words in English. */
val CancelQuestion.inEnglish: CancelQuestion get() = copy(detail = detail.english.asUiText())

/** A foot's Get with English words, as [inEnglish] gives them. */
fun get(enabled: Boolean, time: String? = null) = CardFoot.Get("Download".asUiText(), enabled, time?.asUiText())
