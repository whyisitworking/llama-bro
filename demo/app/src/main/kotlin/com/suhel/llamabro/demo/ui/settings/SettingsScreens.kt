package com.suhel.llamabro.demo.ui.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.designsystem.components.AskInPlace
import com.suhel.llamabro.demo.designsystem.components.ChoiceRow
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.LinkUnder
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.PageIntro
import com.suhel.llamabro.demo.designsystem.components.RowDeleteAction
import com.suhel.llamabro.demo.designsystem.components.RowQuestion
import com.suhel.llamabro.demo.designsystem.components.SecretField
import com.suhel.llamabro.demo.designsystem.components.SegmentedButton
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TextArea
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.layout.Inline
import com.suhel.llamabro.demo.designsystem.layout.PageActionBar
import com.suhel.llamabro.demo.designsystem.layout.Screen
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.designsystem.layout.Stack
import com.suhel.llamabro.demo.designsystem.patterns.settings.LayoutKind
import com.suhel.llamabro.demo.designsystem.patterns.settings.LayoutPreviewCard
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.ui.mode
import com.suhel.llamabro.hub.HfModel

/**
 * A settings screen: a floating top bar with Back over its body, whose parts are a section apart on the gutter, and an
 * optional [bottomBar] floating over its bottom.
 */
@Composable
fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    bottomBar: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Screen(
        topBar = {
            TopBar(title, onBack)
        },
        modifier = modifier,
        bottomBar = bottomBar,
        content = content,
    )
}

@Composable
fun AppearanceScreen(viewModel: SettingsViewModel, onBack: () -> Unit, onGlass: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AppearanceContent(state.layout, state.theme.mode(), viewModel::setLayout, viewModel::setTheme, onBack, onGlass)
}

/** The layout choice (two small pictures of the two layouts), the theme switch, and the way to the glass (D152). */
@Composable
fun AppearanceContent(
    layout: AppLayout,
    theme: ThemeMode,
    onLayout: (AppLayout) -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onBack: () -> Unit,
    onGlass: () -> Unit,
) {
    SettingsPage(stringResource(R.string.settings_appearance), onBack) {
        Section(stringResource(R.string.settings_layout)) {
            Inline(DemoSpacing.item, Modifier.fillMaxWidth()) {
                LayoutPreviewCard(
                    LayoutKind.Sidebar,
                    stringResource(AppLayout.Sidebar.title),
                    stringResource(R.string.settings_layout_sidebar_about),
                    layout == AppLayout.Sidebar,
                    onClick = { onLayout(AppLayout.Sidebar) },
                    modifier = Modifier.weight(1f).testTag("layout_sidebar"),
                )
                LayoutPreviewCard(
                    LayoutKind.ChatList,
                    stringResource(AppLayout.ChatList.title),
                    stringResource(R.string.settings_layout_chat_list_about),
                    layout == AppLayout.ChatList,
                    onClick = { onLayout(AppLayout.ChatList) },
                    modifier = Modifier.weight(1f).testTag("layout_chat_list"),
                )
            }
        }
        Section(stringResource(R.string.settings_theme)) {
            val modes = ThemeMode.entries
            SegmentedButton(
                modes.map { stringResource(it.title) },
                modes.indexOf(theme),
                { onTheme(modes[it]) },
                Modifier.fillMaxWidth().testTag("theme_switch"),
            )
        }
        // the row says "Glass" itself, so it has no label over it
        GroupedList {
            row {
                ListRow(
                    stringResource(R.string.common_glass),
                    subtitle = stringResource(R.string.settings_glass_about),
                    chevron = true,
                    onClick = onGlass,
                    modifier = Modifier.testTag("appearance_glass"),
                )
            }
        }
    }
}

@get:StringRes
internal val AppLayout.title: Int
    get() =
        when (this) {
            AppLayout.Sidebar -> R.string.settings_layout_sidebar
            AppLayout.ChatList -> R.string.settings_layout_chat_list
        }

/** The theme as the switch names it; System follows the phone's own setting. */
@get:StringRes
internal val ThemeMode.title: Int
    get() =
        when (this) {
            ThemeMode.System -> R.string.settings_theme_system
            ThemeMode.Light -> R.string.settings_theme_light
            ThemeMode.Dark -> R.string.settings_theme_dark
        }

@Composable
fun InstructionsScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var about by rememberSaveable(state.instructionsAbout) { mutableStateOf(state.instructionsAbout) }
    var style by rememberSaveable(state.instructionsStyle) { mutableStateOf(state.instructionsStyle) }
    InstructionsContent(
        about,
        style,
        { about = it },
        { style = it },
        changed = about != state.instructionsAbout || style != state.instructionsStyle,
        onSave = {
            viewModel.saveInstructions(about, style)
            onBack()
        },
        onBack = onBack,
    )
}

/** What every chat should know about the user, and how replies should sound. Save is off until that has [changed]. */
@Composable
fun InstructionsContent(
    about: String,
    style: String,
    onAbout: (String) -> Unit,
    onStyle: (String) -> Unit,
    changed: Boolean,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    SettingsPage(
        stringResource(R.string.settings_custom_instructions),
        onBack,
        bottomBar = {
            PageActionBar(stringResource(R.string.common_save), onSave, enabled = changed, tag = "instructions_save")
        },
    ) {
        Section(stringResource(R.string.settings_about_me)) {
            TextArea(
                about,
                onAbout,
                stringResource(R.string.settings_about_me_hint),
                Modifier.fillMaxWidth().testTag("instructions_about"),
            )
        }
        Section(stringResource(R.string.settings_how_to_answer)) {
            TextArea(
                style,
                onStyle,
                stringResource(R.string.settings_how_to_answer_hint),
                Modifier.fillMaxWidth().testTag("instructions_style"),
            )
        }
    }
}

@Composable
fun DefaultModelScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val state by viewModel.defaultModel.collectAsStateWithLifecycle()
    DefaultModelContent(state, viewModel::pinDefault, onBack)
}

/** What Settings › Default model shows: the model [pinned], null for the one used last, and the chat models here. */
data class DefaultModelState(val pinned: String?, val onPhone: List<LibraryModel>) {
    /** The pinned model when it isn't on the phone: a new chat still starts on it. */
    val missing: HfModel? =
        pinned
            ?.let { runCatching { HfModel.parse(it) }.getOrNull() }
            ?.takeIf { key -> onPhone.none { it.key == key } }
}

/**
 * "Last used", then every chat model on the phone; the pinned one is ticked. One that has gone stays the chosen row,
 * off and marked so, and another can be picked, as for a chip (D223). [state] is null until it is read.
 */
@Composable
fun DefaultModelContent(state: DefaultModelState?, onPin: (String?) -> Unit, onBack: () -> Unit) {
    SettingsPage(stringResource(R.string.settings_default_model), onBack) {
        if (state == null) return@SettingsPage
        Section(stringResource(R.string.common_automatic)) {
            GroupedList(Modifier.selectableGroup(), DividerInset.Choice) {
                row {
                    ChoiceRow(
                        stringResource(R.string.settings_last_used),
                        selected = state.pinned == null,
                        onClick = { onPin(null) },
                        subtitle = stringResource(R.string.settings_last_used_about),
                    )
                }
            }
        }
        // it is in neither section, so its card has no label over it
        state.missing?.let { missing ->
            GroupedList(Modifier.selectableGroup(), DividerInset.Choice) {
                row {
                    ChoiceRow(
                        Names.of(missing),
                        selected = true,
                        onClick = {},
                        subtitle = NOT_ON_PHONE.resolve(),
                        enabled = false,
                    )
                }
            }
        }
        if (state.onPhone.isNotEmpty()) {
            Section(stringResource(R.string.common_on_this_phone)) {
                GroupedList(Modifier.selectableGroup(), DividerInset.Choice) {
                    for (model in state.onPhone) {
                        row {
                            ChoiceRow(
                                model.name,
                                selected = state.pinned == model.key.toString(),
                                onClick = { onPin(model.key.toString()) },
                                // the one size, the file and its image reader (models-page design §7)
                                subtitle = Format.sizeText(model.totalBytes).resolve(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TokenScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val hasToken by viewModel.hasToken.collectAsStateWithLifecycle()
    val failure by viewModel.tokenFailure.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var removing by rememberSaveable { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    // Back withdraws the question before it leaves the page
    BackHandler(enabled = removing) { removing = false }
    TokenContent(
        hasToken,
        text,
        { text = it },
        onSave = { viewModel.saveToken(text) { text = "" } },
        removing = removing,
        onAskRemove = { removing = it },
        onRemove = {
            removing = false
            viewModel.removeToken()
        },
        onGetToken = { openTokenPage(uri) },
        onBack = onBack,
        failure = failure,
        onDismissFailure = viewModel::dismissTokenFailure,
    )
}

/** Where a person makes and manages their tokens (https://huggingface.co/docs/hub/security-tokens). */
internal const val TOKEN_PAGE = "https://huggingface.co/settings/tokens"

/** Opens [TOKEN_PAGE] outside the app; on a phone with nothing to open it, the tap does nothing. */
private fun openTokenPage(uri: UriHandler) {
    try {
        uri.openUri(TOKEN_PAGE)
    } catch (_: IllegalArgumentException) {
        Unit // no browser: the page stays as it was
    }
}

/**
 * Where the user pastes a Hugging Face token, with the way to get one ([onGetToken]); a saved one is never shown
 * again, only that it exists. While [removing], its row is the question [onRemove] answers;
 * [onAskRemove] opens it (true) and cancels it (false).
 */
@Composable
fun TokenContent(
    hasToken: Boolean,
    text: String,
    onText: (String) -> Unit,
    onSave: () -> Unit,
    removing: Boolean,
    onAskRemove: (Boolean) -> Unit,
    onRemove: () -> Unit,
    onGetToken: () -> Unit,
    onBack: () -> Unit,
    failure: TokenFailure? = null,
    onDismissFailure: () -> Unit = {},
) {
    SettingsPage(
        stringResource(R.string.settings_hugging_face_token),
        onBack,
        bottomBar = {
            PageActionBar(stringResource(R.string.common_save), onSave, enabled = text.isNotBlank(), tag = "token_save")
        },
    ) {
        Stack(DemoSpacing.item) {
            PageIntro(stringResource(R.string.settings_token_intro))
            SecretField(
                text,
                onText,
                stringResource(R.string.settings_paste_your_token),
                Modifier.fillMaxWidth().testTag("token_field"),
            )
            // under the field, which keeps what was typed (rule 22)
            failure?.let {
                Notice(
                    stringResource(R.string.common_try_again_sentence),
                    Modifier.testTag("token_failure"),
                    inset = false,
                    lead =
                        stringResource(
                            if (it == TokenFailure.Save) {
                                R.string.settings_token_not_saved
                            } else {
                                R.string.settings_token_not_removed
                            },
                        ),
                    onClose = onDismissFailure,
                )
            }
            LinkUnder(
                TextAction(stringResource(R.string.settings_get_a_token), onGetToken),
                Modifier.testTag("token_get"),
                inset = false,
            )
        }
        if (hasToken) SavedToken(removing, onAskRemove, onRemove)
    }
}

/** The saved token's row, whose bin asks in its place. */
@Composable
private fun SavedToken(removing: Boolean, onAskRemove: (Boolean) -> Unit, onRemove: () -> Unit) {
    val question =
        RowQuestion(
            stringResource(R.string.settings_remove_token_question),
            TextAction(stringResource(R.string.common_remove), onRemove),
            onCancel = { onAskRemove(false) },
            detail = stringResource(R.string.settings_remove_token_detail),
        )
    GroupedList {
        row {
            AskInPlace(question.takeIf { removing }) {
                ListRow(
                    stringResource(R.string.common_a_token_is_saved),
                    Modifier.testTag("token_saved"),
                    subtitle = stringResource(R.string.settings_saved_privately),
                    control = {
                        RowDeleteAction(
                            stringResource(R.string.settings_remove_token),
                            { onAskRemove(true) },
                            Modifier.testTag("token_remove"),
                        )
                    },
                )
            }
        }
    }
}
