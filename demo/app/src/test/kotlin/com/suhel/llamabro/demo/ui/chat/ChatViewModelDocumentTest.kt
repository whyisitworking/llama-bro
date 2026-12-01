package com.suhel.llamabro.demo.ui.chat

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.designsystem.patterns.chat.DocumentLabel
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.library.ImportRefused
import com.suhel.llamabro.demo.library.PagesRead
import com.suhel.llamabro.demo.library.ReadFile
import com.suhel.llamabro.demo.ui.clear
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

    private suspend fun attached(saved: SavedStateHandle = SavedStateHandle()): ChatViewModel {
        readDocument = { _, _ -> ReadFile("Lease.pdf", "Pets are allowed.", pages = 12) }
        val vm = viewModel(saved = saved)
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
            assertFalse("send waits", vm.composerState.value.canAct)
            vm.send()
            letAWrongActionLand()
            assertEquals("nothing is sent", 0L, vm.handle.chatId.value)
            rest.complete(Unit)
            eventually("read") { label(vm) == DocumentLabel("Lease.pdf", "12\u00A0pages") }
            assertTrue(vm.composerState.value.canAct)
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
                    ?.document ==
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
            eventually("the line") { vm.problem.shown.value == ChatProblem(line) }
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
            assertEquals(ChatProblem("The document in your draft is gone."), later.problem.shown.value)
        }
}
