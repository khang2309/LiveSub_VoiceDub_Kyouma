package com.kyouma.livesubandroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnameseTextPipelineTest {
    @Test
    fun removesNonSpeechMusicCuesButKeepsDialogue() {
        assertEquals("Xin chào mọi người", VietnameseTextPipeline.sanitizeForSpeech("[nhạc nền] Xin chào mọi người"))
    }

    @Test
    fun filtersPromotionalCallsToAction() {
        assertEquals("", VietnameseTextPipeline.sanitizeForSpeech("Hãy đăng ký kênh và nhấn chuông"))
        assertEquals("", VietnameseTextPipeline.sanitizeForSpeech("Thanks for watching"))
    }

    @Test
    fun filtersTimecodesAndMusicSymbols() {
        assertEquals("", VietnameseTextPipeline.sanitizeForSpeech("01:23"))
        assertEquals("", VietnameseTextPipeline.sanitizeForSpeech("♪"))
    }

    @Test
    fun normalizesWhitespaceAndPunctuation() {
        assertEquals("Xin chào, bạn!", VietnameseTextPipeline.sanitizeForSpeech("  Xin chào   ,   bạn!  "))
    }

    @Test
    fun keepsOrdinaryVietnameseDialogue() {
        assertEquals(
            "Hôm nay chúng ta sẽ bắt đầu bài học.",
            VietnameseTextPipeline.sanitizeForSpeech("Hôm nay chúng ta sẽ bắt đầu bài học.")
        )
    }

    @Test
    fun spokenTextFilterRejectsDuplicatesAndAllowsNewText() {
        val filter = SpokenTextFilter()
        assertTrue(filter.shouldSpeak("Xin chào mọi người"))
        assertFalse(filter.shouldSpeak("  XIN CHÀO   MỌI NGƯỜI "))
        assertTrue(filter.shouldSpeak("Chúng ta bắt đầu nhé"))
    }

    @Test
    fun spokenTextFilterEvictsOldEntriesAtCapacity() {
        val filter = SpokenTextFilter(maxEntries = 2)
        assertTrue(filter.shouldSpeak("một"))
        assertTrue(filter.shouldSpeak("hai"))
        assertTrue(filter.shouldSpeak("ba"))
        assertTrue(filter.shouldSpeak("một"))
    }
}
