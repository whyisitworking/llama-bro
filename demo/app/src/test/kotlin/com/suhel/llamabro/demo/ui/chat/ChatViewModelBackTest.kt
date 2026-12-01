package com.suhel.llamabro.demo.ui.chat

import android.net.Uri
import com.suhel.llamabro.demo.audio.SampleSource
import com.suhel.llamabro.demo.audio.VoiceRecorder
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.ModelSenses
import com.suhel.llamabro.demo.data.NewMessage
import com.suhel.llamabro.demo.data.StoredMessage
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.library.ReadFile
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.ui.clear
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.util.concurrent.CountDownLatch

/** Back while a message is being sent: the send goes on without its screen, with its pictures and its recording. */
@RunWith(RobolectricTestRunner::class)
class ChatViewModelBackTest : ChatViewModelFixture() {
    /** Where a test holds a send: [reached] once it waits there, until [release]. */
    private class Held {
        private val waiting = CompletableDeferred<Unit>()
        private val gate = CompletableDeferred<Unit>()
        val reached: Boolean get() = waiting.isCompleted

        suspend fun hold() {
            waiting.complete(Unit)
            gate.await()
        }

        fun release() = gate.complete(Unit)
    }

    /**
     * A microphone that hears [quiet] blocks of the room and then a voice, and whose read after [blocks] of them waits
     * for [release], so stopping it takes as long as the test wants.
     */
    private class SlowMicrophone(private val quiet: Int = 0, private val blocks: Int = 1) : SampleSource {
        private val reading = CountDownLatch(1)
        private val gate = CountDownLatch(1)
        private var reads = 0
        override val rate = 16_000
        val reached: Boolean get() = reading.count == 0L

        override fun read(buffer: ShortArray): Int {
            val read = reads++
            if (read == blocks) {
                reading.countDown()
                gate.await()
            }
            buffer.fill(if (read < quiet) 0 else 4_000)
            return buffer.size
        }

        override fun close() = Unit

        fun release() = gate.countDown()
    }

    private val holds = mutableListOf<Held>()

    private fun held() = Held().also { holds += it }

    /** Before the fixture's teardown, which waits for the send: a failed test doesn't leave it held. */
    @After fun letGo() = holds.forEach { it.release() }

    private val seer: HfModel = Catalog.suggested.first { it.sees }.key

    private suspend fun seesAndHears(model: HfModel) =
        settings.setSenses(model.toString(), ModelSenses(thinks = false, sees = true, hears = true))

    private suspend fun attach(vm: ChatViewModel, name: String) {
        images.draftFile(name).apply { parentFile!!.mkdirs() }.writeBytes(byteArrayOf(1))
        vm.attachWith { name }
        eventually("attached") { name in vm.composer.value.attachments }
    }

    /** From the database: a cleared view model's handle observes it no more. */
    private suspend fun userMessages(vm: ChatViewModel): List<StoredMessage> =
        chats.messages(vm.handle.chatId.value).first().filter { it.kind == MessageKind.User }

    /** A recording waiting in [vm]'s bar. */
    private suspend fun record(vm: ChatViewModel) {
        eventually("the mic") { vm.composerState.value.canRecord }
        vm.voice!!.start()
        eventually("the recording waits") {
            vm.voice!!
                .take.value
                ?.live == false
        }
    }

    @Test fun backWhileTheMessageWaitsForAnEditStillStoresItAndReopeningAnswersIt() =
        runBlocking {
            reply("First.")
            val vm = viewModel()
            vm.onText("first")
            vm.send()
            eventually("answered") {
                vm.handle.messages.value
                    .count { it.state == MessageState.Done } == 2
            }
            // the edit is stored, which empties the bar, and its reply is yet to start
            reply("Never read.")
            val answer = held()
            dao.beforeInsertMessage =
                { if (dao.messagesOf(vm.handle.chatId.value).any { it.text == "changed" }) answer.hold() }
            vm.startEdit(0)
            vm.onText("changed")
            vm.send()
            eventually("the edit is being answered") { answer.reached && vm.composer.value.editing == null }
            vm.onText("second")
            vm.send()
            // runs on the chat's one thread after the send, which by then waits for the edit's reply
            vm.handle.voiceChat()
            assertEquals("the message waits for the edit", listOf("changed"), userMessages(vm).map { it.text })
            dao.beforeInsertMessage = {}

            vm.clear()
            eventually("the message is stored") { userMessages(vm).any { it.text == "second" } }

            reply("Second.")
            val reopened = viewModel(chatId = vm.handle.chatId.value)
            eventually("the message is answered") {
                reopened.handle.messages.value
                    .lastOrNull()
                    ?.let { it.text == "Second." && it.state == MessageState.Done } == true
            }
        }

    @Test fun backWhileAVoiceMessageIsStoredKeepsItsRecordingAndPicture() =
        runBlocking {
            seesAndHears(seer)
            val vm = viewModel(seer, recorder = microphone(10))
            record(vm)
            attach(vm, "p.jpg")
            val create = held()
            dao.beforeInsertChat = { create.hold() }
            vm.voice!!.send()
            eventually("the send is under way") { create.reached }

            vm.clear()
            // a delete that didn't wait for the send would run now
            letAWrongActionLand()
            create.release()
            assertStoredWithItsFiles(vm)
        }

    @Test fun aPhotoRemovedWhileItsVoiceMessageIsSentLeavesNoneOfTheSentOnesInTheBar() =
        runBlocking {
            seesAndHears(seer)
            val vm = viewModel(seer, recorder = microphone(10))
            record(vm)
            attach(vm, "a.jpg")
            attach(vm, "b.jpg")
            val create = held()
            dao.beforeInsertChat = { create.hold() }
            vm.voice!!.send()
            eventually("the send is under way") { create.reached }
            vm.removeAttachment("a.jpg")
            create.release()
            eventually("the bar lets the recording go") {
                vm.voice!!
                    .take.value == null
            }
            eventually("the send ends") { userMessages(vm).size == 1 }
            assertEquals(
                setOf(images.file("a.jpg"), images.file("b.jpg")),
                userMessages(vm).single().images.toSet(),
            )
            eventually("the bar is empty (a sent photo left there can't be sent again)") {
                vm.composer.value.attachments
                    .isEmpty()
            }
        }

    @Test fun backWhileTheRecordingIsFinishedStillSendsItWithItsPicture() =
        backWhileTheRecordingEnds(SlowMicrophone()) { send() }

    @Test fun backRightAfterAHoldIsReleasedStillSendsItWithItsPicture() =
        backWhileTheRecordingEnds(SlowMicrophone(quiet = 4, blocks = 14)) { release() }

    private fun backWhileTheRecordingEnds(slow: SlowMicrophone, end: VoiceComposer.() -> Unit) =
        runBlocking {
            seesAndHears(seer)
            val vm = viewModel(seer, recorder = VoiceRecorder(audio, { slow }, scope))
            try {
                eventually("the mic") { vm.composerState.value.canRecord }
                attach(vm, "p.jpg")
                vm.voice!!.start()
                eventually("the recording is still being written") { slow.reached }
                vm.voice!!.end()
                vm.clear()
                letAWrongActionLand()
            } finally {
                slow.release()
            }
            assertStoredWithItsFiles(vm)
        }

    @Test fun backWhileTheRecordingIsFinishedStillSendsItWithItsDocument() =
        runBlocking {
            seesAndHears(seer)
            readDocument = { _, _ -> ReadFile("Lease.txt", "Pets are allowed.") }
            val slow = SlowMicrophone()
            val vm = viewModel(seer, recorder = VoiceRecorder(audio, { slow }, scope))
            fake.raw(200, """{"tokens":[1]}""")
            fake.raw(200, """{"input_tokens":10}""")
            try {
                eventually("the mic") { vm.composerState.value.canRecord }
                vm.attachDocument(Uri.parse("content://files/Lease.txt"))
                eventually("read") {
                    vm.document!!
                        .shown.value
                        ?.document != null
                }
                vm.voice!!.start()
                eventually("the recording is still being written") { slow.reached }
                vm.voice!!.send()
                vm.clear()
                letAWrongActionLand()
            } finally {
                slow.release()
            }
            eventually("the voice message is stored with its document") {
                userMessages(vm).singleOrNull()?.document?.let { documents.file(it.file).exists() } == true
            }
        }

    private suspend fun assertStoredWithItsFiles(vm: ChatViewModel) {
        eventually("the voice message is stored") { userMessages(vm).isNotEmpty() }
        eventually("the bar lets the recording go") {
            vm.voice!!
                .take.value == null
        }
        letAWrongActionLand()
        val message = userMessages(vm).single()
        assertTrue("the message's recording is there", message.voice!!.file.exists())
        assertEquals(listOf(images.file("p.jpg")), message.images)
        assertTrue("the message's picture is there", images.file("p.jpg").exists())
    }

    @Test fun backDuringASendThatFailsDeletesItsRecordingAndPicture() =
        runBlocking {
            seesAndHears(seer)
            val vm = viewModel(seer, recorder = microphone(10))
            record(vm)
            attach(vm, "p.jpg")
            val recording =
                audio.file(
                    vm.voice!!
                        .take.value!!
                        .name,
                )
            val insert = held()
            dao.beforeInsertMessage = {
                insert.hold()
                throw IOException("disk full")
            }
            vm.voice!!.send()
            eventually("the send is under way") { insert.reached }

            vm.clear()
            insert.release()
            eventually("its picture is deleted") { "p.jpg" in discarded }
            eventually("its recording is deleted") { !recording.exists() }
            assertFalse("no draft is left", images.draftFile("p.jpg").exists())
            assertFalse("no sent picture is left", images.file("p.jpg").exists())
            assertTrue("nothing is stored", userMessages(vm).isEmpty())
        }

    @Test fun backDuringASendThatIsRefusedDeletesItsPicture() =
        runBlocking {
            // the chat's model can't see
            val id = chats.createChat(plain.toString(), NewMessage(MessageKind.User, "Hi")).chatId
            val lookup = held()
            dao.beforeChat = { lookup.hold() }
            val vm = viewModel(plain, chatId = id)
            attach(vm, "p.jpg")
            vm.onText("what is this?")
            vm.send()
            eventually("its model is being looked up") { lookup.reached }

            vm.clear()
            letAWrongActionLand()
            assertFalse("the send still holds its picture", "p.jpg" in discarded)
            lookup.release()
            eventually("its picture is deleted") { "p.jpg" in discarded }
            assertFalse("no draft is left", images.draftFile("p.jpg").exists())
            assertEquals("nothing is stored", listOf("Hi"), userMessages(vm).map { it.text })
        }
}
