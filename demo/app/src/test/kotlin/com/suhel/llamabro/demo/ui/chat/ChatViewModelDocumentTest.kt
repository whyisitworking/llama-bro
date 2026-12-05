package com.suhel.llamabro.demo.ui.chat

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.demo.chat.RetryTarget
import com.suhel.llamabro.demo.data.ContextChoice
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.loadConfig
import com.suhel.llamabro.demo.designsystem.patterns.chat.DocumentLabel
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.library.ImportRefused
import com.suhel.llamabro.demo.library.PagesRead
import com.suhel.llamabro.demo.library.ReadFile
import com.suhel.llamabro.demo.runtime.DocumentLimits
import com.suhel.llamabro.demo.runtime.LimitAction
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.text.englishOrNull
import com.suhel.llamabro.demo.ui.clear
import com.suhel.llamabro.demo.ui.library.EmbedderControl
import com.suhel.llamabro.demo.ui.library.EmbedderDownload
import com.suhel.llamabro.demo.ui.library.LibraryViewModelFixture
import com.suhel.llamabro.demo.ui.models.DownloadLine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** A draft's document: read into the bar, sent, taken away and restored; its text goes when nothing holds it. */
@RunWith(RobolectricTestRunner::class)
class ChatViewModelDocumentTest : ChatViewModelFixture() {
    private val lease = Uri.parse("content://files/Lease.pdf")
    private val gates = mutableListOf<CompletableDeferred<Unit>>()

    private fun gate() = CompletableDeferred<Unit>().also { gates += it }

    /** Before the fixture's teardown, so that a failed test leaves nothing waiting. */
    @After fun goOn() = gates.forEach { it.complete(Unit) }

    private fun staged(): List<String> = File(folder.root, "documents/draft").list().orEmpty().toList()

    private fun short() {
        fake.raw(200, """{"tokens":[1]}""")
        fake.raw(200, """{"input_tokens":10}""")
    }

    private fun label(vm: ChatViewModel) =
        vm.document!!
            .shown.value
            ?.label
            ?.let { DocumentLabel(it.name, it.detail.englishOrNull) }

    private suspend fun attached(
        saved: SavedStateHandle = SavedStateHandle(),
        embedder: EmbedderControl? = null,
    ): ChatViewModel {
        readDocument = { _, _ -> ReadFile("Lease.pdf", "Pets are allowed.", pages = 12) }
        val vm = viewModel(saved = saved, embedder = embedder)
        vm.attachDocument(lease)
        eventually("read") { label(vm) == DocumentLabel("Lease.pdf", "12\u00A0pages") }
        return vm
    }

    @Test fun sendWaitsWhileADocumentIsReadAndItsChipSaysHowFarItIs() =
        runBlocking {
            val rest = gate()
            readDocument = { _, onPage ->
                onPage(PagesRead(3, 12))
                rest.await()
                ReadFile("Lease.pdf", "Pets are allowed.", pages = 12)
            }
            val vm = viewModel()
            vm.onText("Can I have a cat?")
            vm.attachDocument(lease)
            eventually("its page") { label(vm) == DocumentLabel("Lease.pdf", "Reading page 3 of 12") }
            assertFalse("send waits", vm.composerNow().canAct)
            vm.send()
            letAWrongActionLand()
            assertEquals("nothing is sent", 0L, vm.handle.chatId.value)
            rest.complete(Unit)
            eventually("read") { label(vm) == DocumentLabel("Lease.pdf", "12\u00A0pages") }
            assertTrue(vm.composerNow().canAct)
        }

    @Test fun aDocumentAloneIsSentAndLeavesTheBar() =
        runBlocking {
            val vm = attached()
            short()
            reply("Yes.")
            vm.send()
            eventually("it leaves the bar") { label(vm) == null }
            val sent = chats.messages(vm.handle.chatId.value).first().first { it.kind == MessageKind.User }
            assertTrue("its message has it", documents.file(sent.document!!.file).exists())
            assertEquals(emptyList<String>(), staged())
            eventually("its chip") {
                vm.rows.value
                    .filterIsInstance<UserItem>()
                    .singleOrNull()
                    ?.document
                    ?.let { DocumentLabel(it.name, it.detail.englishOrNull) } ==
                    DocumentLabel("Lease.pdf", "12\u00A0pages")
            }
        }

    @Test fun aDocumentTakenAwayOrLeftBehindIsDeleted() =
        runBlocking {
            val vm = attached()
            assertEquals(1, staged().size)
            vm.document!!.remove()
            eventually("taken away") { staged().isEmpty() }
            vm.attachDocument(lease)
            eventually("read again") { staged().size == 1 }
            vm.clear()
            eventually("left behind") { staged().isEmpty() }
        }

    @Test fun aDocumentTakenAwayWhileItIsReadIsNeverKept() =
        runBlocking {
            val rest = gate()
            readDocument = { _, onPage ->
                onPage(PagesRead(1, 2))
                // the platform's reader can't be cancelled within a page
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { rest.await() }
                ReadFile("Lease.pdf", "Pets are allowed.", pages = 2)
            }
            val vm = viewModel()
            vm.attachDocument(lease)
            eventually("reading") { label(vm) != null }
            vm.document!!.remove()
            rest.complete(Unit)
            letAWrongActionLand()
            assertNull(label(vm))
            assertEquals(emptyList<String>(), staged())
        }

    @Test fun backOrTakingItAwayDuringASendLeavesTheMessageItsDocument() =
        runBlocking {
            for (leave in listOf<(ChatViewModel) -> Unit>({ it.clear() }, { it.document!!.remove() })) {
                val vm = attached()
                val storing = gate()
                val go = gate()
                dao.beforeInsertChat = {
                    storing.complete(Unit)
                    go.await()
                }
                short()
                vm.send()
                eventually("the row is about to be stored") { storing.isCompleted }
                leave(vm)
                letAWrongActionLand()
                go.complete(Unit)
                eventually("stored") { vm.handle.chatId.value != 0L }
                letAWrongActionLand()
                val sent = chats.messages(vm.handle.chatId.value).first().first()
                assertTrue("its message has it", documents.file(sent.document!!.file).exists())
            }
        }

    @Test fun aFileThatCantBeReadSaysWhyInTheBarsLine() =
        runBlocking {
            readDocument = { _, _ -> throw ImportRefused(ImportRefused.Reason.PdfNoText) }
            val vm = viewModel()
            vm.attachDocument(lease)
            val line = "Couldn't add the document. It has no text. It may be a scan."
            eventually("the line") {
                vm.problem.shown.value
                    ?.let { it.line.english to it.dismissible } ==
                    (line to false)
            }
            assertNull(label(vm))
        }

    @Test fun aDraftsDocumentOutlivesTheProcessUnlessItsTextIsGone() =
        runBlocking {
            val saved = SavedStateHandle()
            attached(saved)
            assertEquals(DocumentLabel("Lease.pdf", "12\u00A0pages"), label(viewModel(saved = saved)))
            documents.draftFile(staged().single()).delete()
            val later = viewModel(saved = saved)
            assertNull(label(later))
            assertEquals(
                "The document in your draft is gone." to false,
                later.problem.shown.value
                    ?.let { it.line.english to it.dismissible },
            )
        }

    @Test fun aDraftThatWasntTakenIsSentByTryAgainAndTheLastReplyStays() =
        runBlocking {
            val vm = attached()
            short()
            reply("Yes.")
            vm.onText("Can I have a cat?")
            vm.send()
            eventually(
                "answered",
            ) {
                vm.handle.messages.value
                    .any { it.text == "Yes." && it.state == MessageState.Done }
            }
            eventually("it leaves the bar") { label(vm) == null }
            // the model is loaded, and the changed setting has it loaded again as the document is decided
            settings.setContext(ContextChoice.UpTo8k)
            fake.failLoad(LlamaBroException.ModelLoadFailed.Reason.Other, "it broke")
            vm.attachDocument(lease)
            eventually("read") { label(vm) == DocumentLabel("Lease.pdf", "12\u00A0pages") }
            vm.onText("And a dog?")
            vm.send()
            eventually("its line") { vm.handle.limit.value != null && vm.handle.retryTarget() == RetryTarget.Draft }
            short()
            reply("Also yes.")
            vm.retry()
            eventually("the draft is sent") {
                vm.handle.messages.value
                    .any { it.text == "Also yes." }
            }
            assertEquals(
                listOf("Can I have a cat?", "Yes.", "And a dog?", "Also yes."),
                chats.messages(vm.handle.chatId.value).first().map { it.text },
            )
        }

    @Test fun aDocumentWhoseModelDoesntLoadIsSentAndAnsweredByTryAgain() =
        runBlocking {
            val vm = attached()
            short()
            reply("Yes.")
            vm.onText("Can I have a cat?")
            vm.send()
            eventually(
                "answered",
            ) {
                vm.handle.messages.value
                    .any { it.text == "Yes." && it.state == MessageState.Done }
            }
            eventually("it leaves the bar") { label(vm) == null }
            host.release()
            fake.failLoad(LlamaBroException.ModelLoadFailed.Reason.Other, "it broke")
            vm.attachDocument(lease)
            eventually("read") { label(vm) == DocumentLabel("Lease.pdf", "12\u00A0pages") }
            vm.onText("And a dog?")
            vm.send()
            eventually("its line") { vm.handle.limit.value != null && vm.handle.retryTarget() == RetryTarget.Held }
            eventually("it leaves the bar too") { label(vm) == null }
            short()
            reply("Also yes.")
            vm.retry()
            eventually("it is answered") {
                vm.handle.messages.value
                    .any { it.text == "Also yes." }
            }
            assertEquals(
                listOf("Can I have a cat?", "Yes.", "And a dog?", "Also yes."),
                chats.messages(vm.handle.chatId.value).first().map { it.text },
            )
        }

    @Test fun anAudioFeaturesFailedLoadIsOnlyPutAwayByTryAgain() =
        runBlocking {
            reply("Yes.")
            val vm = viewModel()
            vm.onText("Can I have a cat?")
            vm.send()
            eventually(
                "answered",
            ) {
                vm.handle.messages.value
                    .any { it.text == "Yes." && it.state == MessageState.Done }
            }
            host.release()
            fake.failLoad(LlamaBroException.ModelLoadFailed.Reason.Other, "it broke")
            assertNull(vm.handle.holdModel())
            assertEquals(RetryTarget.Audio, vm.handle.retryTarget())
            vm.retry()
            letAWrongActionLand()
            assertNull(vm.handle.limit.value)
            assertEquals(
                listOf("Can I have a cat?", "Yes."),
                chats.messages(vm.handle.chatId.value).first().map { it.text },
            )
        }

    @Test fun aLongDocumentMakesSendWaitUntilItIsTakenAway() =
        runBlocking {
            val vm = attached()
            host.hold(swift, settings.settings.first().loadConfig).release()
            fake.raw(200, """{"tokens":${List(5_000) { 1 }}}""")
            vm.onText("Can I have a cat?")
            vm.send()
            eventually("send waits") { !vm.composerNow().canAct }
            vm.document!!.remove()
            eventually("it can be sent without it") { vm.composerNow().canAct }
            assertNull("and the line about it is gone", vm.handle.limit.value)
        }

    /** The line's Get started a download the chat never showed, nor its failure (F214). */
    @Test fun theLineThatGetsTheEmbedderShowsItsDownloadAndAStoppedOneAsksBeforeItGoes() =
        runBlocking {
            val embedder = LibraryViewModelFixture.FakeEmbedder().apply { download.value = EmbedderDownload.Absent }
            val vm = attached(embedder = embedder)
            host.hold(swift, settings.settings.first().loadConfig).release()
            fake.raw(200, """{"tokens":${List(5_000) { 1 }}}""")
            vm.onText("Can I have a cat?")
            vm.send()
            eventually("the line offers it") {
                vm.uiState.value.bottom.limit
                    ?.action == LimitAction.GetEmbedder
            }
            assertNull("nothing arriving yet", vm.uiState.value.bottom.embedder)
            val arriving = DownloadLine(DownloadStage.Downloading, "Q8_0", 0.3f, "12 of 36 MB".asUiText())
            embedder.download.value = EmbedderDownload.Arriving(arriving)
            eventually("the line shows the download") {
                vm.uiState.value.bottom.embedder
                    ?.view == arriving
            }
            vm.embedderActions.onPause()
            assertEquals(1, embedder.pauses)
            val stopped = arriving.copy(stage = DownloadStage.Stopped)
            embedder.download.value = EmbedderDownload.Arriving(stopped)
            eventually("a failure shows too") {
                vm.uiState.value.bottom.embedder
                    ?.view == stopped
            }
            vm.embedderActions.onAsk(true)
            eventually("its ✕ asks") {
                vm.uiState.value.bottom.embedder
                    ?.asking == true
            }
            vm.embedderActions.onStop()
            eventually("and the answer closes the question") {
                vm.uiState.value.bottom.embedder
                    ?.asking == false
            }
            embedder.download.value = EmbedderDownload.Absent
            eventually("the line offers it again") { vm.uiState.value.bottom.embedder == null }
            assertEquals(
                LimitAction.GetEmbedder,
                vm.uiState.value.bottom.limit
                    ?.action,
            )
        }

    @Test fun aNoteThatWasClosedIsShownAgainByTheNextSend() =
        runBlocking {
            val vm = viewModel()
            val note = DocumentLimits.searched()
            vm.notes.close(note)
            assertEquals(note, vm.notes.closed.value)
            reply("Yes.")
            vm.onText("Hi")
            vm.send()
            assertNull(vm.notes.closed.value)
        }
}
