package com.suhel.llamabro.demo.ui.models

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.height
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LightDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.models.Capability
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.text.englishOrNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.coroutines.EmptyCoroutineContext

/**
 * The Models page's list (D119): one list across both modes
 * with stable keys, one label per group, the intro and Back that keep the title still, the row's words, and the first
 * paint from local data alone.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ModelsPageListTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val swiftEntry = Catalog.suggested[0]
    private val deep = ModelEntry.of(Catalog.suggested[2])
    private val onPhone = ModelEntry.of(LibraryModel(swiftEntry.key, "Qwen3.5 0.8B", 700_000_000, null, false))
    private val tooBig = ModelsPreviewData.nine
    private val browse = Browse(false, emptyList(), listOf(onPhone), null, listOf(deep), null)
    private val noSearch = SearchView("", emptyList(), emptyList(), HubAnswer.Idle)
    private var page by mutableStateOf(ModelsPage(browse, noSearch, searching = false, fetching = false))

    private fun show(onBack: (() -> Unit)? = null) {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                ModelsScreen(page, ModelsActions(), onBack) { entry, _, modifier ->
                    EntryRow(entry, null, entry.size, null, null, {}, {}, {}, modifier)
                }
            }
        }
        rule.waitForIdle()
    }

    private fun rows(name: String) =
        rule.onAllNodes(hasTestTag(MODEL_ROW) and hasText(name, substring = true)).fetchSemanticsNodes().size

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode()
            .config
            .getOrNull(SemanticsActions.GetTextLayoutResult)
            ?.action
            ?.invoke(results)
        return results.single()
    }

    // overlapping data never crashes the page

    /** With nothing typed, search offers the recent searches, then suggestions, even before any search (D250). */
    @Test
    fun anEmptySearchOffersTheRecentSearchesThenSuggestions() {
        val none = modelsItems(ModelsPage(null, noSearch, searching = true, fetching = false))
        assertEquals(ModelsItem.Searches(SuggestedSearches), none.first())
        val recent = noSearch.copy(recent = listOf("qwen coder", "gemma"))
        val some = modelsItems(ModelsPage(null, recent, searching = true, fetching = false)).first()
        assertEquals(listOf("qwen coder", "gemma", "Qwen", "Llama"), (some as ModelsItem.Searches).queries.take(4))
        val typed = modelsItems(ModelsPage(null, noSearch.copy(query = "q"), searching = true, fetching = false))
        assertTrue("none once something is typed", typed.none { it is ModelsItem.Searches })
    }

    @Test
    fun aModelListedTwiceKeepsItsFirstPlaceAndTheListHasNoKeyTwice() {
        val twice = Browse(false, emptyList(), listOf(onPhone), null, listOf(onPhone, deep), null)
        val items = modelsItems(ModelsPage(twice, noSearch, searching = false, fetching = false))
        assertEquals(items.size, items.map { it.key }.toSet().size)
        assertEquals(1, items.count { it is ModelsItem.Row && it.entry == onPhone })
        page = ModelsPage(twice, noSearch, searching = false, fetching = false)
        show()
        assertEquals(1, rows("Qwen3.5 0.8B"))
    }

    // every suggestion is on the phone or downloading: the group says so instead of vanishing

    @Test
    fun everySuggestionHereLeavesTheLabelAndOneLine() {
        val taken = Browse(false, emptyList(), listOf(onPhone), null, emptyList(), null, suggestionsOnPhone = true)
        val items = modelsItems(ModelsPage(taken, noSearch, searching = false, fetching = false))
        val at = items.indexOf(ModelsItem.Label(ADD_ONE))
        assertTrue("the label stays: $items", at >= 0)
        assertEquals(
            "You have every suggestion. Search Hugging Face for more.",
            (items[at + 1] as ModelsItem.Line).text.english,
        )
        assertEquals(at + 2, items.size)
    }

    // a phone with no model: the pick, then the rest, then the too big ones in a fold of their own

    @Test
    fun aPhoneWithNoModelHasAPickThenTheRestThenTheTooBigOnesFolded() {
        val none =
            Browse(true, emptyList(), emptyList(), null, listOf(deep), null, pick = onPhone, tooBig = listOf(tooBig))
        val page = ModelsPage(none, noSearch, searching = false, fetching = false)
        val closed =
            listOf(
                ModelsItem.Label(PICK),
                ModelsItem.Pick(onPhone),
                ModelsItem.Label(OR_PICK),
                ModelsItem.Row(deep),
                ModelsItem.TooBig(1, open = false),
            )
        assertEquals(closed, modelsItems(page))
        val open = closed.dropLast(1) + ModelsItem.TooBig(1, open = true) + ModelsItem.Row(tooBig)
        assertEquals(open, modelsItems(page, tooBigOpen = true))
    }

    @Test
    fun withEverythingElseTooBigThereIsNoOrPick() {
        val none =
            Browse(true, emptyList(), emptyList(), null, emptyList(), onPhone, pick = onPhone, tooBig = listOf(deep))
        val items = modelsItems(ModelsPage(none, noSearch, searching = false, fetching = false))
        assertEquals(listOf(PICK), items.filterIsInstance<ModelsItem.Label>().map { it.text })
        assertEquals("the low-memory line", shortOnMemoryLine(onPhone), (items[1] as ModelsItem.Line).text)
        assertEquals(ModelsItem.Pick(onPhone), items[2])
    }

    // search names its catalog matches as such, whatever their fit

    @Test
    fun searchNamesTheCatalogsMatchesAsSuchWhateverTheirFit() {
        val search = SearchView("", listOf("gemma"), emptyList(), listOf(onPhone), listOf(deep), HubAnswer.Idle)
        val labels = { searching: Boolean ->
            modelsItems(ModelsPage(browse, search, searching, false))
                .filterIsInstance<ModelsItem.Label>()
                .map { it.text }
        }
        assertEquals(listOf(ON_THIS_PHONE, ADD_ONE), labels(false))
        assertEquals(listOf(ON_THIS_PHONE, FROM_CATALOG), labels(true))
    }

    // the same rows stay one item as the mode changes; nothing is drawn twice

    @Test
    fun aRowInBothModesIsOneRowInEveryFrameOfTheModeChange() {
        page =
            page.copy(search = SearchView("", emptyList(), emptyList(), listOf(onPhone), listOf(deep), HubAnswer.Idle))
        show()
        val top = rule.onNode(hasTestTag(MODEL_ROW) and hasText("Qwen3.5 0.8B", substring = true)).getBoundsInRoot()
        rule.mainClock.autoAdvance = false
        page = page.copy(searching = true)
        repeat(FRAMES) {
            rule.mainClock.advanceTimeBy(FRAME_MILLIS)
            rule.waitForIdle()
            assertEquals("frame $it", 1, rows("Qwen3.5 0.8B"))
            assertEquals("frame $it", 1, rows("Qwen3.5 4B"))
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        val after = rule.onNode(hasTestTag(MODEL_ROW) and hasText("Qwen3.5 0.8B", substring = true)).getBoundsInRoot()
        // the searches come first with nothing typed (D250): the row moves down under them, as one row
        val searches = rule.onNodeWithTag("model_searches").getBoundsInRoot()
        assertTrue("the row is under the searches", after.top >= searches.bottom)
        assertTrue("and moved down, not up", after.top > top.top)
    }

    // the intro is browse's

    @Test
    fun theIntroFoldsAwayInSearchModeAndComesBack() {
        page = page.copy(browse = browse.copy(intro = true), intro = true)
        show()
        rule.onNodeWithText(MODELS_INTRO.english).assertExists()
        page = page.copy(searching = true)
        rule.waitForIdle()
        rule.onNodeWithText(MODELS_INTRO.english).assertDoesNotExist()
        page = page.copy(searching = false)
        rule.waitForIdle()
        rule.onNodeWithText(MODELS_INTRO.english).assertExists()
    }

    // the rows under the intro rise into its place through the frames between, rather than at once

    @Test
    fun theRowsUnderTheIntroEaseIntoItsPlaceAsItFolds() {
        page =
            page.copy(
                browse = browse.copy(intro = true),
                intro = true,
                search = SearchView("", emptyList(), emptyList(), listOf(onPhone), listOf(deep), HubAnswer.Idle),
            )
        show()
        val row = { rule.onNode(hasTestTag(MODEL_ROW) and hasText("Qwen3.5 0.8B", substring = true)).getBoundsInRoot() }
        val before = row().top
        rule.mainClock.autoAdvance = false
        page = page.copy(searching = true)
        val tops = mutableListOf<Dp>()
        repeat(FRAMES) {
            rule.mainClock.advanceTimeBy(FRAME_MILLIS)
            rule.waitForIdle()
            tops += row().top
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        val after = row().top
        assertTrue("$before > $after", before > after)
        assertTrue("it eased through places between: $tops", tops.any { it < before && it > after })
    }

    // with no Back, in search too, the title is on the gutter

    @Test
    fun theTitleIsOnTheGutterWithoutBackAndAfterItWithOne() {
        page = page.copy(browse = browse.copy(intro = true), intro = true)
        var onBack: (() -> Unit)? by mutableStateOf(null)
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                ModelsScreen(page, ModelsActions(), onBack) { entry, _, modifier ->
                    EntryRow(entry, null, entry.size, null, null, {}, {}, {}, modifier)
                }
            }
        }
        val left = { rule.onNodeWithText("Models").getBoundsInRoot().left }
        assertEquals("the page's fields and rows start there too", DemoSpacing.gutter, left())
        page = page.copy(searching = true)
        rule.waitForIdle()
        assertEquals("search adds no Back", DemoSpacing.gutter, left())
        onBack = {}
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Back")).assertExists()
        assertEquals(DemoSpacing.gutter + DemoSize.target + DemoSpacing.compact, left())
    }

    // the field's words

    @Test
    fun theFieldSaysSearchModels() {
        show()
        rule.onNodeWithText("Search models").assertExists()
        rule.onNodeWithText("Search Hugging Face").assertDoesNotExist()
    }

    // one state word, said once

    @Test
    fun aRowOnThePhoneSaysOnlyDefaultAndADownloadsRowHasNoPhone() {
        assertNull(stateWord(onPhone))
        assertEquals("Default", stateWord(onPhone.copy(isDefault = true)).englishOrNull)
        assertFalse(
            "under On this phone the phone would repeat it",
            hasFileHere(onPhone, RowState(RowBadge.OnPhone, null)),
        )
        for (stage in DownloadStage.entries) {
            val state = RowState(RowBadge.Paused, DownloadLine(stage, "Q4_K_M", 0.3f, "1.0 of 3.4\u00A0GB".asUiText()))
            assertFalse("the footer says $stage; no phone repeats it", hasFileHere(deep, state))
        }
        // another row whose repo has a file here has the phone on line 2 (D251)
        assertTrue(hasFileHere(deep, RowState(RowBadge.OnPhone, null)))
    }

    // a model that can't chat

    @Test
    fun aRowThatCantChatHasItsNameInTheInkAndNoEmbeddingsGlyph() {
        val embedder =
            deep.copy(
                name = "Qwen3 Embedding 0.6B",
                catalog = null,
                canChat = false,
                capabilities = listOf(Capability.Embeddings),
            )
        assertTrue(capabilities(embedder).isEmpty())
        page = page.copy(browse = browse.copy(suggested = listOf(embedder)))
        show()
        val name = rule.onNodeWithText("Qwen3 Embedding 0.6B")
        assertEquals(
            LightDemoColors.ink,
            name
                .layout()
                .layoutInput.style.color,
        )
        assertEquals(0, rule.onAllNodes(hasContentDescription("Embeddings")).fetchSemanticsNodes().size)
    }

    // the first paint is from local data; facts landing move nothing

    @Test
    fun theLibraryShowsBeforeThePhonesFactsAndTheirLandingMovesNoRow() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val models = FakeModelLibrary()
        models.shelf.value = listOf(LibraryModel(swiftEntry.key, "Qwen3.5 0.8B", 700_000_000, null, isDefault = true))
        val facts = CompletableDeferred<DeviceFacts>()
        val cache = FakeHubSearch()
        val vm =
            ModelsViewModel(
                hub = cache,
                models = models,
                facts = { facts.await() },
                freeBytes = { 120_000_000_000L },
                firstRunSeen = flowOf(true),
                io = EmptyCoroutineContext,
                savedState = SavedStateHandle(),
            )
        try {
            rule.setContent { DemoTheme(ThemeMode.Light) { ModelsHost(vm, onBack = null) } }
            rule.waitUntil(WAIT_MILLIS) { rows("Qwen3.5 0.8B") == 1 }
            val top = rule.onNode(hasTestTag(MODEL_ROW) and hasText("Qwen3.5 0.8B", substring = true)).getBoundsInRoot()
            facts.complete(DeviceFacts(budgetBytes = 8L shl 30, chip = DeviceKind.Gpu))
            rule.waitUntil(WAIT_MILLIS) {
                rule.onAllNodesWithText(ADD_ONE.english).fetchSemanticsNodes().isNotEmpty()
            }
            val after =
                rule
                    .onNode(
                        hasTestTag(MODEL_ROW) and hasText("Qwen3.5 0.8B", substring = true),
                    ).getBoundsInRoot()
            assertEquals(top, after)
        } finally {
            vm.viewModelScope.cancel()
            scope.cancel()
        }
    }

    // a landing folds the footer away with the row's height; the row is never redrawn

    @Test
    fun aLandingDownloadsRowFoldsItsFooterAwayRatherThanSnapping() {
        val key = swiftEntry.key
        val downloading = ModelEntry.downloading(key, null)
        val landed = ModelEntry.of(LibraryModel(key, "Qwen3.5 0.8B", 700_000_000, null, isDefault = true))
        val view = DownloadLine(DownloadStage.Downloading, "Q4_K_M", 0.99f, "690 of 700\u00A0MB".asUiText())
        var state by mutableStateOf<RowState?>(RowState(RowBadge.Downloading(0.99f), view))
        // search lists a download as a row; browse has the strip in its place
        page = ModelsPage(browse, noSearch.copy(downloading = listOf(downloading)), searching = true, fetching = false)
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                ModelsScreen(page, ModelsActions(), null) { entry, _, modifier ->
                    EntryRow(entry, null, entry.size, state.takeIf { !entry.onPhone }, null, {}, {}, {}, modifier)
                }
            }
        }
        rule.waitForIdle()
        val row = rule.onNode(hasTestTag(MODEL_ROW) and hasText("Qwen3.5 0.8B", substring = true))
        val before = row.getBoundsInRoot().height
        rule.mainClock.autoAdvance = false
        page = page.copy(search = noSearch.copy(onPhone = listOf(landed)))
        state = RowState(RowBadge.OnPhone, null)
        val heights = mutableListOf<Dp>()
        repeat(FRAMES) {
            rule.mainClock.advanceTimeBy(FRAME_MILLIS)
            rule.waitForIdle()
            val height = row.getBoundsInRoot().height
            heights += height
            val footer =
                rule
                    .onAllNodesWithText(
                        "Downloading\u00A0· Q4_K_M",
                        useUnmergedTree = true,
                    ).fetchSemanticsNodes()
            // never the footer gone with the row still its old height: an empty band, then a snap
            assertTrue("frame $it: footer gone at the old height", footer.isNotEmpty() || height < before)
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        val after = row.getBoundsInRoot().height
        assertTrue("$before > $after", before > after)
        assertTrue("it eased through heights between: $heights", heights.any { it < before && it > after })
        rule.onNodeWithText("Default").assertExists()
    }

    // a row that lands in place swipes to remove the model it is now, not the one it was composed as

    @Test
    fun aSuggestionThatIsGotAndLandsSwipesToRemoveTheModelOnThePhone() {
        val key = swiftEntry.key
        val suggestion = ModelEntry.of(swiftEntry)
        val downloading = ModelEntry.downloading(key, null)
        val landed = ModelEntry.of(LibraryModel(key, "Qwen3.5 0.8B", 812_000_000, null, isDefault = true))
        var removed: LibraryModel? = null
        page =
            ModelsPage(Browse(false, emptyList(), emptyList(), null, listOf(suggestion), null), noSearch, false, false)
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                ModelsScreen(page, ModelsActions(onRemove = { removed = it.libraryModel() }), null) { e, _, m ->
                    EntryRow(e, null, e.size, null, null, {}, {}, {}, m)
                }
            }
        }
        rule.waitForIdle()
        page =
            ModelsPage(Browse(false, listOf(downloading), emptyList(), null, emptyList(), null), noSearch, false, false)
        rule.waitForIdle()
        page = ModelsPage(Browse(false, emptyList(), listOf(landed), null, emptyList(), null), noSearch, false, false)
        rule.waitForIdle()
        rule.onNode(hasTestTag("library_model")).performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(LibraryModel(key, "Qwen3.5 0.8B", 812_000_000, null, isDefault = true), removed)
    }

    @Test
    fun browseHasOneStripForItsDownloadsAndSearchTheirRows() {
        val downloading = ModelEntry.downloading(swiftEntry.key, null)
        val arriving = Browse(false, listOf(downloading), listOf(onPhone), null, emptyList(), null)
        val page = ModelsPage(arriving, noSearch.copy(downloading = listOf(downloading)), false, false)
        val items = modelsItems(page)
        assertEquals("over the models on the phone", ModelsItem.Strip, items.first())
        assertTrue("and no row of its own", ModelsItem.Row(downloading) !in items)
        val search = modelsItems(page.copy(searching = true))
        assertTrue(ModelsItem.Row(downloading) in search && ModelsItem.Strip !in search)
    }

    private companion object {
        const val FRAMES = 20
        const val FRAME_MILLIS = 16L
        const val WAIT_MILLIS = 10_000L
    }
}
