package com.suhel.llamabro.demo.ui.server

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.Choice
import com.suhel.llamabro.demo.designsystem.components.ChoiceChips
import com.suhel.llamabro.demo.designsystem.components.ChoiceList
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.LinkUnder
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.ListRowTitle
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.PageIntro
import com.suhel.llamabro.demo.designsystem.components.QuietButton
import com.suhel.llamabro.demo.designsystem.components.QuietButtonAlign
import com.suhel.llamabro.demo.designsystem.components.RowCopyAction
import com.suhel.llamabro.demo.designsystem.components.RowValue
import com.suhel.llamabro.demo.designsystem.components.SecretField
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.components.SegmentedButton
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.components.WakeHairline
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.layout.Inline
import com.suhel.llamabro.demo.designsystem.layout.PageActionBar
import com.suhel.llamabro.demo.designsystem.layout.Screen
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.designsystem.layout.Stack
import com.suhel.llamabro.demo.designsystem.patterns.chat.CodeBlock
import com.suhel.llamabro.demo.server.ServingFailure
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.demo.ui.models.NO_CHAT_MODELS
import com.suhel.llamabro.hub.HfModel

/** What the Server page's buttons do. */
class ServerActions(
    val onChoose: (HfModel) -> Unit = {},
    val onSlots: (Int) -> Unit = {},
    val onStart: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onReveal: (Boolean) -> Unit = {},
    /** The key's field, on the page before serving starts (D249). */
    val onKey: (String) -> Unit = {},
    /** Puts the text on the clipboard, marked sensitive: most of what the page copies holds the key. */
    val onCopy: (String) -> Unit = {},
    val onGetModels: () -> Unit = {},
    val onDock: () -> Unit = {},
    val onBack: (() -> Unit)? = null,
)

/**
 * The Server page, stateful (docs/design/server.md §3): server mode's state through its view model, the clipboard,
 * the connect tab shown and the question a new key asks. [onBack] is null where the page is a tab.
 */
@Composable
fun ServerScreen(screens: Screens, onBack: (() -> Unit)?, onGetModels: () -> Unit, onDock: () -> Unit) {
    val vm = viewModel(key = "server") { screens.serverViewModel() }
    val page by vm.page.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val actions =
        remember(vm, context, onBack, onGetModels, onDock) {
            ServerActions(
                onChoose = vm::choose,
                onSlots = vm::setSlots,
                onStart = vm::start,
                onStop = vm::stop,
                onRetry = vm::retry,
                onReveal = vm::reveal,
                onKey = vm::typeKey,
                onCopy = { copySecret(context, it) },
                onGetModels = onGetModels,
                onDock = onDock,
                onBack = onBack,
            )
        }
    ServerContent(page, actions, tab, { tab = it })
    PairingQuestion(vm)
}

/** The pairing a computer asks for, over whichever page shows: the Server page or the docked view. */
@Composable
internal fun PairingQuestion(vm: ServerViewModel) {
    val approval by vm.approval.collectAsStateWithLifecycle()
    approval?.let { asked ->
        PairingDialog(asked, { vm.approvePairing(asked.request) }, { vm.denyPairing(asked.request) })
    }
}

/**
 * The Server page, stateless: the top bar and the page in its state, with Start or Stop in the bar at its foot. Nothing
 * shows before the state is read ([page] null), so no state flashes by on the way to the real one. [tab] is the
 * connect snippet shown.
 */
@Composable
fun ServerContent(
    page: ServerPage?,
    actions: ServerActions,
    tab: Int,
    onTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Screen(
        topBar = {
            TopBar(stringResource(R.string.common_server), actions.onBack)
        },
        modifier = modifier.testTag("server_page"),
        bottomBar = { page?.let { Foot(it, actions) } },
    ) {
        when (page) {
            is ServerPage.Off -> OffPage(page, actions)
            is ServerPage.Starting -> StartingPage(page)
            is ServerPage.Serving -> ServingPage(page, actions, tab, onTab)
            is ServerPage.Failed -> FailedPage(page, actions)
            null -> Unit
        }
    }
}

/** The page's one strong action, in the bar at its foot: Start serving, or Stop serving once it has begun. */
@Composable
private fun Foot(page: ServerPage, actions: ServerActions) {
    when (page) {
        is ServerPage.Off -> {
            PageActionBar(
                stringResource(R.string.server_start_serving),
                actions.onStart,
                // an empty key field makes plain why it can't (rule 12)
                enabled = page.canStart,
                tag = "server_start",
            )
        }

        is ServerPage.Starting, is ServerPage.Serving -> {
            PageActionBar(stringResource(R.string.common_stop_serving), actions.onStop, tag = "server_stop")
        }

        is ServerPage.Failed -> {
            Unit
        }
    }
}

@Composable
private fun OffPage(page: ServerPage.Off, actions: ServerActions) {
    Stack(DemoSpacing.block) {
        PageIntro(stringResource(R.string.server_intro), detail = stringResource(R.string.server_intro_detail))
    }
    Section(stringResource(R.string.server_model)) {
        if (page.models.isEmpty()) {
            Notice(
                NO_CHAT_MODELS.resolve(),
                action = TextAction(stringResource(R.string.common_get_a_model), actions.onGetModels),
            )
        } else {
            ChoiceList(
                page.models.map { Choice(it.key, it.name, it.detail.resolve()) },
                selected = page.chosen,
                onSelect = actions.onChoose,
                modifier = Modifier.testTag("server_models"),
            )
        }
    }
    Section(stringResource(R.string.server_key)) {
        SecretField(
            page.key,
            actions.onKey,
            stringResource(R.string.server_type_a_key),
            Modifier.fillMaxWidth().testTag("server_key_field"),
        )
        // under the field, which keeps what was typed (rule 22)
        if (page.keyNotSaved) {
            Notice(
                stringResource(R.string.common_try_again_sentence),
                Modifier.testTag("server_key_not_saved"),
                lead = stringResource(R.string.server_key_not_saved),
            )
        }
        SectionNote(stringResource(R.string.server_key_note))
    }
    Section(stringResource(R.string.server_requests_at_once)) {
        SegmentedButton(
            page.slotChoices.map(Int::toString),
            page.slotChoices.indexOf(page.slots),
            { actions.onSlots(page.slotChoices[it]) },
            Modifier.fillMaxWidth(),
        )
        SectionNote(stringResource(R.string.server_requests_at_once_note))
    }
}

@Composable
private fun StartingPage(page: ServerPage.Starting) {
    Section(stringResource(R.string.server_model), Modifier.testTag("server_starting")) {
        GroupedList {
            row {
                ListRow(stringResource(R.string.server_loading, page.name))
                WakeHairline(active = true, progress = page.progress)
            }
        }
    }
}

@Composable
private fun FailedPage(page: ServerPage.Failed, actions: ServerActions) {
    Stack(DemoSpacing.block, Modifier.testTag("server_failed")) {
        Notice(
            stringResource(page.cause.text),
            action = TextAction(stringResource(R.string.common_try_again), actions.onRetry),
            lead = stringResource(R.string.server_not_started),
        )
        LinkUnder(TextAction(stringResource(R.string.server_choose_another_model), actions.onStop))
    }
}

/** Why serving didn't start; the links under it say what to do, so this doesn't. */
@get:StringRes
private val ServingFailure.text: Int
    get() =
        when (this) {
            ServingFailure.NotEnoughMemory -> R.string.server_failed_memory
            ServingFailure.NotOnPhone -> R.string.server_failed_not_on_phone
            ServingFailure.LoadFailed -> R.string.server_failed_load
            ServingFailure.NoPort -> R.string.server_failed_port
            ServingFailure.Other -> R.string.server_failed_other
        }

@Composable
private fun ServingPage(page: ServerPage.Serving, actions: ServerActions, tab: Int, onTab: (Int) -> Unit) {
    if (page.urls.isEmpty()) {
        Notice(stringResource(R.string.server_no_address), Modifier.testTag("server_no_address"))
    }
    if (!page.charging) {
        Notice(stringResource(R.string.server_not_charging), Modifier.testTag("server_not_charging"))
    }
    if (page.urls.isNotEmpty()) Address(page, actions)
    Key(page.key, actions)
    Now(page, actions)
    if (page.snippets.isNotEmpty()) Connect(page.snippets, tab, onTab, actions)
    Log(page)
}

/** Each address the server answers on, with Copy. */
@Composable
private fun Address(page: ServerPage.Serving, actions: ServerActions) {
    Section(stringResource(R.string.server_address)) {
        GroupedList(Modifier.testTag("server_urls")) {
            for (url in page.urls) {
                row(url) {
                    ListRow(
                        url,
                        titleKind = ListRowTitle.Code,
                        control = {
                            RowCopyAction(
                                stringResource(R.string.server_copy_address, url),
                                { actions.onCopy(url) },
                            )
                        },
                    )
                }
            }
        }
    }
}

/** The key the server answers to, hidden until Show, with Copy; another is typed before serving starts (D249). */
@Composable
private fun Key(key: KeyView, actions: ServerActions) {
    Section(stringResource(R.string.server_key)) {
        GroupedList(Modifier.testTag("server_key")) {
            row {
                ListRow(
                    key.shown,
                    titleKind = ListRowTitle.Code,
                    control = {
                        Inline(DemoSpacing.inline) {
                            QuietButton(
                                stringResource(if (key.revealed) R.string.server_hide else R.string.server_show),
                                { actions.onReveal(!key.revealed) },
                                align = QuietButtonAlign.End,
                            )
                            RowCopyAction(stringResource(R.string.server_copy_key), { actions.onCopy(key.copy) })
                        }
                    },
                )
            }
        }
    }
}

/** Live status: the model, its slots, the last request's speed and the phone's heat. */
@Composable
private fun Now(page: ServerPage.Serving, actions: ServerActions) {
    Section(stringResource(R.string.server_now)) {
        GroupedList(Modifier.testTag("server_now")) {
            row { ListRow(stringResource(R.string.server_serving), end = { RowValue(page.name) }) }
            row {
                val busy = ServerFormat.busy(page.busy, page.slots).resolve()
                ListRow(stringResource(R.string.server_active_requests), end = { RowValue(busy) })
            }
            row {
                if (page.asked) {
                    val speed = page.speed ?: stringResource(R.string.server_no_speed)
                    ListRow(stringResource(R.string.server_last_reply_speed), end = { RowValue(speed) })
                } else {
                    val none = stringResource(R.string.server_no_requests)
                    ListRow(stringResource(R.string.server_status), end = { RowValue(none) })
                }
            }
            page.heat?.let { heat ->
                row {
                    val said = heat.resolve()
                    ListRow(stringResource(R.string.common_throttling), end = { RowValue(said) })
                }
            }
            row {
                ListRow(
                    stringResource(R.string.server_docked_view),
                    subtitle = stringResource(R.string.server_docked_view_about),
                    chevron = true,
                    onClick = actions.onDock,
                    modifier = Modifier.testTag("server_dock"),
                )
            }
        }
    }
}

/** The connect snippets, one tool at a time; Copy copies the snippet with the key in it. */
@Composable
private fun Connect(snippets: List<SnippetView>, tab: Int, onTab: (Int) -> Unit, actions: ServerActions) {
    val shown = snippets[tab.coerceIn(snippets.indices)]
    Section(stringResource(R.string.server_connect)) {
        ChoiceChips(snippets.map { it.tool.label }, snippets.indexOf(shown), onTab)
        CodeBlock(
            shown.shown,
            onCopy = { actions.onCopy(shown.copy) },
            modifier = Modifier.testTag("server_snippet"),
            language = shown.tool.label,
        )
    }
}

/** The newest requests. While the first is being answered there is nothing to list: no line, and no "none yet". */
@Composable
private fun Log(page: ServerPage.Serving) {
    if (page.asked && page.log.isEmpty()) return
    Section(stringResource(R.string.server_requests)) {
        if (page.log.isEmpty()) {
            Notice(stringResource(R.string.server_no_requests_sentence), Modifier.testTag("server_log"))
        } else {
            GroupedList(Modifier.testTag("server_log")) {
                for (line in page.log) {
                    row { ListRow(line.title, subtitle = line.line.resolve(), end = { RowValue(line.status) }) }
                }
            }
        }
    }
}

/** On the clipboard, marked sensitive (Android 13 and up) so the system's preview doesn't show the key. */
private fun copySecret(context: Context, text: String) {
    val clip = ClipData.newPlainText(context.getString(R.string.app_name), text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}
