package com.kyouma.livesubandroid

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * On-device Latin-script OCR. Vietnamese diacritics are handled by the Latin recognizer.
 * The caller supplies an already-cropped bitmap for region-only recognition.
 */
class VietnameseOcr(
    private val onText: (String) -> Unit,
    private val onError: (Exception) -> Unit
) : AutoCloseable {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    fun recognize(croppedRegion: Bitmap, onComplete: () -> Unit = {}) {
        val image = InputImage.fromBitmap(croppedRegion, 0)
        try {
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    try {
                        val text = result.text
                            .lines()
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .joinToString("\n")
                        if (text.isNotBlank()) onText(text)
                    } finally {
                        onComplete()
                    }
                }
                .addOnFailureListener { error ->
                    try { onError(error) } finally { onComplete() }
                }
        } catch (error: Exception) {
            onError(error)
            onComplete()
        }
    }

    override fun close() {
        recognizer.close()
    }
}

/** Prevents consecutive scans from repeatedly speaking identical text. */
class SpokenTextFilter(private val maxEntries: Int = 80) {
    private val recent = LinkedHashSet<String>()

    @Synchronized
    fun shouldSpeak(text: String): Boolean {
        val normalized = text
            .lowercase()
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isEmpty() || normalized in recent) return false
        recent.add(normalized)
        while (recent.size > maxEntries) {
            recent.remove(recent.first())
        }
        return true
    }
}
