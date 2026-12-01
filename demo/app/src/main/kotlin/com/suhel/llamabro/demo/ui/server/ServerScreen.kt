package com.suhel.llamabro.demo.ui.server

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suhel.llamabro.demo.designsystem.components.Choice
import com.suhel.llamabro.demo.designsystem.components.ChoiceChips
import com.suhel.llamabro.demo.designsystem.components.ChoiceList
import com.suhel.llamabro.demo.designsystem.components.DemoDialog
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.IconActionStyle
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.ListRowTitle
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.PageIntro
import com.suhel.llamabro.demo.designsystem.components.PrimaryButton
import com.suhel.llamabro.demo.designsystem.components.QuietButton
import com.suhel.llamabro.demo.designsystem.components.QuietButtonAlign
import com.suhel.llamabro.demo.designsystem.components.RowAction
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.components.SegmentedButton
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.components.WakeHairline
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.layout.BottomBar
import com.suhel.llamabro.demo.designsystem.layout.Inline
import com.suhel.llamabro.demo.designsystem.layout.Screen
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.designsystem.layout.Stack
import com.suhel.llamabro.demo.designsystem.patterns.chat.CodeBlock
import com.suhel.llamabro.demo.server.ServingFailure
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
    /** Asks first: a new key drops the computers connected with the old one. */
    val onNewKey: () -> Unit = {},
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
    var askingNewKey by rememberSaveable { mutableStateOf(false) }
    val actions =
        remember(vm, context, onBack, onGetModels, onDock) {
            ServerActions(
                onChoose = vm::choose,
                onSlots = vm::setSlots,
                onStart = vm::start,
                onStop = vm::stop,
                onRetry = vm::retry,
                onReveal = vm::reveal,
                onNewKey = { askingNewKey = true },
                onCopy = { copySecret(context, it) },
                onGetModels = onGetModels,
                onDock = onDock,
                onBack = onBack,
            )
        }
    ServerContent(page, actions, tab, { tab = it })
    PairingQuestion(vm)
    if (askingNewKey) {
        NewKeyDialog(
            onConfirm = {
                askingNewKey = false
                vm.renewKey()
            },
            onDismiss = { askingNewKey = false },
        )
    }
}

/** The pairing a computer asks for, over whichever page shows: the Server page or the docked view. */
@Composable
internal fun PairingQuestion(vm: ServerViewModel) {
    val approval by vm.approval.collectAsStateWithLifecycle()
    approval?.let { asked ->
        PairingDialog(asked, { vm.approvePairing(asked.request) }, { vm.denyPairing(asked.request) })
    }
}

/** "Make a new key?": renewing drops every computer connected with the current key, so it asks first. */
@Composable
fun NewKeyDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    DemoDialog(
        NEW_KEY_TITLE,
        NEW_KEY_TEXT,
        confirmLabel = "New key",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        cancellable = true,
    )
}

internal const val NEW_KEY_TITLE = "Make a new key?"
internal const val NEW_KEY_TEXT =
    "Computers using the current key are disconnected, and need the new one to connect again."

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
            TopBar("Server", actions.onBack)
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
            BottomBar {
                PrimaryButton(
                    "Start serving",
                    actions.onStart,
                    Modifier.fillMaxWidth().testTag("server_start"),
                    enabled = page.chosen != null,
                )
            }
        }

        is ServerPage.Starting, is ServerPage.Serving -> {
            BottomBar {
                PrimaryButton("Stop serving", actions.onStop, Modifier.fillMaxWidth().testTag("server_stop"))
            }
        }

        is ServerPage.Failed -> {
            Unit
        }
    }
}

@Composable
private fun OffPage(page: ServerPage.Off, actions: ServerActions) {
    Stack(DemoSpacing.block) {
        PageIntro("Serve a model to the computers on this Wi-Fi.", detail = OFF_EXPLAINER)
    }
    Section("Model") {
        if (page.models.isEmpty()) {
            GroupedList {
                row {
                    ListRow(
                        NO_CHAT_MODELS,
                        end = { RowAction(TextAction("Get a model", actions.onGetModels)) },
                    )
                }
            }
        } else {
            ChoiceList(
                page.models.map { Choice(it.key, it.name, it.detail) },
                selected = page.chosen,
                onSelect = actions.onChoose,
                modifier = Modifier.testTag("server_models"),
            )
        }
    }
    Section("Requests at once") {
        SegmentedButton(
            page.slotChoices.map(Int::toString),
            page.slotChoices.indexOf(page.slots),
            { actions.onSlots(page.slotChoices[it]) },
            Modifier.fillMaxWidth(),
        )
        SectionNote("More at once split the model's context: each request can hold a shorter chat.")
    }
}

private const val OFF_EXPLAINER =
    "They talk to it as they would to llama-server: plain HTTP on this Wi-Fi, with a key only this page shows. " +
        "Keep the phone on a charger while it serves."

@Composable
private fun StartingPage(page: ServerPage.Starting) {
    Section("Model", Modifier.testTag("server_starting")) {
        GroupedList {
            row {
                ListRow("Loading ${page.name}")
                WakeHairline(active = true, progress = page.progress)
            }
        }
    }
}

@Composable
private fun FailedPage(page: ServerPage.Failed, actions: ServerActions) {
    Stack(DemoSpacing.block, Modifier.testTag("server_failed")) {
        Notice(
            page.cause.text,
            action = TextAction("Try again", actions.onRetry),
            lead = "Couldn't start serving.",
        )
        QuietButton(
            "Choose another model",
            actions.onStop,
            // with its own padding, the words start where the notice's do
            Modifier.padding(start = DemoSpacing.block),
            align = QuietButtonAlign.Start,
        )
    }
}

/** Why serving didn't start, and what to do about it. */
private val ServingFailure.text: String
    get() =
        when (this) {
            ServingFailure.NotEnoughMemory -> {
                "This model needs more memory than is free. Close other apps, or choose a smaller model."
            }

            ServingFailure.NotOnPhone -> {
                "This model is no longer on this phone. Choose another model."
            }

            ServingFailure.LoadFailed -> {
                "The model couldn't be loaded. Try again, or choose another model."
            }

            ServingFailure.NoPort -> {
                "The phone couldn't open a connection for the server. Check its Wi-Fi, then try again."
            }

            ServingFailure.Other -> {
                "Something went wrong. Try again, or restart Llama Bro."
            }
        }

@Composable
private fun ServingPage(page: ServerPage.Serving, actions: ServerActions, tab: Int, onTab: (Int) -> Unit) {
    if (page.urls.isEmpty()) {
        Notice(
            "No Wi-Fi address found. Guest networks often block devices from reaching each other.",
            Modifier.testTag("server_no_address"),
        )
    }
    if (!page.charging) {
        Notice("Put the phone on a charger to serve for long.", Modifier.testTag("server_not_charging"))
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
    Section("Address") {
        GroupedList(Modifier.testTag("server_urls")) {
            for (url in page.urls) {
                row(url) {
                    ListRow(
                        url,
                        titleKind = ListRowTitle.Code,
                        control = {
                            IconAction(
                                DemoIcons.Copy,
                                "Copy $url",
                                { actions.onCopy(url) },
                                style = IconActionStyle.Muted,
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Key(key: KeyView, actions: ServerActions) {
    Section("Key") {
        GroupedList(Modifier.testTag("server_key")) {
            row {
                ListRow(
                    key.shown,
                    titleKind = ListRowTitle.Code,
                    control = {
                        Inline(DemoSpacing.inline) {
                            QuietButton(
                                if (key.revealed) "Hide" else "Show",
                                { actions.onReveal(!key.revealed) },
                                align = QuietButtonAlign.End,
                            )
                            IconAction(
                                DemoIcons.Copy,
                                "Copy key",
                                { actions.onCopy(key.copy) },
                                style = IconActionStyle.Muted,
                            )
                        }
                    },
                )
            }
        }
        SectionNote(NEW_KEY_NOTE, Modifier.testTag("server_new_key"), TextAction("New key", actions.onNewKey))
    }
}

private const val NEW_KEY_NOTE = "A new key disconnects the computers using this one."

/** Live status: the model, its slots, the last request's speed and the phone's heat. */
@Composable
private fun Now(page: ServerPage.Serving, actions: ServerActions) {
    Section("Now") {
        GroupedList(Modifier.testTag("server_now")) {
            row { ListRow("Serving", trailing = page.name) }
            row { ListRow("Active requests", trailing = ServerFormat.busy(page.busy, page.slots)) }
            row {
                if (page.asked) {
                    ListRow("Last reply speed", trailing = page.speed ?: ServerFormat.NO_SPEED)
                } else {
                    ListRow(ServerFormat.STATUS, trailing = ServerFormat.NO_REQUESTS)
                }
            }
            page.heat?.let { heat -> row { ListRow("Throttling", trailing = heat) } }
            row {
                ListRow(
                    "Docked view",
                    subtitle = "Full screen and dim, for a phone on a charger",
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
    Section("Connect") {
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
    Section("Requests") {
        GroupedList(Modifier.testTag("server_log")) {
            if (page.log.isEmpty()) row { ListRow(ServerFormat.NO_REQUESTS) }
            for (line in page.log) row { ListRow(line.title, subtitle = line.line, trailing = line.status) }
        }
    }
}

/** On the clipboard, marked sensitive (Android 13 and up) so the system's preview doesn't show the key. */
private fun copySecret(context: Context, text: String) {
    val clip = ClipData.newPlainText("Llama Bro", text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}
