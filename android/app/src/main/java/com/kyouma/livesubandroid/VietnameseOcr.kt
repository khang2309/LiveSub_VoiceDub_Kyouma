package com.kyouma.livesubandroid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Uses ML Kit only to find text-line boxes. When the imported project model is
 * available, actual character recognition is performed by VietOCR SVTR on ONNX Runtime.
 * ML Kit text recognition is retained as a safe fallback until a valid model pack is imported.
 */
class VietnameseOcr(
    context: Context,
    private val onText: (String) -> Unit,
    private val onError: (Exception) -> Unit,
    private val onModeChanged: (String) -> Unit = {}
) : AutoCloseable {
    private val detector = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val inferenceExecutor = Executors.newSingleThreadExecutor()
    private val vietOcr: VietOcrRecognizer? = runCatching {
        val root = File(context.filesDir, "models/ocr")
        val model = File(root, "vietocr_viesvtr_v7.onnx")
        val dictionary = File(root, "vietocr_keys.txt")
        if (model.isFile && dictionary.isFile) VietOcrRecognizer(model, dictionary) else null
    }.onFailure { failure -> onError(failure as? Exception ?: RuntimeException(failure)) }.getOrNull()
    private val fallbackReported = AtomicBoolean(false)

    init {
        onModeChanged(
            if (vietOcr != null) "VietOCR SVTR ONNX đang hoạt động"
            else "CẢNH BÁO: đang dùng ML Kit dự phòng; VietOCR chưa được nạp"
        )
    }

    private fun reportFallback(reason: String) {
        if (fallbackReported.compareAndSet(false, true)) {
            onModeChanged("CẢNH BÁO: VietOCR gặp lỗi ($reason); đang dùng ML Kit dự phòng")
        }
    }

    fun recognize(croppedRegion: Bitmap, onComplete: () -> Unit = {}) {
        val completed = AtomicBoolean(false)
        fun completeOnce() {
            if (completed.compareAndSet(false, true)) onComplete()
        }

        try {
            val image = InputImage.fromBitmap(croppedRegion, 0)
            detector.process(image)
                .addOnSuccessListener { result ->
                    val recognizer = vietOcr
                    if (recognizer == null) {
                        reportFallback("không tìm thấy model hoặc từ điển")
                        try {
                            emit(result.text)
                        } finally {
                            completeOnce()
                        }
                    } else {
                        try {
                            inferenceExecutor.execute {
                                try {
                                    val lines = result.textBlocks.flatMap { it.lines }
                                        .sortedWith(compareBy<Text.Line> { it.boundingBox?.top ?: 0 }
                                            .thenBy { it.boundingBox?.left ?: 0 })
                                    val recognized = lines.mapNotNull { line ->
                                        val box = line.boundingBox ?: return@mapNotNull line.text
                                        val safe = clampBox(box, croppedRegion.width, croppedRegion.height)
                                            ?: return@mapNotNull line.text
                                        val lineBitmap = Bitmap.createBitmap(
                                            croppedRegion, safe.left, safe.top, safe.width(), safe.height()
                                        )
                                        try {
                                            recognizer.recognizeLine(lineBitmap).text
                                                .takeIf { it.isNotBlank() } ?: line.text
                                        } catch (error: Exception) {
                                            reportFallback(error.message ?: "lỗi nhận dạng dòng")
                                            line.text
                                        } finally {
                                            lineBitmap.recycle()
                                        }
                                    }
                                    emit(recognized.joinToString("\\n"))
                                } catch (error: Exception) {
                                    onError(error)
                                    reportFallback(error.message ?: "lỗi xử lý VietOCR")
                                    emit(result.text)
                                } finally {
                                    completeOnce()
                                }
                            }
                        } catch (error: Exception) {
                            // The recognizer may have been closed while ML Kit was still
                            // completing. Fall back to its already-produced text and always
                            // release the capture frame through onComplete.
                            reportFallback(error.message ?: "hàng đợi VietOCR đã đóng")
                            try {
                                emit(result.text)
                            } finally {
                                completeOnce()
                            }
                        }
                    }
                }
                .addOnFailureListener { error ->
                    try {
                        onError(error)
                    } finally {
                        completeOnce()
                    }
                }
        } catch (error: Exception) {
            onError(error)
            completeOnce()
        }
    }

    private fun emit(text: String) {
        val cleaned = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        if (cleaned.isNotBlank()) onText(cleaned)
    }

    private fun clampBox(box: Rect, width: Int, height: Int): Rect? {
        val left = box.left.coerceIn(0, width - 1)
        val top = box.top.coerceIn(0, height - 1)
        val right = box.right.coerceIn(left + 1, width)
        val bottom = box.bottom.coerceIn(top + 1, height)
        return if (right > left && bottom > top) Rect(left, top, right, bottom) else null
    }

    override fun close() {
        detector.close()
        inferenceExecutor.shutdown()
        vietOcr?.close()
    }
}

/** Prevents consecutive scans from repeatedly speaking identical text. */
class SpokenTextFilter(private val maxEntries: Int = 80) {
    private val recent = LinkedHashSet<String>()

    @Synchronized
    fun shouldSpeak(text: String): Boolean {
        val normalized = text.lowercase().replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty() || normalized in recent) return false
        recent.add(normalized)
        while (recent.size > maxEntries) recent.remove(recent.first())
        return true
    }

    @Synchronized
    fun forget(text: String) {
        recent.remove(text.lowercase().replace(Regex("\\s+"), " ").trim())
    }
}
