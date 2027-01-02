package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

/** 5.8.87: the Tests page tidied. */
class TestPageTidyTest {
    // One estimate for a pair, alone or in a batch. Measured once: 6 pairs in 4,378 s on the NAS (20 Dec), 12 minutes a pair.
    @Test fun oneEstimateForASpeedTest() {
        assertEquals(5L, SpeedMath.pairMinutes(1))
        assertEquals(11L, SpeedMath.pairMinutes(3))
        assertEquals(17L, SpeedMath.pairMinutes(5))
    }

    // 318 wide: parts of 397 rows. 804 rows left a strip of 10 as a read of its own; it joins the part before.
    @Test fun aLastStripJoinsThePartBefore() {
        assertEquals(listOf(397, 804), ocrCuts(318, 804))
        assertEquals(listOf(397, 794, 1023), ocrCuts(318, 1023)) // 229 rows left: a part of its own, as on 21 Dec
    }

    @Test fun notMeasuredIsOneDash() {
        assertEquals("—", SpeedMath.f(Double.NaN))
        assertEquals("23.4", SpeedMath.f(23.44))
    }

    // Translate → Photo: reading models first, then the chat models that see images under a heading.
    @Test fun readingModelsComeFirstThenChatModelsUnderAHeading() {
        val ocr = listOf("" to "Automatic", "PaddlePaddle/PP-OCRv6-Medium" to "● PP-OCRv6-Medium", "baidu/Unlimited-Ocr" to "○ Unlimited-Ocr")
        val chat = listOf("RadixArk/DaisyRose-27B-Turbo" to "● DaisyRose-27B-Turbo")
        val menu = readerMenu(ocr, chat)
        assertEquals(listOf("", "PaddlePaddle/PP-OCRv6-Medium", "baidu/Unlimited-Ocr", MENU_HEADING, "RadixArk/DaisyRose-27B-Turbo"), menu.map { it.first })
        assertEquals("Chat models that see images", menu[3].second)
        assertEquals(ocr, readerMenu(ocr, emptyList())) // no heading over nothing
    }
}
