package com.suhel.llamabro.demo.ui.library

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import com.suhel.llamabro.demo.library.EmbedderDoesNotFit
import com.suhel.llamabro.demo.library.EmbedderFit
import com.suhel.llamabro.demo.library.ImportFailure
import com.suhel.llamabro.demo.library.LibraryActivity
import com.suhel.llamabro.demo.library.LibraryWork
import com.suhel.llamabro.demo.library.Mismatch
import com.suhel.llamabro.demo.library.QueuedFile
import com.suhel.llamabro.rag.DocumentInfo
import com.suhel.llamabro.rag.IngestProgress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The Library page's state over fake controls, and what its buttons do. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class LibraryViewModelTest : LibraryViewModelFixture() {
    // --- the embedder's card and the bar, one test per row of the state table (docs/design/demo-app.md §4)

    @Test fun noEmbedderOffersToGetItInTheBar() {
        embedder.download.value = EmbedderDownload.Absent
        val vm = viewModel()
        val page = vm.page()
        assertEquals(EmbedderCard.Missing(EMBEDDER, dotted("Needed to index and search", "36\u00A0MB")), page.embedder)
        assertEquals(LibraryBar(LibraryBar.Kind.Get, "Get ${dotted("BGE Small", "36\u00A0MB")}"), page.bar)
        assertTrue(page.empty)
        vm.getEmbedder()
        assertEquals(1, embedder.gets)
    }

    @Test fun gettingTheEmbedderShowsItsRealStageAndBytes() {
        embedder.download.value =
            arriving(DownloadStage.Downloading, 1f / 3, dotted("12 of 36\u00A0MB", "1\u00A0min left"))
        val page = viewModel().page()
        val view =
            DownloadView(DownloadStage.Downloading, "Q8_0", 1f / 3, dotted("12 of 36\u00A0MB", "1\u00A0min left"))
        assertEquals(EmbedderCard.Arriving(EMBEDDER, view), page.embedder)
        assertEquals(
            LibraryBar(LibraryBar.Kind.Add, "Add a document", "You can add documents once BGE Small is here."),
            page.bar,
        )
    }

    @Test fun anEmbedderWaitingItsTurnIsNotGet() {
        embedder.download.value = arriving(DownloadStage.Waiting, 0f, "Waiting to start")
        val view = DownloadView(DownloadStage.Waiting, "Q8_0", 0f, "Waiting to start")
        assertEquals(EmbedderCard.Arriving(EMBEDDER, view), viewModel().page().embedder)
    }

    @Test fun aPausedDownloadIsResumedNeverOfferedAsGet() {
        embedder.download.value = arriving(DownloadStage.Paused, 1f / 3, "12 of 36\u00A0MB")
        val vm = viewModel()
        val page = vm.page()
        assertEquals(DownloadStage.Paused, (page.embedder as EmbedderCard.Arriving).view.stage)
        assertEquals(LibraryBar.Kind.Add, page.bar.kind)
        assertEquals("You can add documents once BGE Small is here.", page.bar.blockedBy)
        vm.getEmbedder()
        assertEquals(1, embedder.gets)

        // resumed: the same download arrives again
        embedder.download.value = arriving(DownloadStage.Downloading, 0.4f, "14 of 36\u00A0MB")
        assertEquals(DownloadStage.Downloading, (vm.page().embedder as EmbedderCard.Arriving).view.stage)
        vm.pauseEmbedder()
        assertEquals(1, embedder.pauses)
    }

    @Test fun aFailedDownloadSaysWhyAndOffersTryAgain() {
        val why = dotted("The connection dropped", "12 of 36\u00A0MB kept")
        embedder.download.value = arriving(DownloadStage.Stopped, 1f / 3, why)
        val page = viewModel().page()
        val card = page.embedder as EmbedderCard.Arriving
        assertTrue(card.stopped)
        assertEquals(why, card.view.detail)
        assertEquals("You can add documents once BGE Small is here.", page.bar.blockedBy)
    }

    @Test fun stoppingTheDownloadThatWontStopSaysSo() {
        embedder.download.value = arriving(DownloadStage.Downloading, 0.2f, "7 of 36\u00A0MB")
        val vm = viewModel()
        vm.stopEmbedder()
        assertNull(vm.page().notice)
        embedder.stopped = false
        vm.stopEmbedder()
        assertEquals(
            PageNotice("Couldn't stop getting BGE Small.", "The download is still going."),
            vm.page().notice,
        )
    }

    @Test fun checkingTheFitStillLetsYouAdd() {
        embedder.ask(null)
        val page = viewModel().page()
        assertEquals(EmbedderCard.Checking(EMBEDDER, "Checking it fits in memory."), page.embedder)
        assertEquals(LibraryBar(LibraryBar.Kind.Add, "Add a document"), page.bar)
    }

    @Test fun readyAndEmptyExplainsItself() {
        val page = viewModel().page()
        assertEquals(ready, page.embedder)
        assertEquals(LibraryBar(LibraryBar.Kind.Add, "Add a document"), page.bar)
        assertTrue(page.empty)
        assertNull(page.notice)
    }

    @Test fun documentsSayTheirKindAndPassagesAndTheTotalIsTheLabelsNote() {
        library.documents.value =
            listOf(
                DocumentInfo("a", "Fern care guide", "Fern care guide.md", 6),
                DocumentInfo("b", "Tax notes", "tax.TXT", 1),
                DocumentInfo("c", "Pasted", null, 12),
            )
        val page = viewModel().page()
        assertFalse(page.empty)
        assertEquals("19\u00A0passages", page.passages)
        assertEquals(
            listOf(
                LibraryItem.Document("a", "Fern care guide", dotted("Markdown", "6\u00A0passages"), removable = true),
                LibraryItem.Document("b", "Tax notes", dotted("Text", "1\u00A0passage"), removable = true),
                LibraryItem.Document("c", "Pasted", "12\u00A0passages", removable = true),
            ),
            page.items,
        )
    }

    @Test fun removeDropsItAndSaysSoByNameWhenItFails() {
        library.documents.value = listOf(DocumentInfo("a", "Handbook", "a.md", 1), DocumentInfo("b", "Notes", null, 12))
        val vm = viewModel()
        vm.remove("a")
        assertEquals(listOf("a"), library.removed)
        assertEquals(listOf("b"), vm.page().items.map { it.id })

        library.removeFails = true
        vm.remove("b")
        // no "Try again" in it: its one action is OK
        assertEquals(PageNotice("Couldn't remove Notes.", "It is still in the library."), vm.page().notice)
        vm.dismissNotice()
        assertNull(vm.page().notice)
    }

    @Test fun removingTheEmbedderThatWontGoSaysSo() {
        val vm = viewModel()
        vm.removeEmbedder()
        assertNull(vm.page().notice)
        embedder.removed = false
        vm.removeEmbedder()
        assertEquals(PageNotice("Couldn't remove BGE Small.", "It is still on the phone."), vm.page().notice)
    }

    @Test fun theEmbedderCanBeRemovedOnlyWhenNothingHoldsIt() {
        val vm = viewModel()
        assertTrue(vm.page().embedder.removable())
        embedder.inUse.value = true
        assertFalse("a search or a chat's turn holds it", vm.page().embedder.removable())
        embedder.inUse.value = false
        library.activity.value = LibraryActivity(work = LibraryWork.Import(QueuedFile("x", "x.md")))
        assertFalse("an import holds it", vm.page().embedder.removable())
        library.activity.value = LibraryActivity()
        assertTrue(vm.page().embedder.removable())
    }

    private fun EmbedderCard.removable() = (this as EmbedderCard.Ready).removable

    // --- importing: the file and its step, from the library's own activity

    @Test fun anImportShowsItsFileAndStep() {
        fun adding(detail: String, progress: Float, stoppable: Boolean = true) =
            LibraryItem.Adding(notes.toString(), "notes", detail, progress, stoppable = stoppable)
        val vm = viewModel()
        importing()
        // the file's name without its extension, and its own id
        assertEquals(adding("Reading", 0f), vm.page().items.single())
        assertEquals(
            "Add stays on: more files wait their turn",
            LibraryBar(LibraryBar.Kind.Add, "Add a document"),
            vm.page().bar,
        )
        assertFalse("the import holds the embedder", vm.page().embedder.removable())

        importing(IngestProgress.Chunked(4))
        assertEquals(adding(dotted("Indexing", "0 of 4\u00A0passages"), 0f), vm.page().items.single())
        importing(IngestProgress.Embedded(3, 4))
        assertEquals(adding(dotted("Indexing", "3 of 4\u00A0passages"), 0.75f), vm.page().items.single())
        importing(IngestProgress.Embedded(4, 4), LibraryWork.Import.Stop.TooLate)
        assertEquals(
            "from the last batch on it can't be stopped",
            adding(dotted("Indexing", "4 of 4\u00A0passages"), 1f, stoppable = false),
            vm.page().items.single(),
        )
    }

    @Test fun aStopThatIsAcceptedSaysStoppingAndTakesTheCrossAway() {
        val vm = viewModel()
        importing(IngestProgress.Embedded(1, 4), LibraryWork.Import.Stop.Asked)
        assertEquals(
            LibraryItem.Adding(notes.toString(), "notes", "Stopping", 0.25f, stoppable = false),
            vm.page().items.single(),
        )
    }

    @Test fun aPageOpenedDuringAnImportShowsItAndCanStopIt() {
        viewModel().page()
        importing(IngestProgress.Chunked(4))
        val back = viewModel()
        assertEquals(
            notes.toString(),
            back
                .page()
                .items
                .single()
                .id,
        )
        back.cancelImport(notes.toString())
        assertEquals(listOf(notes.toString()), library.cancelled)
    }

    @Test fun severalFilesAreHandedToTheLibraryInTheOrderPicked() {
        viewModel().import(listOf("a.md", "b.md").map { Uri.parse("content://files/$it") })
        assertEquals(listOf("a.md", "b.md"), library.imported.map { it.second })
    }

    @Test fun aNameThatCannotBeReadDoesNotStopTheFilesAfterIt() {
        val vm = viewModel()
        val broken = Uri.parse("content://files/broken.md")
        val fine = Uri.parse("content://files/fine.md")
        library.nameFails = true
        vm.import(listOf(broken, fine))
        assertEquals(listOf("broken.md", "fine.md"), library.imported.map { it.second })
    }

    // --- failures are the library's: a row each, with a fixed sentence, that stays until dismissed

    @Test fun eachFailureReasonHasItsOwnSentenceAndNoExceptionTextAppears() {
        val sentences =
            mapOf(
                ImportFailure.Reason.Unsupported to "Only text, Markdown and PDF.",
                ImportFailure.Reason.PdfTooLarge to "Its text is larger than 8\u00A0MB.",
                ImportFailure.Reason.PdfNoText to "It has no text. It may be a scan.",
                ImportFailure.Reason.PdfProtected to
                    "It's password-protected or uses security this phone can't read.",
                ImportFailure.Reason.NoPdfReader to "Reading PDFs needs Android 12 with a recent system update.",
                ImportFailure.Reason.TooLarge to "It's larger than 8\u00A0MB.",
                ImportFailure.Reason.NoText to "It has no text.",
                ImportFailure.Reason.Unreadable to "It couldn't be opened.",
                ImportFailure.Reason.RebuildRunning to "The library is being rebuilt.",
                ImportFailure.Reason.NeedsRebuild to "Rebuild the index first.",
                ImportFailure.Reason.NoMemory to "Not enough memory for BGE Small.",
                ImportFailure.Reason.Other to "Something went wrong while indexing it.",
            )
        val vm = viewModel()
        for ((reason, sentence) in sentences) {
            library.activity.value = LibraryActivity(failures = listOf(ImportFailure("id", "scan.pdf", reason)))
            assertEquals(LibraryItem.Failed("id", "scan.pdf", "Couldn't add.", sentence), vm.page().items.single())
        }
    }

    @Test fun aFailedFilesRowsAreTheLibrarysSoAPageLeftAndReopenedStillShowsThem() {
        library.activity.value =
            LibraryActivity(failures = listOf(ImportFailure("id", "blank.txt", ImportFailure.Reason.NoText)))
        viewModel().page()
        val back = viewModel()
        assertEquals(
            "blank.txt",
            back
                .page()
                .items
                .single()
                .title,
        )
        back.dismissFailure("id")
        assertEquals(listOf("id"), library.dismissed)
        assertEquals(emptyList<LibraryItem>(), back.page().items)
    }

    @Test fun aRowIsListedInOrderDocumentsThenAddingThenWaitingThenFailed() {
        library.documents.value = listOf(DocumentInfo("a", "Handbook", "a.md", 2))
        library.activity.value =
            LibraryActivity(
                work = LibraryWork.Import(QueuedFile("w", "work.md")),
                waiting = listOf(QueuedFile("q", "queued.md")),
                failures = listOf(ImportFailure("f", "bad.pdf", ImportFailure.Reason.Unsupported)),
            )
        assertEquals(listOf("a", "w", "q", "f"), viewModel().page().items.map { it.id })
    }

    // --- the three causes of "doesn't fit", each with the one fix that matches it

    @Test fun doesNotFitBesideTheLoadedChatModelSaysItIsInMemoryAndOffersToUnloadIt() {
        // the chat model the cause names is in memory
        embedder.chatModel.value = "Qwen3.5 0.8B"
        embedder.ask(EmbedderFit.DoesNotFit("Qwen3.5 0.8B", 44_000_000, 30_000_000, besideLoaded = true))
        val vm = viewModel()
        val page = vm.page()
        assertEquals(
            EmbedderCard.DoesNotFit(
                EMBEDDER,
                "Needs 44\u00A0MB of memory, and 30\u00A0MB is free beside Qwen3.5 0.8B.",
                Remedy(
                    Remedy.Kind.Unload,
                    "Qwen3.5 0.8B is in memory",
                    "The next chat loads it again.",
                    action = "Unload",
                ),
            ),
            page.embedder,
        )
        assertEquals("Adding needs room in memory for BGE Small.", page.bar.blockedBy)
        vm.unloadChatModel()
        assertEquals(1, embedder.unloads)
    }

    @Test fun unloadingWaitsForAReplyAndTheCardClearsOnceTheFitIsAskedAgain() {
        // the chat model the cause names is in memory
        embedder.chatModel.value = "Qwen3.5 0.8B"
        embedder.ask(EmbedderFit.DoesNotFit("Qwen3.5 0.8B", 44_000_000, 30_000_000, besideLoaded = true))
        embedder.replying.value = true
        val vm = viewModel()
        val remedy = (vm.page().embedder as EmbedderCard.DoesNotFit).remedy ?: error("no remedy")
        assertEquals("A reply is using it.", remedy.detail)
        assertNull("nothing to press while a reply holds it", remedy.action)

        // the reply ended and the chat model was unloaded: the fit is asked again, and fits
        embedder.replying.value = false
        embedder.ask(EmbedderFit.Fits)
        assertEquals(ready, vm.page().embedder)
        assertEquals(LibraryBar(LibraryBar.Kind.Add, "Add a document"), vm.page().bar)
    }

    @Test fun aRefusalThenTheCauseFixedShowsFitsAndAddEnabled() {
        // the chat model the cause names is in memory
        embedder.chatModel.value = "Qwen3.5 0.8B"
        val vm = viewModel()
        vm.page()
        // an import found no room beside the chat model
        embedder.memory = EmbedderFit.DoesNotFit("Qwen3.5 0.8B", 44_000_000, 30_000_000, besideLoaded = true)
        embedder.refused()
        assertTrue(vm.page().embedder is EmbedderCard.DoesNotFit)
        assertEquals("Adding needs room in memory for BGE Small.", vm.page().bar.blockedBy)

        // Unload: the chat model goes, the fit is asked again
        vm.unloadChatModel()
        embedder.memory = EmbedderFit.Fits
        embedder.ask(embedder.memory)
        assertEquals(ready, vm.page().embedder)
        assertEquals(LibraryBar(LibraryBar.Kind.Add, "Add a document"), vm.page().bar)
    }

    @Test fun aLateRefusalFromBeforeTheUnloadStillEndsWithTheFreshAnswer() {
        // the chat model the cause names is in memory
        embedder.chatModel.value = "Qwen3.5 0.8B"
        val vm = viewModel()
        vm.page()
        embedder.memory = EmbedderFit.DoesNotFit("Qwen3.5 0.8B", 44_000_000, 30_000_000, besideLoaded = true)
        embedder.refused()
        vm.unloadChatModel()
        embedder.memory = EmbedderFit.Fits
        embedder.ask(embedder.memory)
        // an import that began before the unload is refused only now: it asks again, and the memory is what it is
        embedder.refused()
        assertEquals(ready, vm.page().embedder)
        assertEquals(LibraryBar(LibraryBar.Kind.Add, "Add a document"), vm.page().bar)
    }

    @Test fun unloadingTheDefaultModelCanEndInChangeTheDefaultModelAndTheCopyStaysTrue() {
        // the chat model the cause names is in memory
        embedder.chatModel.value = "Qwen3.5 0.8B"
        val vm = viewModel()
        embedder.ask(EmbedderFit.DoesNotFit("Qwen3.5 0.8B", 44_000_000, 1_000_000, besideLoaded = true))
        assertEquals(Remedy.Kind.Unload, ((vm.page().embedder as EmbedderCard.DoesNotFit).remedy)?.kind)

        // it was the default model: once it is out of memory its room is kept for it, which still leaves too little
        vm.unloadChatModel()
        embedder.ask(EmbedderFit.DoesNotFit("Qwen3.5 0.8B", 44_000_000, 1_000_000, besideLoaded = false))
        val card = vm.page().embedder as EmbedderCard.DoesNotFit
        assertEquals("Needs 44\u00A0MB of memory. With room kept for Qwen3.5 0.8B, 1\u00A0MB is left.", card.detail)
        assertEquals(
            Remedy(Remedy.Kind.ChangeDefault, "Change the default model", "Room is kept for it, so a chat can load."),
            card.remedy,
        )
    }

    // --- a cause that names the chat model in memory is true only while that model is in memory

    private val qwenInMemory = EmbedderFit.DoesNotFit("Qwen3.5 0.8B", 44_000_000, 30_000_000, besideLoaded = true)

    @Test fun afterAnUnloadTheCauseIsNotShownUntilTheNewAnswerComesAndThenFitsReplacesIt() {
        val vm = viewModel()
        embedder.chatModel.value = "Qwen3.5 0.8B"
        embedder.ask(qwenInMemory)
        assertEquals(Remedy.Kind.Unload, (vm.page().embedder as EmbedderCard.DoesNotFit).remedy?.kind)

        // Unload: the host says nothing is loaded, the new answer has not come
        embedder.chatModel.value = null
        val checking = vm.page().embedder
        assertEquals(EmbedderCard.Checking(EMBEDDER, "Checking it fits in memory.", rechecking = true), checking)
        assertEquals(
            "Add stays off, for a true reason, and no Unload does nothing",
            LibraryBar(LibraryBar.Kind.Add, "Add a document", "Checking that BGE Small fits in memory."),
            vm.page().bar,
        )

        embedder.ask(EmbedderFit.Fits)
        assertEquals(ready, vm.page().embedder)
        assertEquals(LibraryBar(LibraryBar.Kind.Add, "Add a document"), vm.page().bar)
    }

    @Test fun afterAnUnloadOfTheDefaultModelTheNewAnswerCanBeChangeTheDefaultModel() {
        val vm = viewModel()
        embedder.chatModel.value = "Qwen3.5 0.8B"
        embedder.ask(qwenInMemory)
        embedder.chatModel.value = null
        assertTrue((vm.page().embedder as EmbedderCard.Checking).rechecking)

        embedder.ask(EmbedderFit.DoesNotFit("Qwen3.5 0.8B", 44_000_000, 1_000_000, besideLoaded = false))
        val card = vm.page().embedder as EmbedderCard.DoesNotFit
        assertEquals(Remedy.Kind.ChangeDefault, card.remedy?.kind)
    }

    @Test fun aDifferentModelLoadingInBetweenAlsoStopsTheCauseFromShowing() {
        val vm = viewModel()
        embedder.chatModel.value = "Qwen3.5 0.8B"
        embedder.ask(qwenInMemory)
        embedder.chatModel.value = "Gemma 3 4B"
        assertTrue((vm.page().embedder as EmbedderCard.Checking).rechecking)

        embedder.ask(EmbedderFit.DoesNotFit("Gemma 3 4B", 44_000_000, 10_000_000, besideLoaded = true))
        val remedy = (vm.page().embedder as EmbedderCard.DoesNotFit).remedy
        assertEquals("Gemma 3 4B is in memory", remedy?.title)
    }

    @Test fun aRefusalFromBeforeAnUnloadStillShowsNothingStaleWhileTheModelIsOut() {
        val vm = viewModel()
        embedder.chatModel.value = null
        // the answer names a model that is not in memory (it came from before the unload)
        embedder.ask(qwenInMemory)
        assertTrue(vm.page().embedder is EmbedderCard.Checking)
    }

    @Test fun aRefusalIsNotReplayedWhenThePageIsOpenedAgain() {
        val first = viewModel()
        first.page()
        embedder.memory = EmbedderFit.DoesNotFit(null, 44_000_000, 1_000_000)
        embedder.refused()
        // the page comes back: the fit is asked afresh, and its newest answer is what shows
        embedder.memory = EmbedderFit.Fits
        embedder.ask(embedder.memory)
        val back = viewModel()
        assertEquals(ready, back.page().embedder)
    }

    @Test fun doesNotFitWithRoomKeptForTheDefaultModelOffersToChangeIt() {
        embedder.ask(EmbedderFit.DoesNotFit("Qwen3.5 0.8B", 44_000_000, 1_000_000))
        assertEquals(
            EmbedderCard.DoesNotFit(
                EMBEDDER,
                "Needs 44\u00A0MB of memory. With room kept for Qwen3.5 0.8B, 1\u00A0MB is left.",
                Remedy(
                    Remedy.Kind.ChangeDefault,
                    "Change the default model",
                    "Room is kept for it, so a chat can load.",
                ),
            ),
            viewModel().page().embedder,
        )
    }

    @Test fun doesNotFitWithNoChatModelOffersNothingItCouldDo() {
        embedder.ask(EmbedderFit.DoesNotFit(null, 44_000_000, 1_000_000))
        assertEquals(
            EmbedderCard.DoesNotFit(EMBEDDER, "Needs 44\u00A0MB of memory, and 1\u00A0MB is free.", remedy = null),
            viewModel().page().embedder,
        )
    }

    @Test fun doesNotFitWithAnUnknownBudgetDoesNotInventAFigure() {
        // the chat model the cause names is in memory
        embedder.chatModel.value = "Qwen3.5 0.8B"
        embedder.ask(EmbedderFit.DoesNotFit("Qwen3.5 0.8B", 44_000_000, null, besideLoaded = true))
        val card = viewModel().page().embedder as EmbedderCard.DoesNotFit
        assertEquals("Needs 44\u00A0MB of memory, and there isn't that much free beside Qwen3.5 0.8B.", card.detail)
    }

    // --- another embedder built the index, and the rebuild

    @Test fun anotherEmbedderBuiltItOffersTheRebuildAndTakesTheDeleteGlyphAway() {
        library.documents.value =
            listOf(DocumentInfo("a", "Handbook", "a.md", 2), DocumentInfo("b", "Notes", "b.md", 1))
        library.mismatch.value = Mismatch(built = "bge-small-en-v1.5-f16", wanted = EMBEDDER)
        val vm = viewModel()
        val page = vm.page()
        assertEquals(
            EmbedderCard.Mismatch(
                EMBEDDER,
                "Built by another embedder. Rebuild to search.",
                "Rebuilding indexes your 2\u00A0documents again with BGE Small. Nothing is deleted.",
            ),
            page.embedder,
        )
        assertEquals(LibraryBar(LibraryBar.Kind.Rebuild, "Rebuild the index"), page.bar)
        assertEquals(listOf(false, false), page.items.map { (it as LibraryItem.Document).removable })

        val rebuilt = CompletableDeferred<Unit>()
        library.rebuilding = { rebuilt.await() }
        vm.rebuild()
        assertEquals(1, library.rebuilds)
        library.activity.value = LibraryActivity(LibraryWork.Rebuild(IngestProgress.Embedded(1, 3)))
        val rebuilding = vm.page()
        assertEquals(
            EmbedderCard.Rebuilding(EMBEDDER, dotted("Rebuilding", "1 of 3\u00A0passages"), 1f / 3),
            rebuilding.embedder,
        )
        assertEquals(
            LibraryBar(LibraryBar.Kind.Add, "Add a document", "You can add documents once the rebuild is done."),
            rebuilding.bar,
        )
        assertEquals(emptyList<LibraryItem>(), rebuilding.items.filter { it !is LibraryItem.Document })

        library.mismatch.value = null
        rebuilt.complete(Unit)
        assertEquals(ready, vm.page().embedder)
        assertEquals(listOf(true, true), vm.page().items.map { (it as LibraryItem.Document).removable })
    }

    @Test fun aRebuildRefusedForRoomSaysSoWhenTheNewAskSaysItFits() {
        library.mismatch.value = Mismatch(built = "other", wanted = EMBEDDER)
        library.rebuilding = {
            embedder.refused()
            throw EmbedderDoesNotFit(EmbedderFit.DoesNotFit(null, 44_000_000, 1_000_000))
        }
        embedder.memory = EmbedderFit.Fits
        val vm = viewModel()
        vm.rebuild()
        assertEquals(
            PageNotice("Couldn't rebuild the index.", "Not enough memory for BGE Small."),
            vm.page().notice,
        )
        assertEquals("nothing retries by itself", 1, library.rebuilds)
        assertEquals(LibraryBar.Kind.Rebuild, vm.page().bar.kind)
    }

    @Test fun aRebuildRefusedForRoomShowsTheNoticeAndTheNoRoomCardWhenTheNewAskSaysSo() {
        library.mismatch.value = Mismatch(built = "other", wanted = EMBEDDER)
        library.rebuilding = {
            embedder.refused()
            throw EmbedderDoesNotFit(EmbedderFit.DoesNotFit(null, 44_000_000, 1_000_000))
        }
        embedder.memory = EmbedderFit.DoesNotFit(null, 44_000_000, 1_000_000)
        val vm = viewModel()
        vm.rebuild()
        assertTrue(vm.page().embedder is EmbedderCard.DoesNotFit)
        assertEquals("Couldn't rebuild the index.", vm.page().notice?.lead)
    }

    @Test fun aRebuildThatFailsSaysSoAndKeepsOfferingIt() {
        library.mismatch.value = Mismatch(built = "other", wanted = EMBEDDER)
        library.rebuilding = { throw java.io.IOException("no space") }
        val vm = viewModel()
        vm.rebuild()
        val page = vm.page()
        assertEquals(PageNotice("Couldn't rebuild the index.", "Nothing was deleted."), page.notice)
        assertEquals(LibraryBar.Kind.Rebuild, page.bar.kind)
    }
}
