package com.suhel.llamabro.demo.ui.models

import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.models.Cached
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.ModelRemover
import com.suhel.llamabro.demo.models.RepoFile
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.text.englishOrNull
import com.suhel.llamabro.demo.ui.clear
import com.suhel.llamabro.demo.ui.shutDown
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.coroutines.EmptyCoroutineContext

/** What a card does with the model on the phone: removing it, safely, and using it for new chats. */
@OptIn(ExperimentalCoroutinesApi::class)
class ModelCardOnPhoneTest {
    private val main = UnconfinedTestDispatcher()
    private val viewModels = mutableListOf<ModelSheetViewModel>()
    private val models = FakeModelLibrary()
    private val hub = FakeHubCard()
    private val pinned = mutableListOf<String>()
    private var served: HfModel? = null
    private var stops = 0
    private var stopping: suspend () -> Unit = {}

    private val entry = Catalog.suggested[2]
    private val q4 = LibraryModel(entry.key, entry.realName, entry.modelBytes, null, false, entry.mmprojBytes)
    private val q8 = q4.copy(key = HfModel.parse("${entry.key.repo}:Q8_0"), sizeBytes = 4_500_000_000)

    @Before fun setUpMain() = Dispatchers.setMain(main)

    @After fun stop() {
        shutDown(main, viewModels)
    }

    /** The app's scope, apart from the card's: what it runs waits for [runAppScope]. */
    private val appScope = TestCoroutineScheduler()

    private fun runAppScope() = appScope.advanceUntilIdle()

    private val background = CoroutineScope(StandardTestDispatcher(appScope))
    private val remover =
        ModelRemover(models, background, { served }) {
            stopping()
            stops++
            served = null
        }

    private fun card(row: ModelEntry = ModelEntry.of(q4)) =
        ModelSheetViewModel(
            row,
            hub,
            models,
            { DeviceFacts(8L shl 30, DeviceKind.Cpu) },
            work = EmptyCoroutineContext,
            remover = remover,
            pinDefault = { pinned += it },
            background = background,
        ).also { viewModels += it }

    private val ModelSheetViewModel.foot get() = view.value?.foot
    private val shelf get() =
        models.shelf.value
            .orEmpty()
            .map { it.key }

    @Test fun removeAsksAndDeletesOnlyOnceConfirmed() {
        models.shelf.value = listOf(q4)
        val vm = card()
        vm.askRemove()
        val asked = checkNotNull(vm.removing.value)
        assertEquals("Remove Qwen3.5\u00A04B?", asked.title.english)
        assertTrue(asked.text.english, "3.4\u00A0GB" in asked.text.english)
        vm.keepModel()
        assertNull(vm.removing.value)
        assertEquals("Cancel keeps it", listOf(q4.key), shelf)

        vm.askRemove()
        vm.confirmRemove()
        runAppScope()
        assertEquals(emptyList<HfModel>(), shelf)
        assertNull(vm.removing.value)
        assertEquals(
            "Not on this phone",
            vm.view.value
                ?.state
                ?.text
                .englishOrNull,
        )
    }

    /** With several sizes on the phone the question names the one it removes, and the others stay. */
    @Test fun oneOfSeveralSizesIsNamedAndAloneRemoved() {
        models.shelf.value = listOf(q4, q8)
        val vm = card(ModelEntry.of(q8))
        assertEquals(
            "On this phone\u00A0· Q8_0\u00A0· 5.2\u00A0GB",
            vm.view.value
                ?.state
                ?.text
                .englishOrNull,
        )
        vm.askRemove()
        assertEquals(
            "Remove Qwen3.5 4B\u00A0Q8_0?",
            vm.removing.value
                ?.title
                ?.english,
        )
        vm.confirmRemove()
        runAppScope()
        assertEquals(listOf(q4.key), shelf)
        assertEquals(q4, (vm.foot as CardFoot.OnPhone).model)
    }

    @Test fun theServedModelAsksToStopServingAlsoWhenServingBeganAfterTheQuestion() {
        models.shelf.value = listOf(q4)
        val vm = card()
        vm.askRemove()
        assertEquals(RemoveQuestion.Remove(q4), vm.removing.value)
        served = q4.key
        vm.confirmRemove()
        runAppScope()
        assertEquals(RemoveQuestion.StopServing(q4), vm.removing.value)
        assertEquals("nothing deleted while it is served", listOf(q4.key), shelf)
        vm.confirmRemove()
        runAppScope()
        assertEquals(1, stops)
        assertEquals(emptyList<HfModel>(), shelf)
    }

    @Test fun aServerThatMovedToAnotherModelIsNotStopped() {
        models.shelf.value = listOf(q4, q8)
        served = q4.key
        val vm = card()
        vm.askRemove()
        served = q8.key
        vm.confirmRemove()
        runAppScope()
        assertEquals("the question named only Q4_K_M", 0, stops)
        assertEquals(listOf(q8.key), shelf)
    }

    /** Closing the card after the confirm can't leave serving stopped and the model still on the phone. */
    @Test fun aConfirmedRemovalFinishesThoughTheCardCloses() {
        models.shelf.value = listOf(q4)
        served = q4.key
        val gate = CompletableDeferred<Unit>()
        stopping = { gate.await() }
        val vm = card()
        vm.askRemove()
        vm.confirmRemove()
        runAppScope()
        vm.clear()
        gate.complete(Unit)
        runAppScope()
        assertEquals(1, stops)
        assertEquals(emptyList<HfModel>(), shelf)
    }

    /** Only removing was agreed to: serving that starts before the removal runs is not stopped, and the card asks. */
    @Test fun servingThatStartsBeforeTheRemovalRunsIsNotStoppedAndTheCardAsksAgain() {
        models.shelf.value = listOf(q4)
        val vm = card()
        vm.askRemove()
        vm.confirmRemove()
        served = q4.key
        runAppScope()
        assertEquals(0, stops)
        assertEquals(listOf(q4.key), shelf)
        assertEquals(RemoveQuestion.StopServing(q4), vm.removing.value)
        vm.confirmRemove()
        runAppScope()
        assertEquals(1, stops)
        assertEquals(emptyList<HfModel>(), shelf)
    }

    @Test fun servingThatStartsAfterTheCardClosedIsLeftAlone() {
        models.shelf.value = listOf(q4)
        val vm = card()
        vm.askRemove()
        vm.confirmRemove()
        vm.clear()
        served = q4.key
        runAppScope()
        assertEquals(0, stops)
        assertEquals(listOf(q4.key), shelf)
    }

    /** A failed removal is said on the card that asked, and kept for the next screen when that card has closed. */
    @Test fun aFailedRemovalIsKeptUntilAScreenShowsItAndItIsClosed() {
        models.shelf.value = listOf(q4)
        models.removes = false
        val vm = card()
        vm.askRemove()
        vm.confirmRemove()
        vm.clear()
        runAppScope()
        val problem = "Couldn't remove Qwen3.5 4B." to "Try again."
        val again = card()
        assertEquals(problem, again.problem.value?.let { it.lead.english to it.text.english })
        assertNull("another model's card", card(ModelEntry.of(Catalog.suggested[0])).problem.value)
        again.dismissProblem()
        assertNull(again.problem.value)

        again.askRemove()
        again.confirmRemove()
        runAppScope()
        assertEquals(problem, again.problem.value?.let { it.lead.english to it.text.english })
        models.removes = true
        again.askRemove()
        again.confirmRemove()
        runAppScope()
        assertNull("the next try takes it away", again.problem.value)
        assertEquals(emptyList<HfModel>(), shelf)
    }

    /** The question went with the foot it was asked in; it doesn't come back with it. */
    @Test fun aQuestionWhoseModelLeftTheFootIsForgotten() {
        models.shelf.value = listOf(q4)
        val vm = card()
        vm.askRemove()
        models.status(q8.key).value = DownloadStatus.Downloading(1, 10, null, null)
        models.queue.value = listOf(q8.key)
        assertNull(vm.removing.value)
        models.queue.value = emptyList()
        models.status(q8.key).value = DownloadStatus.Absent
        assertEquals(q4, (vm.foot as CardFoot.OnPhone).model)
        assertNull(vm.removing.value)
    }

    @Test fun aDownloadOfAnotherSizeOffersNoRemoveAndDropsTheQuestion() {
        models.shelf.value = listOf(q4)
        val vm = card()
        vm.askRemove()
        models.status(q8.key).value = DownloadStatus.Downloading(1, 10, null, null)
        models.queue.value = listOf(q8.key)
        assertTrue(vm.foot is CardFoot.Download)
        assertNull("the foot no longer shows the model it asked about", vm.removing.value)
        vm.confirmRemove()
        runAppScope()
        assertEquals(listOf(q4.key), shelf)
    }

    /** A file that has just landed beside another size is not mistaken for it: neither its size nor its Remove. */
    @Test fun aLandedFileNotYetListedCantBeRemovedAsAnother() {
        models.shelf.value = listOf(q4)
        models.status(q8.key).value = DownloadStatus.Complete
        models.queue.value = listOf(q8.key)
        val vm = card(ModelEntry.downloading(q8.key, null))
        assertNull((vm.foot as CardFoot.OnPhone).model)
        vm.askRemove()
        assertNull(vm.removing.value)
    }

    @Test fun useForNewChatsIsOfferedUntilItIsTheDefault() {
        models.shelf.value = listOf(q4)
        val vm = card()
        assertTrue((vm.foot as CardFoot.OnPhone).canBeDefault)
        vm.useForNewChats()
        runAppScope()
        assertEquals(listOf(q4.key.toString()), pinned)
        models.shelf.value = listOf(q4.copy(isDefault = true))
        assertFalse((vm.foot as CardFoot.OnPhone).canBeDefault)
    }

    /** Another embedding model can be removed, not chatted with; the Library's own only on the Library page. */
    @Test fun aModelThatCantChatOffersOnlyRemoveAndTheLibrarysEmbedderNothing() {
        val other = HfModel.parse("nomic-ai/nomic-embed-text-v1.5-GGUF:Q8_0")
        val embedder = LibraryModel(other, "Nomic Embed", 140_000_000, null, false)
        val librarys = LibraryModel(Catalog.embedder.key, "BGE Small", 36_685_152, null, false)
        models.shelf.value = listOf(embedder, librarys)
        val foot = card(ModelEntry.of(embedder)).foot
        assertEquals(CardFoot.OnPhone(embedder, chats = false, another = false), foot)
        assertFalse((foot as CardFoot.OnPhone).canBeDefault)
        assertEquals(CardFoot.CantChat, card(ModelEntry.of(librarys)).foot)
    }

    /** The button never names a quant: the list above it does (D252); one size here is named by its quant. */
    @Test fun theButtonNamesNoQuantAndTheListDoes() {
        hub.files.value =
            Cached(
                listOf(
                    RepoFile("a-IQ3_XXS.gguf", "IQ3_XXS", 1_000_000_000),
                    RepoFile("a-Q4_K_M.gguf", "Q4_K_M", entry.modelBytes),
                    RepoFile("a-Q8_0.gguf", "Q8_0", 4_500_000_000),
                ),
                false,
                null,
            )
        val absent = card(ModelEntry.of(entry))
        models.shelf.value = emptyList()
        for (quant in listOf("IQ3_XXS", "Q4_K_M", "Q8_0")) {
            absent.select(quant)
            assertEquals("Download", (absent.foot as CardFoot.Get).lead.english)
            assertTrue(
                quant in
                    absent.view.value!!
                        .choice!!
                        .quants
                        .map { it.quant },
            )
        }
        models.shelf.value = listOf(q4)
        val here = card()
        here.getAnotherSize()
        val view = checkNotNull(here.view.value)
        assertEquals("Download", (view.foot as CardFoot.Get).lead.english)
        assertFalse(
            "one size here: the state line names none",
            "Q" in
                view.state.text.englishOrNull
                    .orEmpty(),
        )
        assertEquals("Q4_K_M is already on this phone.", view.choice?.alreadyHere.englishOrNull)
    }
}
