package com.kyouma.livesubandroid

/**
 * Android port of the main-branch OCR/TTS text gate.
 * Keeps the fast on-device path deterministic and prevents UI noise/watermarks
 * from entering the speech queue. The full lexicon restoration engine is a
 * separate native-port task; this stage deliberately does not guess diacritics.
 */
object VietnameseTextPipeline {
    private val nonSpeechCue = Regex(
        """(?i)\s*[\[(]\s*(?:âm\s*nhạc|nhạc(?:\s*nền)?|music|applause|tiếng\s*vỗ\s*tay|vỗ\s*tay|cheering|reo\s*hò|laughter|tiếng\s*cười|cười|sound\s*track|soundtrack|ost|bgm|instrumental)\s*[\])]\s*"""
    )
    private val timecode = Regex(
        """^(?:[.:]?\s*\d{1,2}(?::\d{2})?(?:\s*[/|\\]\s*\d{1,2}[:.]\d{1,2})?\s*|\b\d+\s*[yYoO]\b|[yYoO]\s*,\s*[ôÔoO]|Mu\s*\d+\.?|\d+\s*Y|\d+)$"""
    )
    private val trailingOsd = Regex(
        """(?i)(?:\b\d{1,2}[:.]\d{2}(?::\d{2})?(?:\s*[/|\\]\s*\d{1,2}[:.]\d{1,2})?\b|\s+(?:\d+_?\s*[E]|[#*]\s*[E]|[/|\\]\s*)$|\s+\.\s+[A-Z]$)"""
    )
    private val vowelSet = "aáàảãạăắằẳẵặâấầẩẫậeéèẻẽẹêếềểễệiíìỉĩịoóòỏõọôốồổỗộơớờởỡợuúùủụưứừửữựyýỳỷỹỵ"

    fun sanitizeForSpeech(input: String): String {
        var text = RustTextEngine.restore(input).replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty() || text.any { it in "♪♫♬♩🎵🎶" }) return ""
        text = nonSpeechCue.replace(text, " ")
            .replace(Regex("[~～]+"), " ")
            .replace(Regex("\\s+([.,!?;:])"), "$1")
            .replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty() || isPromotionalCta(text)) return ""
        text = trailingOsd.replace(text, "").replace("[UNK]", " ")
            .replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty() || timecode.matches(text)) return ""
        val letters = text.filter { it.isLetter() }
        if (letters.length == 1 && letters.none { it.lowercaseChar() in vowelSet }) return ""
        return text
    }


    /** Split long OCR blocks without silently truncating text at the speech boundary. */
    fun splitForSpeech(input: String, maxChars: Int = 600): List<String> {
        require(maxChars > 0) { "maxChars must be positive" }
        val normalized = input.replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty()) return emptyList()

        val chunks = ArrayList<String>()
        val current = StringBuilder()
        for (word in normalized.split(' ')) {
            if (word.length > maxChars) {
                if (current.isNotEmpty()) {
                    chunks += current.toString()
                    current.setLength(0)
                }
                var offset = 0
                while (offset < word.length) {
                    var end = minOf(offset + maxChars, word.length)
                    if (end < word.length && end > offset &&
                        Character.isHighSurrogate(word[end - 1]) &&
                        Character.isLowSurrogate(word[end])
                    ) end--
                    if (end == offset) end = minOf(offset + maxChars, word.length)
                    chunks += word.substring(offset, end)
                    offset = end
                }
                continue
            }

            val required = word.length + if (current.isEmpty()) 0 else 1
            if (current.length + required > maxChars) {
                chunks += current.toString()
                current.setLength(0)
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(word)
        }
        if (current.isNotEmpty()) chunks += current.toString()
        return chunks
    }

    private fun isPromotionalCta(text: String): Boolean {
        val normalized = text.lowercase().replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        val channelContext = listOf("kênh", "channel", "video", "chuông", "bell")
            .any(normalized::contains)
        return normalized.contains("subscribe") ||
            (channelContext && listOf("đăng ký", "theo dõi", "nhấn chuông", "bấm chuông", "ủng hộ").any(normalized::contains)) ||
            (normalized.contains("không bỏ lỡ") && normalized.contains("video")) ||
            normalized.contains("like and subscribe") ||
            normalized.contains("like share subscribe") ||
            normalized.contains("thanks for watching") ||
            normalized.contains("thank you for watching")
    }
}
