package com.suhel.llamabro.demo.ui.models

import androidx.lifecycle.SavedStateHandle
import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.data.settings.SearchFilters
import com.suhel.llamabro.demo.data.settings.SearchOrder
import com.suhel.llamabro.demo.data.settings.SizeFilter
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.FitLabel
import com.suhel.llamabro.demo.models.Fits
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.Guess
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.installed
import com.suhel.llamabro.demo.models.query
import com.suhel.llamabro.demo.ui.clear
import com.suhel.llamabro.demo.ui.keepAlive
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.hub.SearchSort
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** The Models page's state: browse, search over local data and the Hub, and removing a model. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class ModelsViewModelTest : ModelsViewModelFixture() {
    // browse

    @Test fun browseIsNullUntilTheLibraryIsRead() =
        runTest {
            val read = CompletableDeferred<Unit>()
            val slow =
                ModelRepository(
                    hub,
                    settings,
                    scheduler,
                    CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                    installed = {
                        read.await()
                        hub.installed()
                    },
                )
            val vm = viewModel(repository = slow)
            runCurrent()
            assertNull("nothing is known yet: not \"No models yet\"", vm.browse.value)
            read.complete(Unit)
            assertNotNull(vm.browse.arrives { it != null })
        }

    @Test fun suggestedIsTheCatalogsModelsThatRunGreatOrWellBestFirst() =
        runTest {
            val browse = viewModel().ready()
            val good = setOf(FitLabel.RunsGreat, FitLabel.RunsWell)
            val labels = browse.suggested.map { Fits.quick(it.catalog!!, phone).label }
            assertTrue("$labels", labels.isNotEmpty() && labels.all { it in good })
            assertEquals("best first", labels.sortedBy { it.ordinal }, labels)
            assertEquals(
                Catalog.suggested.count { Fits.quick(it, phone).label in good },
                browse.suggested.size,
            )
            assertNull("something runs well: no short-on-memory line", browse.shortOnMemory)
        }

    @Test fun aPhoneWhereNothingRunsWellSuggestsNothingAndNamesTheSmallestModel() =
        runTest {
            val browse = viewModel(facts = tiny).ready()
            assertEquals("never a kneeling pick", emptyList<ModelEntry>(), browse.suggested)
            assertEquals("Qwen3.5 0.8B", browse.shortOnMemory?.name)
        }

    @Test fun downloadsAndModelsOnThePhoneLeaveTheSuggestions() =
        runTest {
            // another quant of the repo counts: the repo is on the phone
            testHub.install(HfModel.parse("${swift.repo}:Q8_0"))
            models.get(deep)
            val vm = viewModel()
            val browse = vm.browse.arrives { it != null && it.downloading.isNotEmpty() && it.onPhone.isNotEmpty() }!!
            assertEquals(listOf(deep), browse.downloading.map { it.key })
            assertEquals("Qwen3.5 4B", browse.downloading.single().name)
            assertEquals(listOf("Qwen3.5 0.8B"), browse.onPhone.map { it.name })
            val repos = browse.suggested.map { it.repo }
            assertFalse(swift.repo in repos)
            assertFalse(deep.repo in repos)
        }

    /** The Library shows its embedder; the page lists every other model, other embedding models too. */
    @Test fun theLibrarysEmbedderIsInNoGroupAndInNoSearch() =
        runTest {
            val embedder = Catalog.embedder.key
            testHub.install(embedder)
            val vm = viewModel()
            val alone = vm.ready()
            assertEquals(emptyList<ModelEntry>(), alone.onPhone)
            assertNull("no models listed, no storage to say", alone.storage)
            val items = modelsItems(ModelsPage(alone, vm.search.value, searching = false, fetching = false))
            assertEquals("true beside an embedder", NO_CHAT_MODELS, (items.first() as ModelsItem.Line).text)

            models.get(HfModel.parse("${embedder.repo}:F16"))
            val other = HfModel.parse("nomic-ai/nomic-embed-text-v1.5-GGUF:Q8_0")
            testHub.install(other)
            models.changed()
            val browse = vm.browse.arrives { it?.onPhone?.isNotEmpty() == true }!!
            assertEquals(listOf(other), browse.onPhone.map { it.key })
            assertEquals(emptyList<ModelEntry>(), browse.downloading)

            cache.stored.value =
                mapOf(
                    "em" to
                        listOf(
                            result("bge-small-en-v1.5", repo = embedder.repo),
                            result("bge-small", repo = "x/bge", repos = listOf("x/bge", embedder.repo.uppercase())),
                            result("bge-large-en-v1.5"),
                        ),
                )
            searchFor(vm, "em")
            assertEquals(listOf("Bge large en v1.5"), vm.hubRows())
        }

    @Test fun anEmptyPhoneHasNoStorageLine() =
        runTest {
            assertNull("no \"0 B used\" for a newcomer (M26)", viewModel().ready().storage)
        }

    @Test fun storageIsTheModelsAndWhatIsFree() =
        runTest {
            testHub.install(swift)
            // the one size: the model file and the catalog's image reader
            val onPhone = hub.cached().sumOf { it.sizeBytes } + Catalog.suggested[0].mmprojBytes
            val storage = viewModel(free = 120_000_000_000L).browse.arrives { it?.storage != null }!!.storage!!
            assertEquals(StorageInfo(onPhone, 120_000_000_000L), storage)
        }

    @Test fun theIntroShowsUntilTheFirstRunIsSeen() =
        runTest {
            assertTrue(viewModel(seen = false).ready().intro)
            assertFalse(viewModel(seen = true).ready().intro)
        }

    @Test fun suggestionsCarryTheHubsFactsOnceStoredAndAreRefreshedOnOpen() =
        runTest {
            val vm = viewModel()
            val before = vm.ready().suggested.first()
            assertEquals("the catalog's own facts until then", Catalog.suggested[0].maker, before.maker)
            assertNotNull(before.size)
            assertNull(before.downloads)
            assertEquals(Catalog.suggested.map { it.key.repo.lowercase() }.toSet(), cache.factsAskedOnce.toSet())
            assertTrue("the page asks through the process-wide guard", cache.factsAsked.isEmpty())
            cache.facts.update {
                it + (
                    before.repo.lowercase() to
                        result(
                            "x",
                            repo = before.repo,
                            downloads = 812_000,
                        )
                )
            }
            runCurrent()
            val after =
                vm.browse.value!!
                    .suggested
                    .first()
            assertEquals(812_000L, after.downloads)
            assertEquals("the catalog's name stays", before.name, after.name)
        }

    // search: mode and local

    @Test fun focusSwitchesToSearchWithNoQueryAndListsEveryLocalModel() =
        runTest {
            testHub.install(swift)
            val vm = viewModel()
            vm.browse.arrives { it != null && it.onPhone.isNotEmpty() }
            runCurrent()
            assertFalse(vm.searching.value)
            vm.setFocused(true)
            runCurrent()
            assertTrue("search mode before any typing", vm.searching.value)
            val view = vm.search.arrives { it.local.isNotEmpty() }
            assertEquals("Qwen3.5 0.8B", view.local.first().name)
            // search's suggestions are every catalog model not taken, whatever its fit here
            assertEquals("the phone's model and the five suggestions left", 6, view.local.size)
            assertEquals(HubAnswer.Idle, view.hub)
            vm.setFocused(false)
            runCurrent()
            assertFalse("leaving the empty field is browse again", vm.searching.value)
        }

    /** The label says "for this phone", so every row under it runs great or well here, whatever the phone. */
    @Test fun everyRowUnderSuggestedForThisPhoneRunsWellHere() =
        runTest {
            for (facts in listOf(phone, tiny, DeviceFacts(4L shl 30, DeviceKind.Cpu))) {
                val vm = viewModel(facts = facts)
                val page = ModelsPage(vm.ready(), vm.search.value, searching = false, fetching = false)
                vm.setFocused(true)
                runCurrent()
                val matches = vm.search.arrives { it.suggested.isNotEmpty() }
                for (items in listOf(modelsItems(page), modelsItems(page.copy(search = matches, searching = true)))) {
                    val under = items.dropWhile { it != ModelsItem.Label(SUGGESTED) }.drop(1)
                    for (row in under.takeWhile { it !is ModelsItem.Label }.filterIsInstance<ModelsItem.Row>()) {
                        assertTrue("${row.entry.name} on $facts", label(row.entry, facts) in GOOD)
                    }
                }
            }
        }

    /** Focusing the empty field lists browse's suggestions where browse had them, the rest only after them. */
    @Test fun focusingTheEmptyFieldKeepsBrowsesSuggestionsInTheirOrder() =
        runTest {
            val vm = viewModel()
            val browse = vm.browse.arrives { it != null && it.suggested.isNotEmpty() }!!.suggested
            vm.setFocused(true)
            runCurrent()
            val search = vm.search.arrives { it.suggested.size >= browse.size }.suggested
            assertEquals(browse.map { it.repo }, search.take(browse.size).map { it.repo })
        }

    /** A model on the phone runs as its suggestion and its card say: speed from the model file alone. */
    @Test fun aModelOnThePhoneHasTheFitItsSuggestionHad() =
        runTest {
            val gemma = Catalog.suggested[1]
            // a GPU phone on which Gemma 3 4B's total (3.3\u00A0GB) is slow but its model file (2.5\u00A0GB) runs well
            val gpu = DeviceFacts(budgetBytes = 16L shl 30, chip = DeviceKind.Gpu)
            val suggestion = viewModel(facts = gpu).fit(ModelEntry.of(gemma), backgroundScope).arrives { it != null }
            val library = LibraryModel(gemma.key, gemma.realName, gemma.modelBytes, null, false, gemma.mmprojBytes)
            val onPhone = viewModel(facts = gpu).fit(ModelEntry.of(library), backgroundScope).arrives { it != null }
            assertEquals(FitLabel.RunsWell, suggestion?.label)
            assertEquals("the row on the phone", suggestion, onPhone)
            assertEquals("the switcher", suggestion, Fits.quick(library, gpu))
        }

    @Test fun typingFiltersTheLocalModelsAtOnceAndTheHubWaitsForTheDebounce() =
        runTest {
            val vm = viewModel()
            vm.ready()
            vm.setFocused(true)
            type(vm, "qw")
            assertEquals(
                listOf("Qwen3.5 0.8B", "Qwen3.5 4B", "Qwen3.5 9B"),
                vm.search.value.local
                    .map { it.name },
            )
            vm.hubRows()
            assertEquals("the stored pages at once", listOf("qw"), cache.asked.map { it.text })
            assertEquals("the first page is fetched 350 ms after the last keystroke", listOf(350L), cache.delays)
        }

    @Test fun oneCharacterNeverAsksTheHub() =
        runTest {
            val vm = viewModel()
            vm.ready()
            type(vm, "q")
            // the page draws no Hub part under two characters (HubAnswersTest); here, no list is even opened
            val pages = backgroundScope.launch { vm.hubPages.collect {} }
            advanceTimeBy(1_000)
            runCurrent()
            assertTrue(cache.asked.isEmpty())
            pages.cancel()
        }

    // search: the Hub

    @Test fun theHubIsAskedWithTheDefaultFiltersFitsThisPhoneMostDownloaded() =
        runTest {
            val vm = viewModel()
            vm.ready()
            type(vm, " Qwen ")
            vm.hubRows()
            assertEquals(SearchFilters().query("qwen", phone), cache.asked.single())
            assertEquals(Guess.fitCap(phone), cache.asked.single().maxParameters)
        }

    @Test fun theHubsRowsKeepTheHubsOrder() =
        runTest {
            cache.stored.value =
                mapOf(
                    "abliterated" to
                        listOf(
                            result("Qwen3.8 27B", downloads = 9_000_000),
                            result("Abliterated Small", downloads = 10_000),
                            result("Llama abliterated", downloads = 50_000),
                        ),
                )
            val vm = viewModel()
            vm.ready()
            type(vm, "abliterated")
            assertEquals(
                "never reordered here: a page arriving would reshuffle the list",
                listOf("Qwen3.8 27B", "Abliterated Small", "Llama abliterated"),
                vm.hubRows(),
            )
        }

    @Test fun typingQwenThenGemmaShowsOnlyGemmasRows() =
        runTest {
            cache.stored.value = mapOf("qwen" to listOf(result("Qwen Late")), "gemma" to listOf(result("Gemma Hub")))
            val vm = viewModel()
            vm.ready()
            type(vm, "qwen")
            type(vm, "gemma")
            assertEquals(listOf("Gemma Hub"), vm.hubRows())
            assertEquals("gemma", vm.search.value.query)
        }

    @Test fun fetchingIsTheQuerysPageFetchAndClearingEndsIt() =
        runTest {
            val vm = viewModel()
            vm.ready()
            cache.fetchingNow.value = setOf(SearchFilters().query("qwen", phone).key)
            type(vm, "qwen")
            assertTrue("the field's line runs while the Hub is asked", vm.fetching.value)
            type(vm, "gemma")
            assertFalse("another query's fetch is not this one's", vm.fetching.value)
            type(vm, "qwen")
            assertTrue(vm.fetching.value)
            type(vm, "")
            assertFalse(vm.fetching.value)
        }

    @Test fun retryAsksTheHubAgainForTheSameQuery() =
        runTest {
            val vm = viewModel()
            vm.ready()
            type(vm, "phi")
            vm.hubRows()
            vm.retry()
            runCurrent()
            vm.hubRows()
            assertEquals(listOf("phi", "phi"), cache.asked.map { it.text })
        }

    @Test fun theFiltersComeFromTheSettingsAndAChangeIsSavedAndAskedWith() =
        runTest {
            val saved = MutableStateFlow(SearchFilters(sort = SearchOrder.Newest))
            val vm = viewModel(filters = saved)
            vm.ready()
            assertEquals(SearchOrder.Newest, vm.filters.value.sort)
            type(vm, "qwen")
            vm.hubRows()
            assertEquals(SearchSort.Newest, cache.asked.last().sort)
            vm.setFilters { SearchFilters(size = SizeFilter.Any, seesImages = true) }
            runCurrent()
            assertEquals(SearchFilters(size = SizeFilter.Any, seesImages = true), saved.value)
            vm.hubRows()
            assertNull("any size: no cap", cache.asked.last().maxParameters)
            assertTrue(cache.asked.last().seesImages)
        }

    /** Rows stored under the defaults never show before the saved filters are read: the Hub's part waits for them. */
    @Test fun theHubWaitsForTheSavedFiltersBeforeAsking() =
        runTest {
            val late = MutableSharedFlow<SearchFilters>(replay = 1)
            val vm = viewModel(savedFilters = late)
            vm.ready()
            type(vm, "qwen")
            val pages = backgroundScope.launch { vm.hubPages.collect {} }
            advanceTimeBy(1_000)
            runCurrent()
            assertTrue("nothing asked under the default filters", cache.asked.isEmpty())
            late.emit(SearchFilters(sort = SearchOrder.Newest))
            runCurrent()
            vm.hubRows()
            assertEquals(listOf(SearchSort.Newest), cache.asked.map { it.sort }.distinct())
            pages.cancel()
        }

    /** "Fits this phone" under the smallest model (F176, D128) matches nothing: the Hub isn't asked, the page says. */
    @Test fun aPhoneWhereNothingFitsIsToldSoAndTheHubIsNotAsked() =
        runTest {
            val tiny = DeviceFacts(budgetBytes = 1L shl 20, chip = DeviceKind.Gpu)
            assertTrue("the case under test: a cap under any model", Guess.fitCap(tiny) < Guess.SMALLEST_MODEL)
            assertTrue(Guess.fitCap(DeviceFacts(0, DeviceKind.Gpu)) < Guess.SMALLEST_MODEL)
            val filters = MutableStateFlow(SearchFilters())
            val vm = viewModel(facts = tiny, filters = filters)
            val nothingFits = vm.nothingFits.keepAlive(backgroundScope)
            vm.ready()
            searchFor(vm, "qwen")
            runCurrent()
            assertTrue(nothingFits.value)
            assertTrue(cache.asked.isEmpty())
            vm.setFilters { it.copy(size = SizeFilter.Any) }
            runCurrent()
            assertFalse("any size has no cap", nothingFits.value)
            vm.hubRows()
            assertNull(cache.asked.single().maxParameters)
        }

    @Test fun localMatchesAreNeverFilteredByTheFilters() =
        runTest {
            val vm = viewModel(filters = MutableStateFlow(SearchFilters(seesImages = true)))
            vm.ready()
            type(vm, "qw")
            assertEquals(
                listOf("Qwen3.5 0.8B", "Qwen3.5 4B", "Qwen3.5 9B"),
                vm.search.value.local
                    .map { it.name },
            )
        }

    @Test fun aHubRowForAModelListedLocallyIsLeftOut() =
        runTest {
            testHub.install(HfModel.parse("someone/Phi-GGUF:Q4_K_M"))
            cache.stored.value =
                mapOf(
                    "phi" to
                        listOf(
                            // the library's own repo, another case
                            result("Phi", repo = "SOMEONE/phi-gguf", groupKey = "other"),
                            // the library's model by group key, another upload
                            result("Phi again", repo = "else/Phi-GGUF", groupKey = "phi"),
                            // a group whose members include the library's repo
                            result(
                                "Phi group",
                                repo = "third/Phi-x-GGUF",
                                groupKey = "x",
                                repos = listOf("someone/Phi-GGUF"),
                            ),
                            result("Phi mini", repo = "fourth/Phi-mini-GGUF", groupKey = "phi-mini"),
                        ),
                )
            val vm = viewModel()
            vm.browse.arrives { it != null && it.onPhone.isNotEmpty() }
            type(vm, "phi")
            assertEquals(
                listOf("Phi"),
                vm.search.value.local
                    .map { it.name },
            )
            assertEquals("the local row carries its state", listOf("Phi mini"), vm.hubRows())
        }

    @Test fun recentSearchesComeFromTheRepositoryAndOnlySubmitsAreKept() =
        runTest {
            cache.recent.value = listOf("gemma", "phi")
            val vm = viewModel()
            vm.ready()
            assertEquals(listOf("gemma", "phi"), vm.search.arrives { it.recent.isNotEmpty() }.recent)
            searchFor(vm, "qwen")
            assertTrue("a debounced query is not a submit", cache.remembered.isEmpty())
            vm.submit()
            runCurrent()
            assertEquals(listOf("qwen"), cache.remembered)
            vm.pickRecent("phi")
            runCurrent()
            assertEquals("phi", vm.query.value)
            assertTrue(vm.searching.value)
            assertEquals(listOf("qwen", "phi"), cache.remembered)
        }

    @Test fun whatWasTypedSurvivesProcessDeath() =
        runTest {
            val saved = SavedStateHandle()
            viewModel(savedState = saved).setQuery("gemma")
            val restored = SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) })
            assertEquals("gemma", viewModel(savedState = restored).query.value)
        }

    // remove, cancel, pause

    @Test fun askingToRemoveDeletesNothingUntilConfirmed() =
        runTest {
            testHub.install(swift)
            val vm = viewModel()
            vm.browse.arrives { it != null && it.onPhone.isNotEmpty() }
            val model = models.library.first().single()
            vm.removal.ask(model)
            assertEquals(RemoveQuestion.Remove(model), vm.removal.question.value)
            vm.removal.dismiss()
            assertNull(vm.removal.question.value)
            assertTrue("dismissing keeps the model", testHub.onPhone(swift))
            vm.removal.ask(model)
            vm.removal.confirm()
            withContext(Dispatchers.Default) { eventually("the model is deleted") { !testHub.onPhone(swift) } }
            assertNull(vm.removal.question.value)
        }

    @Test fun deletingTheServedModelAsksToStopServing() =
        runTest {
            testHub.install(swift)
            val served = MutableStateFlow<HfModel?>(swift)
            val vm = viewModel(served = served)
            vm.browse.arrives { it != null && it.onPhone.isNotEmpty() }
            val model = models.library.first().single()
            // the swipe asks to stop serving instead of the plain remove question
            vm.removal.ask(model)
            assertEquals(RemoveQuestion.StopServing(model), vm.removal.question.value)
            vm.removal.dismiss()
            assertNull(vm.removal.question.value)
            assertEquals(swift, served.value)
            assertTrue("dismissing keeps the model", testHub.onPhone(swift))
            // confirmed, serving stops first, then the model is deleted
            vm.removal.ask(model)
            vm.removal.confirm()
            withContext(Dispatchers.Default) { eventually("the model is deleted") { !testHub.onPhone(swift) } }
            assertNull(served.value)
            assertNull(vm.removal.question.value)
        }

    @Test fun aConfirmedRemovalFinishesThoughThePageCloses() =
        runTest {
            testHub.install(swift)
            val served = MutableStateFlow<HfModel?>(swift)
            val stopping = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            val remover =
                remover(served) {
                    stopping.complete(Unit)
                    stopped.await()
                    served.value = null
                }
            val vm = viewModel(remover = remover)
            vm.browse.arrives { it != null && it.onPhone.isNotEmpty() }
            vm.removal.ask(models.library.first().single())
            vm.removal.confirm()
            stopping.await()
            vm.clear()
            stopped.complete(Unit)
            withContext(Dispatchers.Default) { eventually("the model is deleted") { !testHub.onPhone(swift) } }
            assertNull(served.value)
        }

    /** What couldn't be removed is said on the page, though the one that asked has closed. */
    @Test fun aFailedRemovalIsSaidOnThePageOpenedNext() =
        runTest {
            testHub.install(swift)
            scheduler.cancelFailure = IllegalStateException("WorkManager's database is gone")
            val served = MutableStateFlow<HfModel?>(swift)
            val stopping = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            val remover =
                remover(served) {
                    stopping.complete(Unit)
                    stopped.await()
                    served.value = null
                }
            val vm = viewModel(remover = remover)
            vm.browse.arrives { it != null && it.onPhone.isNotEmpty() }
            val model = models.library.first().single()
            vm.removal.ask(model)
            vm.removal.confirm()
            stopping.await()
            vm.clear()
            val next = viewModel(remover = remover)
            stopped.complete(Unit)
            assertEquals(Problem("Couldn't remove ${model.name}.", "Try again."), next.problem.arrives { it != null })
            next.dismissProblem()
            assertNull(next.problem.arrives { it == null })
        }

    @Test fun servingThatStartsAfterTheQuestionStillAsks() =
        runTest {
            testHub.install(swift)
            val served = MutableStateFlow<HfModel?>(null)
            val vm = viewModel(served = served)
            vm.browse.arrives { it != null && it.onPhone.isNotEmpty() }
            val model = models.library.first().single()
            vm.removal.ask(model)
            assertEquals(RemoveQuestion.Remove(model), vm.removal.question.value)
            served.value = swift
            vm.removal.confirm()
            assertEquals(RemoveQuestion.StopServing(model), vm.removal.question.value)
            assertTrue("nothing deleted while it is served", testHub.onPhone(swift))
        }

    @Test fun aRemoveThatCantStopTheWorkSaysSo() =
        runTest {
            testHub.install(swift)
            val vm = viewModel()
            vm.browse.arrives { it != null && it.onPhone.isNotEmpty() }
            val model = models.library.first().single()
            scheduler.cancelFailure = IllegalStateException("WorkManager's database is gone")
            vm.removal.ask(model)
            vm.removal.confirm()
            assertEquals(Problem("Couldn't remove ${model.name}.", "Try again."), vm.problem.arrives { it != null })
            assertTrue("nothing was deleted", testHub.onPhone(swift))
        }

    @Test fun lastUseReadsInPlainWords() =
        runTest {
            val vm = viewModel()

            fun model(ago: Long?) = ModelEntry.of(LibraryModel(swift, "Qwen3.5 0.8B", 1, ago?.let { now - it }, false))
            assertEquals("Used today", vm.lastUsed(model(1_000)))
            assertEquals("Yesterday", vm.lastUsed(model(day + 60_000)))
            assertEquals("3 days ago", vm.lastUsed(model(3 * day)))
            assertEquals("Not used yet", vm.lastUsed(model(null)))
        }

    @Test fun usedAgoNeverGoesNegative() {
        assertEquals("Used today", Format.usedAgo(now + day, now, ZoneOffset.UTC))
    }
}
