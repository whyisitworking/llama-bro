package com.suhel.llamabro.demo.chat

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.suhel.llamabro.chat.Sampling
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.ImageStore
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.data.settings.CardSampling
import com.suhel.llamabro.demo.data.settings.Knob
import com.suhel.llamabro.demo.data.settings.Knobs
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.hub.testing.FakeLlamaBroHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * A model the catalog lacks starts from the hub's recommended sampling (D60, D79): the file's, else the base model's.
 */
class RecommendedCardTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Where the lookups run for the tests that check a lookup did not start: every launched lookup has run once it is
     * idle, so a stray one is counted rather than raced.
     */
    private val lookups = TestCoroutineScheduler()
    private val lookupScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(lookups))

    @After fun stop() {
        scope.cancel()
        lookupScope.cancel()
    }

    private var now = 0L

    private fun store(lookupsOn: CoroutineScope = scope, recommended: suspend (HfModel) -> HubCard): SamplingStore {
        val settings =
            SettingsRepository(
                PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "s.preferences_pb") },
            )
        val chats = ChatRepository(FakeChatDao(), ImageStore(File(folder.root, "images")), System::currentTimeMillis)
        return SamplingStore(settings, chats, recommended, lookupsOn) { now }
    }

    @Test fun theFilesValuesWinOverTheBaseModels() {
        val card =
            recommendedCard(
                fromFile = Sampling { temperature = 0f },
                fromBaseModel =
                    Sampling {
                        temperature = 0.6f
                        topK = 20
                    },
            )
        // what loads by default is what the person sees; the base model's values don't overwrite the file's choice
        assertEquals(Knobs.of(Knob.Temperature to 0f), card?.thinking)
        assertEquals(card?.thinking, card?.answering)
    }

    @Test fun theBaseModelsValuesServeWhenTheFileHasNone() {
        val card =
            recommendedCard(
                fromFile = null,
                fromBaseModel =
                    Sampling {
                        temperature = 0.6f
                        topP = 0.95f
                        topK = 20
                        repeatPenalty = 1.1f // not a knob a person can change (D60): left out
                    },
            )
        assertEquals(Knobs.of(Knob.Temperature to 0.6f, Knob.TopP to 0.95f, Knob.TopK to 20f), card?.thinking)
    }

    @Test fun theRecommendedValuesReachTheRequestExactly() {
        // 0 and -1 turn Top K off, and the rest lie past a slider's ends or between its hundredths
        for (topK in listOf(0, -1, 200)) {
            val card = recommendedCard(Sampling { this.topK = topK }, null)
            assertEquals(topK, SamplingLayers(card, Knobs.None).sampling(thinks = true, maxTokens = null).topK)
        }
        val fine =
            Sampling {
                temperature = 0.001f
                topP = 0.995f
                minP = 0.001f
                presencePenalty = -0.5f
            }
        val sent =
            SamplingLayers(recommendedCard(null, fine), Knobs.None).sampling(thinks = false, maxTokens = null)
        assertEquals(0.001f, sent.temperature)
        assertEquals(0.995f, sent.topP)
        assertEquals(0.001f, sent.minP)
        assertEquals(-0.5f, sent.presencePenalty)
    }

    @Test fun aRecommendedNumberThatIsNotFiniteIsNeitherShownNorSent() {
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, "1e39".toFloat())) {
            val source =
                Sampling {
                    temperature = bad
                    topP = 0.995f
                    minP = bad
                    presencePenalty = bad
                }
            for (card in listOf(recommendedCard(source, null), recommendedCard(null, source))) {
                val layers = SamplingLayers(card, Knobs.None)
                assertEquals(
                    listOf("0.8", "0.995", "40", "0.05", "0"),
                    layers.resolve(thinks = true).map { (knob, shown) -> knob.format(shown.value).english },
                )
                assertEquals(Sampling { topP = 0.995f }, layers.sampling(thinks = true, maxTokens = null))
            }
            assertNull(recommendedCard(Sampling { temperature = bad }, null))
        }
    }

    @Test fun neitherSourceIsNoCard() {
        assertNull(recommendedCard(null, null))
        assertNull(recommendedCard(Sampling { repeatPenalty = 1.1f }, null))
    }

    @Test fun theHubsRecommendationReachesTheLayersFromTheFakeHub() =
        runBlocking {
            FakeLlamaBroHub {
                repo("someone/Thing-GGUF") {
                    baseModel = "someone/Thing"
                    gguf("Thing-Q4_K_M.gguf")
                }
                repo("someone/Thing") { generationConfig("""{"temperature":0.7,"top_p":0.8}""") }
            }.use { fake ->
                val model = HfModel.parse("someone/Thing-GGUF:Q4_K_M")
                // the card arrives when the hub answers, in the background
                val layers =
                    withTimeout(5_000) { store { fake.hub.recommendedCard(it) }.model(model).first { it.card != null } }
                assertEquals(Knobs.of(Knob.Temperature to 0.7f, Knob.TopP to 0.8f), layers.card?.thinking)
                assertEquals(KnobSource.Card, layers.resolve(thinks = false).getValue(Knob.Temperature).source)
            }
        }

    @Test fun onlyAnAnswerGivenOfflineIsAskedAgain() =
        runBlocking {
            FakeLlamaBroHub {
                // no base model named: online, that is the final answer; offline, it can't be told apart
                repo("someone/Plain-GGUF") { gguf("Plain-Q4_K_M.gguf", sampling = Sampling { temperature = 0.6f }) }
            }.use { fake ->
                val model = HfModel.parse("someone/Plain-GGUF:Q4_K_M")
                fake.hub.download(model).collect()
                assertTrue("online, a repo with no base model is settled", fake.hub.recommendedCard(model).final)
                fake.offline = true
                assertFalse("offline, asked again later", fake.hub.recommendedCard(model).final)
            }
        }

    private val other = HfModel.parse("someone/Thing-GGUF:Q4_K_M")
    private val thing = CardSampling(Knobs.of(Knob.Temperature to 0.7f))

    @Test fun aCatalogModelKeepsItsCardAndTheHubIsAskedOncePerModel() =
        runBlocking {
            val asked = AtomicInteger()
            val store =
                store(lookupScope) {
                    asked.incrementAndGet()
                    HubCard(null)
                }
            val swift = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")
            assertEquals(Catalog.byKey(swift)?.sampling, store.card(swift))
            lookups.advanceUntilIdle()
            assertEquals(0, asked.get())
            assertNull(store.card(other))
            lookups.advanceUntilIdle()
            assertEquals(1, asked.get())
            assertNull(store.card(other))
            lookups.advanceUntilIdle()
            assertEquals("an answer, even none, is kept", 1, asked.get())
        }

    @Test fun aTurnDoesNotWaitForTheLookup() =
        runBlocking {
            // Wi-Fi with no route: the lookup hangs
            val asked = AtomicInteger()
            val store =
                store {
                    asked.incrementAndGet()
                    awaitCancellation()
                }
            // the lookup never returns, so a card() that waited for it would still be blocked when the join gives up;
            // card() isn't a suspend function, so a thread rather than withTimeout, which couldn't interrupt it
            var cards: List<CardSampling?>? = null
            val turn = thread { cards = listOf(store.card(other), store.card(other)) }
            turn.join(5_000)
            assertFalse("the turn waited for the lookup", turn.isAlive)
            assertEquals("nothing is sent: the file's own values apply", listOf(null, null), cards)
            eventually("the lookup starts") { asked.get() > 0 }
            assertEquals("one lookup under way, not one per turn", 1, asked.get())
        }

    @Test fun aFailedLookupIsNotRetriedOnEveryTurnButLater() =
        runBlocking {
            val asked = AtomicInteger()
            val store =
                store(lookupScope) {
                    asked.incrementAndGet()
                    throw IOException("no route")
                }
            store.card(other)
            lookups.advanceUntilIdle()
            assertEquals(1, asked.get())
            repeat(3) { store.card(other) }
            lookups.advanceUntilIdle()
            assertEquals("backed off", 1, asked.get())
            now += 5 * 60_000L
            store.card(other)
            lookups.advanceUntilIdle()
            assertEquals("asked again later", 2, asked.get())
        }

    @Test fun anOfflineAnswerServesNowAndIsAskedAgainLater() =
        runBlocking {
            // offline: the file's values, and no base model read; online later: the base model's too
            val fileOnly = CardSampling(Knobs.of(Knob.TopK to 40f))
            val asked = AtomicInteger()
            val store =
                store(lookupScope) {
                    if (asked.incrementAndGet() == 1) HubCard(fileOnly, final = false) else HubCard(thing)
                }
            store.card(other)
            lookups.advanceUntilIdle()
            assertEquals(fileOnly, store.card(other))
            lookups.advanceUntilIdle()
            assertEquals("not asked again at once", 1, asked.get())
            now += 5 * 60_000L
            assertEquals("the offline answer serves until the next one comes", fileOnly, store.card(other))
            lookups.advanceUntilIdle()
            assertEquals(thing, store.card(other))
            now += 5 * 60_000L
            store.card(other)
            lookups.advanceUntilIdle()
            assertEquals("a final answer is kept", 2, asked.get())
        }

    @Test fun theAnswerServesTheTurnsAfterIt() =
        runBlocking {
            val store = store { HubCard(thing) }
            assertNull("the first turn goes without", store.card(other))
            eventually("the answer comes") { store.card(other) != null }
            assertEquals(thing, store.card(other))
        }
}
