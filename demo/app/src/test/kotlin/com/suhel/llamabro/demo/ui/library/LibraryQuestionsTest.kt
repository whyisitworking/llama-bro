package com.suhel.llamabro.demo.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.ui.models.DownloadLine
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The embedder's download is as any other's, and each of the page's questions goes with what it is about. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class LibraryQuestionsTest {
    @get:Rule
    val rule = createComposeRule()

    private val stopped = arriving(DownloadStage.Stopped)
    private val ready = EmbedderCard.Ready("BGE Small", "On this phone · 36 MB".asUiText(), removable = true)
    private var embedder by mutableStateOf<EmbedderCard?>(stopped)
    private lateinit var questions: LibraryQuestions
    private val did = mutableListOf<String>()

    private fun arriving(stage: DownloadStage, fraction: Float = 0.33f) =
        EmbedderCard.Arriving("BGE Small", DownloadLine(stage, "Q8_0", fraction, "12 of 36 MB".asUiText()))

    private fun pageOf(card: EmbedderCard) =
        LibraryPage(
            card,
            emptyList(),
            passages = "".asUiText(),
            LibraryBar(LibraryBar.Kind.Add, "Add a document".asUiText()),
        )

    private fun show() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                val page = embedder?.let(::pageOf)
                questions = rememberQuestions(page)
                LibraryContent(
                    page,
                    LibraryActions(
                        onAskRemoveEmbedder = { questions.asking = Asking(embedder = it) },
                        onAskStopEmbedder = { questions.asking = Asking(download = it) },
                        onStopEmbedder = { did += "stop" },
                        onPauseEmbedder = { did += "pause" },
                        onGetEmbedder = { did += "get" },
                        onRemoveEmbedder = { did += "remove" },
                    ),
                    asking = questions.asking,
                )
            }
        }
        rule.waitForIdle()
    }

    @Test fun itsRingPausesResumesAndTriesAgainAndItsCrossCancels() {
        show()
        for ((stage, control) in listOf(
            DownloadStage.Downloading to "Pause",
            DownloadStage.Paused to "Resume",
            DownloadStage.Stopped to "Try again",
        )) {
            embedder = arriving(stage)
            rule.waitForIdle()
            rule.onNodeWithContentDescription(control).performClick()
        }
        assertEquals(listOf("pause", "get", "get"), did)
        embedder = arriving(DownloadStage.Paused)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Cancel the download of BGE Small").performClick()
        assertEquals("so little is cancelled at once", "stop", did.last())
    }

    @Test fun aStoppedOneAsksAndSaysOnlyWhatHasArrived() {
        show()
        rule.onNodeWithContentDescription("Remove the download of BGE Small").performClick()
        rule.onNodeWithText("BGE Small: the part that has arrived will be deleted.").assertExists()
        embedder = arriving(DownloadStage.Stopped, fraction = 0f)
        rule.waitForIdle()
        rule.onNodeWithText("BGE Small: nothing has arrived yet.").assertExists()
        assertEquals(emptyList<String>(), did)
    }

    /** It landed while it was asked about: the next thing on the row is the model, which nobody asked to remove. */
    @Test fun aDownloadsQuestionIsNeverTheModelsAndNeverComesBack() {
        show()
        rule.runOnIdle { questions.asking = Asking(download = true) }
        for (next in listOf(ready, stopped)) {
            embedder = next
            rule.waitForIdle()
            assertEquals(Asking(), questions.asking)
            rule.onNodeWithText("Remove BGE Small?").assertDoesNotExist()
            rule.onNodeWithText("Remove this download?").assertDoesNotExist()
        }
    }

    @Test fun theModelsQuestionGoesWithIt() {
        embedder = ready
        show()
        rule.onNodeWithContentDescription("Remove BGE Small").performClick()
        rule.onNodeWithText("Remove BGE Small?").assertExists()
        for (next in listOf(stopped, ready)) {
            embedder = next
            rule.waitForIdle()
            rule.onNodeWithText("Remove BGE Small?").assertDoesNotExist()
        }
    }

    /** A rotation reads the page again: until then there is nothing to say that what is asked about has gone. */
    @Test fun aQuestionOutlivesARotation() {
        val restoration = StateRestorationTester(rule)
        restoration.setContent { questions = rememberQuestions(embedder?.let(::pageOf)) }
        rule.runOnIdle {
            questions.asking = Asking(download = true)
            embedder = null
        }
        restoration.emulateSavedInstanceStateRestore()
        assertEquals(Asking(download = true), questions.asking)
        embedder = stopped
        rule.waitForIdle()
        assertEquals(Asking(download = true), questions.asking)
    }
}
