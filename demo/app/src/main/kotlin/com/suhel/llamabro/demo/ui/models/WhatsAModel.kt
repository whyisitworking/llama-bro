package com.suhel.llamabro.demo.ui.models

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.DemoDialog
import com.suhel.llamabro.demo.designsystem.components.DialogCard
import com.suhel.llamabro.demo.designsystem.patterns.models.FitKey
import com.suhel.llamabro.demo.designsystem.patterns.models.FitLevel
import com.suhel.llamabro.demo.models.FitLabel
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.ui.preview.DemoPreviews
import com.suhel.llamabro.demo.ui.preview.PreviewFrame

/** The five fit symbols in their order, each with the words the card's header says (models-page design §6). */
internal val fitKey: List<Pair<FitLevel, UiText>> =
    FitLabel.entries.map { it.level() to it.text() } + (FitLevel.CantChat to cantChat)

/** [fitKey], in the phone's language. */
@Composable
private fun fitKeyWords(): List<Pair<FitLevel, String>> = fitKey.map { (level, words) -> level to words.resolve() }

/**
 * The two plain lines behind "What's a model?", not a tutorial, then the five fit symbols with their words: the rows
 * show the symbols alone (D123), so they are taught where the newcomer asks.
 */
@Composable
fun WhatsAModelDialog(onDismiss: () -> Unit) {
    DemoDialog(
        title = stringResource(R.string.models_whats_a_model),
        text = stringResource(R.string.models_whats_a_model_text),
        confirmLabel = stringResource(R.string.models_got_it),
        onConfirm = onDismiss,
        onDismiss = onDismiss,
    ) {
        FitKey(fitKeyWords())
    }
}

@DemoPreviews
@Composable
internal fun WhatsAModelPreview() {
    PreviewFrame {
        DialogCard(
            stringResource(R.string.models_whats_a_model),
            stringResource(R.string.models_whats_a_model_text),
            stringResource(R.string.models_got_it),
            {},
            {},
        ) { FitKey(fitKeyWords()) }
    }
}
