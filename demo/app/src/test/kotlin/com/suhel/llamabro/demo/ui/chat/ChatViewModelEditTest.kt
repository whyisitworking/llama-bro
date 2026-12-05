package com.suhel.llamabro.demo.ui.chat

import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.text.english
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** An edit stays in the bar until it is stored. */
@RunWith(RobolectricTestRunner::class)
class ChatViewModelEditTest : ChatViewModelFixture() {
    /** A chat with one answered message, which is being edited to [text]. */
    private suspend fun editing(text: String): ChatViewModel {
        reply("First.")
        val vm = viewModel()
        vm.onText("first")
        vm.send()
        eventually("answered") {
            vm.handle.messages.value
                .count { it.state == MessageState.Done } == 2
        }
        eventually("no turn under way") { !engine.replying.value }
        vm.startEdit(0)
        vm.onText(text)
        return vm
    }

    @Test fun theBarKeepsAnEditUntilItIsStored() =
        runBlocking {
            val vm = editing("changed")
            reply("Again.")
            val cutting = CompletableDeferred<Unit>()
            val cut = CompletableDeferred<Unit>()
            dao.beforeDeleteFrom = {
                cutting.complete(Unit)
                cut.await()
            }
            vm.send()
            try {
                eventually("the edit cuts") { cutting.isCompleted }
                letAWrongActionLand()
                assertEquals(ComposerDraft("changed", editing = 0), vm.composer.value)
            } finally {
                cut.complete(Unit)
            }
            eventually("the bar is empty") { vm.composer.value == ComposerDraft() }
        }

    @Test fun anEditThatCantBeStoredStaysInTheBarWhichSaysSo() =
        runBlocking {
            val vm = editing("changed")
            dao.beforeDeleteFrom = { throw IOException("the disk is full") }
            vm.send()
            eventually("the bar says so") {
                vm.problem.shown.value
                    ?.line
                    ?.english == "That message couldn't be sent."
            }
            assertEquals(ComposerDraft("changed", editing = 0), vm.composer.value)
            assertEquals(
                listOf("first", "First."),
                vm.handle.messages.value
                    .map { it.text },
            )
            // and the chat still takes one
            dao.beforeDeleteFrom = {}
            reply("Again.")
            vm.send()
            eventually("the bar is empty") { vm.composer.value == ComposerDraft() }
        }
}
