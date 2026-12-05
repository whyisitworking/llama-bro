package com.suhel.llamabro.demo.models

import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.english
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun downloadCountFormats() {
        assertEquals("412", Format.downloads(412))
        assertEquals("880k", Format.downloads(880_000))
        assertEquals("1.2M", Format.downloads(1_234_567))
        assertEquals("0", Format.downloads(0))
        assertEquals("1M", Format.downloads(1_000_000))
        assertEquals("1.5k", Format.downloads(1_500))
        assertEquals("12k", Format.downloads(12_345))
    }

    @Test fun timeLeftLineFormats() {
        assertEquals("under a minute left", Format.timeLeftLine(20).english)
        assertEquals("3\u00A0min left", Format.timeLeftLine(180).english)
    }

    @Test fun downloadTimeFormats() {
        assertEquals("under a minute", Format.downloadTimeText(100_000_000).english)
        assertEquals("under a minute", Format.downloadTimeText(479_999_999).english)
        assertEquals("about 1\u00A0min", Format.downloadTimeText(480_000_000).english)
        assertEquals("about 2\u00A0min", Format.downloadTimeText(480_000_001).english)
        assertEquals("about 3\u00A0min", Format.downloadTimeText(1_440_000_000).english)
        assertEquals("about 6\u00A0min", Format.downloadTimeText(2_740_937_888).english)
    }

    @Test fun aSizeOverAGigabyteHasOneDecimal() {
        assertEquals("2.7\u00A0GB", Format.sizeText(2_740_937_888).english)
        assertEquals("5.7\u00A0GB", Format.sizeText(5_680_522_464).english)
        assertEquals("10.0\u00A0GB", Format.sizeText(10_000_000_000).english)
    }

    @Test fun aSizeNeverReadsZeroGigabytes() {
        assertEquals("36\u00A0MB", Format.sizeText(36_685_152).english)
        assertEquals("739\u00A0MB", Format.sizeText(739_863_648).english)
        assertEquals("1.0\u00A0GB", Format.sizeText(1_000_000_000).english)
        assertEquals("3.4\u00A0GB", Format.sizeText(3_416_507_232).english)
        assertEquals("36\u00A0MB", Format.storageText(36_685_152).english)
    }

    @Test fun timeLeftReadsInSecondsThenMinutes() {
        assertEquals("about 1\u00A0s", Format.timeLeftAbout(0).english)
        assertEquals("about 40\u00A0s", Format.timeLeftAbout(40).english)
        assertEquals("about 1\u00A0min", Format.timeLeftAbout(60).english)
        assertEquals("about 3\u00A0min", Format.timeLeftAbout(121).english)
    }

    @Test fun storageDropsTheDecimalFromTenGigabytes() {
        assertEquals("6.1\u00A0GB", Format.storageText(6_100_000_000).english)
        assertEquals("120\u00A0GB", Format.storageText(120_000_000_000).english)
        assertEquals("10\u00A0GB", Format.storageText(10_000_000_000).english)
    }

    @Test fun arrivedSaysBothNumbersInTheTotalsUnit() {
        // one string, never a flip at 1\u00A0GB
        assertEquals("0.0 of 3.4\u00A0GB", Format.arrivedText(45_000_000, 3_400_000_000).english)
        assertEquals("0.9 of 3.4\u00A0GB", Format.arrivedText(900_000_000, 3_400_000_000).english)
        assertEquals("1.2 of 3.4\u00A0GB", Format.arrivedText(1_200_000_000, 3_400_000_000).english)
        assertEquals("35 of 740\u00A0MB", Format.arrivedText(35_000_000, 740_000_000).english)
        assertEquals("310 of 740\u00A0MB", Format.arrivedText(310_000_000, 740_000_000).english)
    }

    @Test fun dottedJoinsWithTheMiddotBoundToBothNeighboursAndSkipsWhatIsEmpty() {
        assertEquals(
            "Markdown\u00A0· 6\u00A0passages",
            Format.dottedText("Markdown".asUiText(), null, "".asUiText(), "6\u00A0passages".asUiText()).english,
        )
        assertEquals("only", Format.dottedText("only".asUiText(), null).english)
        assertEquals("", Format.dottedText(null, " ".asUiText()).english)
    }
}
