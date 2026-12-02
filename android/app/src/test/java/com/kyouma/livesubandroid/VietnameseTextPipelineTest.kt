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
    fun splitForSpeechPreservesEveryWordWithoutExceedingChunkLimit() {
        val source = "Xin chào mọi người hôm nay chúng ta bắt đầu bài học mới"
        val chunks = VietnameseTextPipeline.splitForSpeech(source, maxChars = 14)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 14 })
        assertEquals(source, chunks.joinToString(" "))
    }

    @Test
    fun splitForSpeechHandlesLongUnbrokenTokensAndEmptyInput() {
        val token = "a".repeat(31)
        val chunks = VietnameseTextPipeline.splitForSpeech(token, maxChars = 10)
        assertEquals(token, chunks.joinToString(""))
        assertTrue(chunks.all { it.length <= 10 })
        assertTrue(VietnameseTextPipeline.splitForSpeech("   ").isEmpty())
    }

    @Test
    fun spokenTextFilterRejectsDuplicatesAndAllowsNewText() {
        val filter = SpokenTextFilter()
        assertTrue(filter.shouldSpeak("Xin chào mọi người"))
        assertFalse(filter.shouldSpeak("  XIN CHÀO   MỌI NGƯỜI "))
        assertTrue(filter.shouldSpeak("Chúng ta bắt đầu nhé"))
    }

    @Test
    fun spokenTextFilterCanRetryAfterSpeechFailure() {
        val filter = SpokenTextFilter()
        assertTrue(filter.shouldSpeak("Xin chào"))
        filter.forget("  XIN   CHÀO ")
        assertTrue(filter.shouldSpeak("Xin chào"))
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
