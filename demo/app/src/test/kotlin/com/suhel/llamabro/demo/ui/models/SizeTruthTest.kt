package com.suhel.llamabro.demo.ui.models

import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.models.Cached
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.RepoFile
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.text.englishOrNull
import com.suhel.llamabro.hub.HfModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every size a model shows is true: one total (the model and its image reader), and never "0.0 GB". */
class SizeTruthTest {
    private val key = HfModel.parse("someone/small-GGUF:Q4_K_M")
    private val small = LibraryModel(key, "Small", 30_000_000, null, isDefault = false, readerBytes = 6_000_000)
    private val file = RepoFile("small-Q4_K_M.gguf", "Q4_K_M", 30_000_000, 6_000_000)
    private val choices = CardChoices(device = DeviceFacts(8L shl 30, DeviceKind.Cpu))

    private fun card(onPhone: LibraryModel?): CardView {
        val here = RepoHere(null, onPhone, setOfNotNull(onPhone?.key?.tag))
        val inputs = CardInputs(here, null, Cached(listOf(file), false, null))
        val row = ModelEntry.ofKey(key, "Small")
        return CardViews(row, null).of(inputs, PageView.None, choices)
    }

    @Test fun aSmallModelsSizeIsItsTotalInMegabytesWhereverItShows() {
        val absent = card(null)
        val shown =
            listOf(
                "row" to
                    ModelEntry
                        .of(small)
                        .size!!
                        .text()
                        .english,
                "guessed row" to SizeText.About(36_000_000).text().english,
                "card" to
                    card(small)
                        .state.text.englishOrNull
                        .orEmpty(),
                // the foot says Download and its time; the size is the choice's, just above it (D252)
                "choice" to
                    Format
                        .sizeText(
                            absent.choice!!
                                .quants
                                .single { it.quant == absent.choice!!.selected }
                                .bytes,
                        ).english,
                "storage" to storageNote(StorageInfo(small.totalBytes, 120_000_000_000)).english,
            )
        for ((where, text) in shown) {
            assertTrue("$where: $text", "36\u00A0MB" in text)
            assertFalse("$where: $text", "0.0" in text)
        }
        assertEquals(listOf(36_000_000L), absent.choice!!.quants.map { it.bytes })
    }
}
