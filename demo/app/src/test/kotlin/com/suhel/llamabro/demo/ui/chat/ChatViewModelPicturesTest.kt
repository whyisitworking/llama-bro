package com.suhel.llamabro.demo.ui.chat

import androidx.lifecycle.SavedStateHandle
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.ui.clear
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A draft's pictures: attached, sent, restored and deleted when nothing holds them any more. */
class ChatViewModelPicturesTest : ChatViewModelFixture() {
    /** A picture picked into the draft folder, as the photo picker's save leaves it. */
    private fun staged(name: String): String {
        images.draftFile(name).apply { parentFile!!.mkdirs() }.writeBytes(byteArrayOf(1))
        return name
    }

    // opened as each test ends, before the view models shut down, so a failed assertion can't leave a send paused
    private val pauses = mutableListOf<() -> Unit>()

    @After fun goOn() = pauses.forEach { it() }

    /** A send under way and paused; [release] lets it go on and answers with its stored row's pictures. */
    private inner class HeldSend(val vm: ChatViewModel, private val goOn: () -> Unit) {
        suspend fun release(): List<File> {
            // what a wrong deletion would take, it takes while the send waits
            letAWrongActionLand()
            goOn()
            // read from the database: a cleared view model's handle observes it no more
            val user =
                suspend {
                    chats.messages(vm.handle.chatId.value).first().firstOrNull { it.kind == MessageKind.User }
                }
            eventually("stored") { vm.handle.chatId.value != 0L && user() != null }
            return user()!!.images
        }

        fun fail() = goOn()
    }

    private suspend fun ChatViewModel.sendWith(picture: String) {
        attached(staged(picture))
        onText("what is this?")
        send()
    }

    /** On a model that sees: a send whose [picture] is still the draft's, behind its handle's busy thread. */
    private suspend fun heldBeforeTheMove(picture: String): HeldSend {
        val busy = CompletableDeferred<Unit>()
        val free = CountDownLatch(1)
        pauses += { free.countDown() }
        // the header is read on the handle's one thread, where a send runs too: blocked, not suspended, it keeps it
        readSenses = {
            busy.complete(Unit)
            free.await(PAUSE_SECONDS, TimeUnit.SECONDS)
            null
        }
        val vm = viewModel(Catalog.suggested.first { it.sees }.key)
        eventually("the handle's thread is busy") { busy.isCompleted }
        vm.sendWith(picture)
        letAWrongActionLand()
        assertTrue("not moved yet", images.draftFile(picture).exists() && !images.file(picture).exists())
        return HeldSend(vm) { free.countDown() }
    }

    /** As [heldBeforeTheMove], once the [picture] has been moved, where its row is stored; [store] then runs. */
    private suspend fun heldBeforeTheRow(picture: String, store: () -> Unit = {}): HeldSend {
        val storing = CompletableDeferred<Unit>()
        val goOn = CompletableDeferred<Unit>()
        pauses += { goOn.complete(Unit) }
        dao.beforeInsertChat = {
            storing.complete(Unit)
            goOn.await()
            store()
        }
        val vm = viewModel(Catalog.suggested.first { it.sees }.key)
        vm.sendWith(picture)
        eventually("the row is about to be stored") { storing.isCompleted }
        assertTrue("moved", images.file(picture).exists() && !images.draftFile(picture).exists())
        return HeldSend(vm) { goOn.complete(Unit) }
    }

    /** Back: the view model is cleared, as the app clears it, while its send goes on. */
    private fun back(vm: ChatViewModel) = vm.clear()

    private suspend fun assertKeepsItsPicture(send: HeldSend) {
        assertEquals(listOf(images.file("p.jpg")), send.release())
        assertTrue("the row's picture is there", images.file("p.jpg").exists())
    }

    @Test fun backDuringASendKeepsTheStoredRowsPicture() =
        runBlocking {
            val send = heldBeforeTheMove("p.jpg")
            back(send.vm)
            assertKeepsItsPicture(send)
        }

    @Test fun aStarterDuringASendDoesntDeleteTheSentPictures() =
        runBlocking {
            val send = heldBeforeTheMove("p.jpg")
            send.vm.sendStarter("What is rain?")
            assertKeepsItsPicture(send)
        }

    @Test fun backOnceThePicturesHaveMovedKeepsTheStoredRowsPicture() =
        runBlocking {
            val send = heldBeforeTheRow("p.jpg")
            back(send.vm)
            assertKeepsItsPicture(send)
        }

    @Test fun aStarterOnceThePicturesHaveMovedKeepsTheStoredRowsPicture() =
        runBlocking {
            val send = heldBeforeTheRow("p.jpg")
            send.vm.sendStarter("What is rain?")
            assertKeepsItsPicture(send)
        }

    @Test fun aRowThatCantBeStoredGivesTheDraftItsPictureBack() =
        runBlocking {
            val send = heldBeforeTheRow("p.jpg") { error("disk full") }
            send.fail()
            eventually("the line") { send.vm.problem.shown.value != null }
            assertEquals(
                "That message couldn't be sent." to false,
                send.vm.problem.shown.value
                    ?.let { it.line.english to it.dismissible },
            )
            assertEquals(ComposerDraft("what is this?", listOf("p.jpg")), send.vm.composer.value)
            letAWrongActionLand()
            assertTrue("in the draft", images.draftFile("p.jpg").exists() && !images.file("p.jpg").exists())
            assertTrue("and no chat", chats.chats().first().isEmpty())
        }

    @Test fun aStarterOrAnEditThatReplacesTheDraftDeletesItsPictures() =
        runBlocking {
            reply("first answer")
            val vm = viewModel()
            vm.attached("starter.jpg")
            vm.sendStarter("What is rain?")
            eventually("deleted") { discarded.toList() == listOf("starter.jpg") }
            eventually("answered") {
                vm.handle.messages.value.size == 2 &&
                    vm.handle.messages.value
                        .all { it.state == MessageState.Done }
            }
            vm.attached("edit.jpg")
            vm.startEdit(
                vm.handle.messages.value
                    .first { it.kind == MessageKind.User }
                    .position,
            )
            eventually("deleted") { discarded.toList() == listOf("starter.jpg", "edit.jpg") }
        }

    @Test fun attachingKeepsAtMostFourAndRemovingForgets() =
        runBlocking {
            val vm = viewModel()
            repeat(4) { vm.attached("pic$it.jpg") }
            // a fifth and a sixth pick, with four in the bar, save nothing
            vm.attachWith { "pic4.jpg" }
            vm.attachWith { "pic5.jpg" }
            letAWrongActionLand()
            assertEquals(listOf("pic0.jpg", "pic1.jpg", "pic2.jpg", "pic3.jpg"), vm.composer.value.attachments)
            vm.removeAttachment("pic1.jpg")
            assertEquals(listOf("pic0.jpg", "pic2.jpg", "pic3.jpg"), vm.composer.value.attachments)
        }

    @Test fun picturesSentToAModelThatCantSeeKeepTheDraftAndSayWhy() =
        runBlocking {
            val vm = viewModel(plain)
            eventually("the model is known") {
                vm.header.value.name
                    .isNotEmpty()
            }
            vm.onText("what is this?")
            vm.attachWith { "pic.jpg" }
            eventually("attached") { vm.composer.value.attachments.size == 1 }
            vm.send()
            eventually("the limit line") {
                vm.limit.value
                    ?.line
                    ?.english
                    ?.contains("can't see images") == true
            }
            assertEquals("what is this?", vm.composer.value.text) // nothing was lost
            assertEquals(listOf("pic.jpg"), vm.composer.value.attachments)
            assertTrue(vm.rows.value.isEmpty())
        }

    @Test fun aPhotoThatCantBeOpenedLeavesAPlainLineNotACrash() =
        runBlocking {
            val vm = viewModel()
            vm.attachWith { throw IOException("not an image") }
            eventually("the line") { vm.problem.shown.value != null }
            assertEquals(
                "That photo couldn't be opened.",
                vm.problem.shown.value
                    ?.line
                    ?.english,
            )
            assertTrue(
                vm.composer.value.attachments
                    .isEmpty(),
            )
            vm.attachWith { "ok.jpg" }
            // the picture lands in the bar, then the line clears: from this thread they are seen one after the other
            eventually("attached, and the line gone") {
                vm.composer.value.attachments == listOf("ok.jpg") && vm.problem.shown.value == null
            }
        }

    @Test fun aPhotoThatLosesTheRaceForTheLastSlotIsDeleted() =
        runBlocking {
            val deleted = Collections.synchronizedList(mutableListOf<String>())
            testHub.install(swift)
            models.changed()
            settings.setLastModel(swift.toString())
            val vm =
                ChatViewModel(
                    engine.open(0),
                    flowOf(MessageStyle.Open),
                    { "x" },
                    { deleted += it },
                    draftThumbnail = { null },
                    savedState = SavedStateHandle(),
                    background = scope,
                ).also(viewModels::add)
            val gate = CompletableDeferred<Unit>()
            var n = 0
            repeat(5) {
                vm.attachWith {
                    gate.await()
                    "p${n++}.jpg"
                }
            } // five in flight at once, room for four
            gate.complete(Unit)
            eventually("four attached and one deleted") { vm.composer.value.attachments.size == 4 && deleted.size == 1 }
        }

    @Test fun whileEditingNoPhotoCanBeAdded() =
        runBlocking {
            reply("ok")
            val vm = viewModel()
            vm.onText("one")
            vm.send()
            eventually("answered") {
                vm.handle.messages.value.size == 2 &&
                    vm.handle.messages.value
                        .all { it.state == MessageState.Done }
            }
            vm.startEdit(
                vm.handle.messages.value
                    .first()
                    .position,
            )
            assertFalse(vm.composerNow().canAttach)
            // Main is unconfined and the save never suspends: a pick that were taken would be in the draft by now
            vm.attachWith { "late.jpg" }
            assertTrue(
                vm.composer.value.attachments
                    .isEmpty(),
            )
        }

    @Test fun aRestoredDraftDropsAPhotoWhoseFileIsGoneAndSaysSo() =
        runBlocking {
            val saved =
                SavedStateHandle(
                    mapOf("draft.text" to "look", "draft.images" to arrayListOf("kept.jpg", "gone.jpg")),
                )
            val vm = viewModel(saved = saved, draftPictureExists = { it == "kept.jpg" })
            assertEquals(listOf("kept.jpg"), vm.composer.value.attachments)
            assertEquals("look", vm.composer.value.text)
            assertEquals(
                "A photo in your draft is gone.",
                vm.problem.shown.value
                    ?.line
                    ?.english,
            )
            // the saved state is cleaned too, so the next restore doesn't say it again
            assertEquals(arrayListOf("kept.jpg"), saved.get<ArrayList<String>>("draft.images"))
        }

    @Test fun aRestoredDraftWithAllItsPhotosSaysNothing() =
        runBlocking {
            val saved = SavedStateHandle(mapOf("draft.images" to arrayListOf("a.jpg", "b.jpg")))
            val vm = viewModel(saved = saved)
            assertEquals(listOf("a.jpg", "b.jpg"), vm.composer.value.attachments)
            assertNull(vm.problem.shown.value)
        }

    @Test fun leavingTheChatClosesItsHandleAndDeletesTheUnsentPictures() =
        runBlocking {
            val deleted = Collections.synchronizedList(mutableListOf<String>())
            testHub.install(swift)
            models.changed()
            settings.setLastModel(swift.toString())
            val vm =
                ChatViewModel(
                    engine.open(0),
                    flowOf(MessageStyle.Open),
                    { "x" },
                    { deleted += it },
                    draftThumbnail = { null },
                    savedState = SavedStateHandle(),
                    background = scope,
                )
            vm.attachWith { "draft.jpg" }
            eventually("attached") { vm.composer.value.attachments == listOf("draft.jpg") }
            vm.clear()
            eventually("deleted") { deleted == listOf("draft.jpg") }
        }

    /** A chat whose deletions wait for [deleting], recorded in [deleted] once they run. */
    private fun slowDeleting(deleted: MutableList<String>, deleting: CompletableDeferred<Unit>): ChatViewModel {
        testHub.install(swift)
        models.changed()
        runBlocking { settings.setLastModel(swift.toString()) }
        return ChatViewModel(
            engine.open(0),
            flowOf(MessageStyle.Open),
            { "x" },
            {
                deleting.await()
                deleted += it
            },
            draftThumbnail = { null },
            savedState = SavedStateHandle(),
            background = scope,
        )
    }

    @Test fun aPictureRemovedAsTheChatClosesIsStillDeleted() =
        runBlocking {
            val deleted = Collections.synchronizedList(mutableListOf<String>())
            val deleting = CompletableDeferred<Unit>()
            val vm = slowDeleting(deleted, deleting)
            vm.attachWith { "removed.jpg" }
            eventually("attached") { vm.composer.value.attachments == listOf("removed.jpg") }
            vm.removeAttachment("removed.jpg")
            vm.clear()
            deleting.complete(Unit)
            eventually("deleted") { deleted == listOf("removed.jpg") }
        }

    @Test fun aPictureSavedAsTheChatClosesIsDeleted() =
        runBlocking {
            val deleted = Collections.synchronizedList(mutableListOf<String>())
            val vm = slowDeleting(deleted, CompletableDeferred(Unit))
            val saving = CompletableDeferred<Unit>()
            val saved = CompletableDeferred<Unit>()
            vm.attachWith {
                saving.await()
                "late.jpg".also { saved.complete(Unit) }
            }
            vm.clear()
            saving.complete(Unit)
            // a save the closing cancelled never ends, and its picture is never found again
            withTimeout(SAVE_ENDS) { saved.await() }
            eventually("nothing shows it, so it is deleted") { deleted == listOf("late.jpg") }
        }

    private companion object {
        /** A pause opens by itself long after any test: it bounds a blocked thread, and no test waits for it. */
        const val PAUSE_SECONDS = 60L

        /** Far longer than a picture the test hands over at once takes to be saved. */
        const val SAVE_ENDS = 5_000L
    }
}
