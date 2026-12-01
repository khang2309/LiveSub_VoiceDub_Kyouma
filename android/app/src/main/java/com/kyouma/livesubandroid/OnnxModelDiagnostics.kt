package com.kyouma.livesubandroid

import android.content.Context
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File

/**
 * Opens each imported ONNX graph once to verify that the Android ORT runtime can
 * parse it and resolve its external tensor data. This is a compatibility check,
 * not an inference implementation.
 */
object OnnxModelDiagnostics {
    data class ModelCheck(
        val relativePath: String,
        val success: Boolean,
        val inputs: List<String> = emptyList(),
        val outputs: List<String> = emptyList(),
        val error: String? = null
    )

    fun inspect(context: Context): List<ModelCheck> {
        val root = File(context.filesDir, "models")
        val candidates = listOf(
            "ocr/ch_PP-OCRv4_det_infer.onnx",
            "ocr/vietocr_viesvtr_v7.onnx",
            "vieneu/vieneu_prefill.onnx",
            "vieneu/vieneu_decode_step.onnx",
            "vieneu/vieneu_acoustic_cached.onnx",
            "moss_codec/moss_audio_tokenizer_decode_full.onnx"
        )
        val env = OrtEnvironment.getEnvironment()
        return candidates.map { relative ->
            val file = File(root, relative)
            if (!file.isFile || file.length() == 0L) {
                ModelCheck(relative, false, error = "Không tìm thấy file hoặc file rỗng")
            } else {
                var session: OrtSession? = null
                var options: OrtSession.SessionOptions? = null
                try {
                    // Default CPU EP is intentional for this smoke test. Device-specific
                    // NNAPI/QNN execution providers are a separate optimization stage.
                    options = OrtSession.SessionOptions()
                    session = env.createSession(file.absolutePath, options)
                    ModelCheck(
                        relativePath = relative,
                        success = true,
                        inputs = session.inputInfo.keys.toList(),
                        outputs = session.outputInfo.keys.toList()
                    )
                } catch (error: Exception) {
                    ModelCheck(relative, false, error = error.message ?: error.javaClass.simpleName)
                } finally {
                    try { session?.close() } catch (_: Exception) { }
                    try { options?.close() } catch (_: Exception) { }
                }
            }
        }
    }
}
