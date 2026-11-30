package com.suhel.llamabro.demo.models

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

    @Test fun timeLeftTextFormats() {
        assertEquals("under a minute left", Format.timeLeftText(20))
        assertEquals("3\u00A0min left", Format.timeLeftText(180))
    }

    @Test fun downloadTimeFormats() {
        assertEquals("under a minute", Format.downloadTime(100_000_000))
        assertEquals("under a minute", Format.downloadTime(479_999_999))
        assertEquals("about 1\u00A0min", Format.downloadTime(480_000_000))
        assertEquals("about 2\u00A0min", Format.downloadTime(480_000_001))
        assertEquals("about 3\u00A0min", Format.downloadTime(1_440_000_000))
        assertEquals("about 6\u00A0min", Format.downloadTime(2_740_937_888))
    }

    @Test fun sizeInGbHasOneDecimal() {
        assertEquals("2.7\u00A0GB", Format.sizeInGb(2_740_937_888))
        assertEquals("0.5\u00A0GB", Format.sizeInGb(532_517_120))
        assertEquals("5.7\u00A0GB", Format.sizeInGb(5_680_522_464))
        assertEquals("10.0\u00A0GB", Format.sizeInGb(10_000_000_000))
    }

    @Test fun aSizeNeverReadsZeroGigabytes() {
        assertEquals("36\u00A0MB", Format.size(36_685_152))
        assertEquals("739\u00A0MB", Format.size(739_863_648))
        assertEquals("1.0\u00A0GB", Format.size(1_000_000_000))
        assertEquals("3.4\u00A0GB", Format.size(3_416_507_232))
        assertEquals("36\u00A0MB", Format.storage(36_685_152))
    }

    @Test fun timeLeftReadsInSecondsThenMinutes() {
        assertEquals("about 1\u00A0s", Format.timeLeft(0))
        assertEquals("about 40\u00A0s", Format.timeLeft(40))
        assertEquals("about 1\u00A0min", Format.timeLeft(60))
        assertEquals("about 3\u00A0min", Format.timeLeft(121))
    }

    @Test fun storageDropsTheDecimalFromTenGigabytes() {
        assertEquals("6.1\u00A0GB", Format.storage(6_100_000_000))
        assertEquals("120\u00A0GB", Format.storage(120_000_000_000))
        assertEquals("10\u00A0GB", Format.storage(10_000_000_000))
    }

    @Test fun arrivedSaysBothNumbersInTheTotalsUnit() {
        // one string, never a flip at 1\u00A0GB
        assertEquals("0.0 of 3.4\u00A0GB", Format.arrived(45_000_000, 3_400_000_000))
        assertEquals("0.9 of 3.4\u00A0GB", Format.arrived(900_000_000, 3_400_000_000))
        assertEquals("1.2 of 3.4\u00A0GB", Format.arrived(1_200_000_000, 3_400_000_000))
        assertEquals("35 of 740\u00A0MB", Format.arrived(35_000_000, 740_000_000))
        assertEquals("310 of 740\u00A0MB", Format.arrived(310_000_000, 740_000_000))
    }

    @Test fun dottedJoinsWithTheMiddotBoundToBothNeighboursAndSkipsWhatIsEmpty() {
        assertEquals(
            "Markdown\u00A0· 6\u00A0passages",
            Format.dotted("Markdown", null, "", "6\u00A0passages"),
        )
        assertEquals("only", Format.dotted("only", null))
        assertEquals("", Format.dotted(null, " "))
    }
}
