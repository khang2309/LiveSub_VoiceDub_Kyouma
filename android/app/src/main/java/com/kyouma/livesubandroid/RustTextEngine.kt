package com.kyouma.livesubandroid

import android.content.Context
import java.io.File

/**
 * JNI bridge to the original Rust Vietnamese OCR post-processor.
 * The model lexicon is loaded once from app-private storage, not per OCR frame.
 */
object RustTextEngine {
    @Volatile
    private var ready = false
    private var loadAttempted = false

    private external fun nativeInit(lexiconJson: String): Boolean
    private external fun nativeRestoreText(text: String): String

    @Synchronized
    fun initialize(context: Context): Boolean {
        if (ready) return true
        if (loadAttempted) return false
        loadAttempted = true
        try {
            System.loadLibrary("kyouma_native")
            val root = File(context.filesDir, "models")
            val candidates = listOf(
                File(root, "data/vietnamese_lexicon.json"),
                File(root, "vietnamese_lexicon.json")
            )
            val lexicon = candidates.firstOrNull { it.isFile }?.readText(Charsets.UTF_8) ?: ""
            ready = nativeInit(lexicon)
        } catch (_: Throwable) {
            ready = false
        }
        return ready
    }

    fun restore(text: String): String {
        if (!ready || text.isBlank()) return text
        return try {
            nativeRestoreText(text)
        } catch (_: Throwable) {
            text
        }
    }
}
