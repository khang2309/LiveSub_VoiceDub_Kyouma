package com.kyouma.livesubandroid

import android.content.Context
import java.io.File

/**
 * JNI bridge to the original Rust OCR post-processor and VieNeu-TTS engine.
 * Heavy TTS models are initialized only after the user imports a complete model pack.
 */
object RustTextEngine {
    @Volatile private var libraryLoaded = false
    @Volatile private var ready = false
    @Volatile private var ttsReady = false
    private var loadAttempted = false
    private val ttsInitLock = Any()

    private external fun nativeInit(lexiconJson: String): Boolean
    private external fun nativeRestoreText(text: String): String
    private external fun nativeTtsInit(modelsRoot: String, runtimeLibraryPath: String): String
    private external fun nativeTtsListVoices(): Array<String>?
    private external fun nativeTtsSpeak(text: String, voice: String, callback: PcmChunkCallback): String

    interface PcmChunkCallback {
        fun onPcmChunk(samples: ShortArray)
    }

    @Synchronized
    private fun ensureLibraryLoaded(): Boolean {
        if (libraryLoaded) return true
        return try {
            System.loadLibrary("kyouma_native")
            libraryLoaded = true
            true
        } catch (_: Throwable) {
            false
        }
    }

    @Synchronized
    fun initialize(context: Context): Boolean {
        if (ready) return true
        if (loadAttempted) return false
        loadAttempted = true
        if (!ensureLibraryLoaded()) return false
        return try {
            val root = File(context.filesDir, "models")
            val candidates = listOf(
                File(root, "data/vietnamese_lexicon.json"),
                File(root, "vietnamese_lexicon.json")
            )
            val lexicon = candidates.firstOrNull { it.isFile }?.readText(Charsets.UTF_8) ?: ""
            ready = nativeInit(lexicon)
            ready
        } catch (_: Throwable) {
            ready = false
            false
        }
    }

    fun restore(text: String): String {
        if (!ready || text.isBlank()) return text
        return try { nativeRestoreText(text) } catch (_: Throwable) { text }
    }

    fun initializeTts(context: Context): String = synchronized(ttsInitLock) {
        if (ttsReady) return@synchronized ""
        val missing = ModelPackManager.validateInstalled(context)
        if (missing.isNotEmpty()) return@synchronized "Thiếu model VieNeu/MOSS: ${missing.joinToString()}"
        if (!ensureLibraryLoaded()) return@synchronized "Không nạp được thư viện Rust ARM64"
        try {
            System.loadLibrary("onnxruntime")
            val runtimeLibrary = File(context.applicationInfo.nativeLibraryDir, "libonnxruntime.so")
            require(runtimeLibrary.isFile) { "Không tìm thấy libonnxruntime.so trong APK" }
            val error = nativeTtsInit(File(context.filesDir, "models").absolutePath, runtimeLibrary.absolutePath)
            ttsReady = error.isEmpty()
            error
        } catch (error: Throwable) {
            ttsReady = false
            error.message ?: error.javaClass.simpleName
        }
    }

    fun isTtsReady(): Boolean = ttsReady

    fun listTtsVoices(): List<String> =
        if (ttsReady) nativeTtsListVoices()?.toList().orEmpty() else emptyList()

    fun speakTts(text: String, voice: String, callback: PcmChunkCallback): String {
        if (!ttsReady) return "VieNeu chưa sẵn sàng"
        return try { nativeTtsSpeak(text, voice, callback) }
        catch (error: Throwable) { error.message ?: error.javaClass.simpleName }
    }
}
