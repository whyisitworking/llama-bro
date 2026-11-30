package com.suhel.llamabro.demo.ui.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.library.EmbedderDoesNotFit
import com.suhel.llamabro.demo.library.EmbedderFit
import com.suhel.llamabro.demo.library.Mismatch
import com.suhel.llamabro.demo.ui.keepAlive
import com.suhel.llamabro.rag.DocumentInfo
import com.suhel.llamabro.rag.Hit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A document opened from its row, and the search on the page, over fake controls. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class LibrarySearchViewModelTest : LibraryViewModelFixture() {
    // --- a document opened from its row

    private fun LibraryViewModel.document(): DocumentView? = document.keepAlive(background).value

    @Test fun openingADocumentShowsItsMarkdownAndClosingHidesIt() {
        library.documents.value = listOf(DocumentInfo("a", "Fern care guide", "fern.md", 2))
        library.texts["a"] = "# Care\n\nWater **weekly**."
        val vm = viewModel()
        assertNull(vm.document())
        vm.open("a")
        val view = vm.document() ?: error("not open")
        assertEquals("Fern care guide", view.title)
        assertEquals("fern.md", view.source)
        assertNull(view.note)
        assertEquals(2, view.blocks?.blocks?.size)
        vm.open(null)
        assertNull(vm.document())
    }

    @Test fun aDocumentWithoutItsTextSaysSo() {
        library.documents.value = listOf(DocumentInfo("a", "Old", "old.md", 2))
        val vm = viewModel()
        vm.open("a")
        val view = vm.document() ?: error("not open")
        assertNull(view.blocks)
        assertEquals("Its text isn't kept. Add the file again to read it here.", view.note)
    }

    @Test fun aLongTextIsReadOnlyAsFarAsItIsShownAndCutAtALinesEndWhenThatKeepsMostOfIt() {
        library.documents.value = listOf(DocumentInfo("a", "Big", "big.txt", 900))
        library.texts["a"] = "A line of text.\n".repeat(5_000)
        val vm = viewModel()
        vm.open("a")
        assertEquals("Showing only the start of this document.", vm.document()?.note)
        assertEquals("only the start is asked for, one character past what is shown", listOf(20_001), library.limits)
    }

    @Test fun aCutTextEndsOnAWholeWordOrALine() {
        // a line's end that keeps most of the cap
        assertEquals("one two\nthree four", cutForReading("one two\nthree four\nfi"))
        // a line's end too early to keep most of it: the last space is the cut, when that keeps most of it
        assertEquals("one\ntwo three four", cutForReading("one\ntwo three four fiv"))
    }

    @Test fun aCutNeverThrowsAwayMostOfTheText() {
        // a title line, then text with no spaces (Chinese, say): the only whitespace is far too early to cut at
        val cjk = "标题\n" + "水".repeat(19_997)
        assertEquals(cjk, cutForReading(cjk))
        // no whitespace at all
        assertEquals("unbroken", cutForReading("unbroken"))
        // a space early on, and a long word after it
        val longWord = "ab " + "x".repeat(100)
        assertEquals(longWord, cutForReading(longWord))
    }

    @Test fun aCutNeverLeavesHalfASurrogatePair() {
        val emoji = "\uD83D\uDE00" // one character of two code units
        // the cap fell between the two halves of the last emoji
        val cut = "a".repeat(99) + emoji.substring(0, 1)
        assertEquals("a".repeat(99), cutForReading(cut))
        // a whole emoji at the end stays
        val whole = "a".repeat(98) + emoji
        assertEquals(whole, cutForReading(whole))
    }

    @Test fun removingTheOpenDocumentClosesItsSheetAndItDoesNotReopenWhenAddedAgain() {
        val info = DocumentInfo("a", "Fern", "fern.md", 2)
        library.documents.value = listOf(info)
        library.texts["a"] = "Water."
        val vm = viewModel()
        vm.open("a")
        assertTrue(vm.document() != null)
        vm.remove("a")
        assertNull(vm.document())
        library.documents.value = listOf(info)
        assertNull("added again under its id, it is not opened", vm.document())
    }

    // --- search on the page

    private fun hit(
        rank: Int,
        title: String,
        vararg headings: String,
        text: String = "Water the fern.\n\nOnce a week.",
    ) = Hit("doc-$rank", title, text, 10, 10 + text.length, headings.toList(), 0.03f, rank)

    // the page is watched, as a screen does, before anything is typed
    private fun type(vm: LibraryViewModel, words: String) {
        vm.page()
        vm.search(words)
        main.scheduler.advanceTimeBy(500)
        main.scheduler.runCurrent()
    }

    // the host asks the fit again as it refuses
    private fun refuseSearches() {
        library.whileSearching = { if (!it && library.searchFails is EmbedderDoesNotFit) embedder.refused() }
        library.searchFails = EmbedderDoesNotFit(EmbedderFit.DoesNotFit(null, 44_000_000, 1_000_000))
    }

    private fun withDocuments() {
        library.documents.value = listOf(DocumentInfo("doc-1", "Fern care guide", "fern.md", 6))
    }

    @Test fun theFieldIsDrawnOnlyWhereThereIsSomethingToSearchAndTheEmbedderIsReady() {
        val vm = viewModel()
        assertNull("no documents", vm.page().search)
        withDocuments()
        assertEquals(SearchOutcome.Idle, vm.page().search)
        library.mismatch.value = Mismatch("other", EMBEDDER)
        assertNull("another embedder built it", vm.page().search)
        library.mismatch.value = null
        embedder.download.value = arriving(DownloadStage.Paused, 0.3f, "12 of 36\u00A0MB")
        assertNull("no embedder", vm.page().search)
    }

    @Test fun typingFindsPassagesAndTheBestTwoLinesShow() {
        withDocuments()
        library.hits =
            listOf(hit(1, "Fern care guide", "Care", "Watering"), hit(2, "Fern care guide", text = "Bright."))
        val vm = viewModel()
        type(vm, "  how often to water  ")
        assertEquals(listOf("how often to water"), library.searched)
        assertEquals("  how often to water  ", vm.query.value)
        val found = vm.page().search as SearchOutcome.Found
        assertEquals("2\u00A0passages", found.label)
        assertEquals(listOf(dotted("Fern care guide", "Watering"), "Fern care guide"), found.hits.map { it.title })
        assertEquals("Water the fern.\nOnce a week.", found.hits[0].snippet)
    }

    @Test fun aBurstOfTypingSearchesOnceAndAnEmptyFieldNeverSearches() {
        withDocuments()
        library.hits = listOf(hit(1, "Fern care guide"))
        val vm = viewModel()
        vm.page()
        for (words in listOf("w", "wa", "wat")) vm.search(words)
        main.scheduler.advanceTimeBy(400)
        main.scheduler.runCurrent()
        assertEquals(listOf("wat"), library.searched)

        vm.search("   ")
        main.scheduler.runCurrent()
        assertEquals(SearchOutcome.Idle, vm.page().search)
        assertEquals(1, library.searched.size)
    }

    @Test fun nothingMatchingSaysSo() {
        withDocuments()
        val vm = viewModel()
        type(vm, "zebra")
        assertEquals(SearchOutcome.NothingFound("Nothing in your documents matches that."), vm.page().search)
    }

    @Test fun resultsAreSearchedAgainWhenTheLibraryChanges() {
        withDocuments()
        library.hits = listOf(hit(1, "Fern care guide"))
        val vm = viewModel()
        type(vm, "fern")
        assertEquals(listOf("fern"), library.searched)

        // a document is added: what the person sees must include it
        library.documents.value = library.documents.value.orEmpty() + DocumentInfo("doc-2", "Moss", "moss.md", 2)
        letTimePass()
        assertEquals(listOf("fern", "fern"), library.searched)
    }

    // a search takes time (virtual here); the time is let pass until it has certainly ended
    private fun letTimePass() {
        main.scheduler.advanceTimeBy(5_000)
        main.scheduler.runCurrent()
    }

    @Test fun oneQuerySearchesOnceWhateverTheSearchDoesToTheEmbeddersUse() {
        withDocuments()
        library.hits = listOf(hit(1, "Fern care guide"))
        // the search holds the embedder while it runs, as the host does, which flips the card's Remove
        library.whileSearching = { embedder.inUse.value = it }
        val vm = viewModel()
        type(vm, "fern")
        letTimePass()
        assertFalse("the same words were searched again and again", library.runaway)
        assertEquals(1, library.startedSearches)
        assertEquals(1, library.finishedSearches)
        assertEquals(listOf("fern"), library.searched)
        assertTrue(vm.page().search is SearchOutcome.Found)
    }

    @Test fun oneQuerySearchesOnceWhenAChatTurnHoldsTheEmbedderMeanwhile() {
        withDocuments()
        library.hits = listOf(hit(1, "Fern care guide"))
        val vm = viewModel()
        type(vm, "fern")
        // a chat turn takes its lease and gives it back, as its own search through the SDK's tool does, while ours runs
        embedder.inUse.value = true
        main.scheduler.advanceTimeBy(10)
        embedder.inUse.value = false
        letTimePass()
        assertFalse(library.runaway)
        assertEquals("a lease is not a reason to search again", 1, library.startedSearches)
        assertEquals(1, library.finishedSearches)
        assertTrue(vm.page().search is SearchOutcome.Found)
    }

    @Test fun theCheckingThatFollowsAnUnloadNeverStartsOrRestartsASearch() {
        withDocuments()
        library.hits = listOf(hit(1, "Fern care guide"))
        embedder.chatModel.value = "Qwen3.5 0.8B"
        val vm = viewModel()
        type(vm, "fern")
        letTimePass()
        assertEquals(1, library.startedSearches)
        assertTrue(vm.page().search is SearchOutcome.Found)

        // a cause naming a model that is not in memory: the card is Checking, for as long as no new answer comes
        embedder.chatModel.value = null
        embedder.ask(EmbedderFit.DoesNotFit("Qwen3.5 0.8B", 44_000_000, 30_000_000, besideLoaded = true))
        letTimePass()
        assertTrue(vm.page().embedder is EmbedderCard.Checking)
        assertTrue("the field and what it found stay", vm.page().search is SearchOutcome.Found)
        assertEquals("checking started no search and cancelled none", 1, library.startedSearches)

        // the new answer is Fits, the same as the search was running under: nothing starts it again
        embedder.ask(EmbedderFit.Fits)
        letTimePass()
        assertEquals(1, library.startedSearches)
        assertEquals(1, library.finishedSearches)
        assertTrue(vm.page().search is SearchOutcome.Found)
    }

    @Test fun noSearchRunsWhileTheFieldIsNotDrawn() {
        withDocuments()
        library.mismatch.value = Mismatch("other", EMBEDDER)
        val vm = viewModel()
        type(vm, "fern")
        assertEquals(emptyList<String>(), library.searched)
        library.mismatch.value = null
        letTimePass()
        assertEquals("it runs once the field is back", listOf("fern"), library.searched)
    }

    @Test fun searchingWhileAnImportRunsStillSearchesTheLibraryAsItIs() {
        withDocuments()
        library.hits = listOf(hit(1, "Fern care guide"))
        val vm = viewModel()
        importing()
        type(vm, "fern")
        assertTrue(vm.page().search is SearchOutcome.Found)
    }

    @Test fun aSearchThatCannotRunSaysWhyAndCanBeTriedAgain() {
        withDocuments()
        val vm = viewModel()
        library.searchFails = java.io.IOException("secret path /data")
        type(vm, "c")
        val failed = vm.page().search as SearchOutcome.Failed
        assertEquals(PageNotice("Couldn't search your documents.", "Your documents are unchanged."), failed.notice)
        assertTrue(failed.retryable)

        library.searchFails = null
        library.hits = listOf(hit(1, "Fern care guide"))
        vm.retrySearch()
        letTimePass()
        assertTrue(vm.page().search is SearchOutcome.Found)
    }

    @Test fun aSearchThatFindsNoRoomLeavesTheFieldAndShowsTheDoesNotFitNoticeAndCard() {
        withDocuments()
        val vm = viewModel()
        embedder.memory = EmbedderFit.DoesNotFit(null, 44_000_000, 1_000_000)
        refuseSearches()
        type(vm, "b")
        assertTrue("the card says so too", vm.page().embedder is EmbedderCard.DoesNotFit)
        val search = vm.page().search as SearchOutcome.Failed
        assertEquals(
            PageNotice("Couldn't search your documents.", "Needs 44\u00A0MB of memory, and 1\u00A0MB is free."),
            search.notice,
        )
        assertFalse("the card has the fix; trying again would not", search.retryable)

        // the cause is fixed: the fit is asked again and the search runs again
        library.searchFails = null
        library.hits = listOf(hit(1, "Fern care guide"))
        embedder.memory = EmbedderFit.Fits
        embedder.ask(embedder.memory)
        letTimePass()
        assertTrue(vm.page().search is SearchOutcome.Found)
    }

    @Test fun aRefusedSearchThatTheNewAskSaysFitsIsRetryableAndNeverEmpty() {
        withDocuments()
        val vm = viewModel()
        // the search is refused for room, but the memory says it fits when the fit is asked again
        refuseSearches()
        embedder.memory = EmbedderFit.Fits
        type(vm, "water")
        val failed = vm.page().search as SearchOutcome.Failed
        assertEquals(PageNotice("Couldn't search your documents.", "Not enough memory for BGE Small."), failed.notice)
        assertTrue("Try again is offered", failed.retryable)
        assertEquals("the card does not say it doesn't fit", ready, vm.page().embedder)

        // Try again is the person's: it searches once more, and finds
        library.searchFails = null
        library.hits = listOf(hit(1, "Fern care guide"))
        vm.retrySearch()
        letTimePass()
        assertTrue(vm.page().search is SearchOutcome.Found)
    }

    @Test fun aRefusedSearchThatTheNewAskSaysDoesNotFitShowsTheNoRoomNoticeInstead() {
        withDocuments()
        val vm = viewModel()
        embedder.memory = EmbedderFit.DoesNotFit(null, 44_000_000, 1_000_000)
        refuseSearches()
        type(vm, "water")
        val failed = vm.page().search as SearchOutcome.Failed
        assertEquals("Needs 44\u00A0MB of memory, and 1\u00A0MB is free.", failed.notice.text)
        assertFalse(failed.retryable)
    }

    @Test fun aFoundPassageOpensInItsDocumentWithoutACitationNumber() {
        withDocuments()
        val text = "# Care\n\nWater the fern.\n\nOnce a week."
        library.texts["doc-1"] = text
        library.hits = listOf(hit(1, "Fern care guide", "Care", text = "Water the fern."))
        val vm = viewModel()
        type(vm, "water")
        val hit = (vm.page().search as SearchOutcome.Found).hits.single()
        vm.openHit(hit)
        val view = vm.passage.keepAlive(background).value ?: error("not open")
        assertNull(view.number)
        assertEquals("Fern care guide", view.title)
        assertEquals("Care", view.path)
        vm.openHit(null)
        assertNull(vm.passage.value)
    }

    @Test fun nothingShowsBeforeTheLibraryIsRead() {
        library.documents.value = null
        assertNull(viewModel().page.keepAlive(background).value)
    }
}
