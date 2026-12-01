package com.kyouma.livesubandroid

import android.content.Context
import android.os.StatFs
import java.io.File
import java.io.FileOutputStream

/**
 * Installs the complete offline OCR + VieNeu + MOSS model bundle from APK assets.
 * Large files are streamed to app-private storage; model weights are never loaded
 * into a byte array or copied into RAM as a whole.
 */
object ModelAssetInstaller {
    private val ocrAssets = listOf(
        "ch_PP-OCRv4_det_infer.onnx",
        "vietocr_viesvtr_v7.onnx",
        "vietocr_keys.txt"
    )

    // Kept for the capture service: it verifies/copies only the OCR assets it consumes.
    @Synchronized
    fun installBundledOcr(context: Context): Result<Int> = runCatching {
        val root = File(context.filesDir, "models")
        copyAssets(context, "ocr", File(root, "ocr"), ocrAssets) +
            copyAssets(
                context,
                "data",
                File(root, "data"),
                listOf("vietnamese_lexicon.json")
            )
    }

    @Synchronized
    fun installBundledModels(context: Context): Result<Int> = runCatching {
        val root = File(context.filesDir, "models")
        val backbone = File(root, "vieneu/vieneu_backbone_shared.data")
        if (!backbone.isFile && StatFs(context.filesDir.absolutePath).availableBytes < 650_000_000L) {
            error("Cần ít nhất 650 MB dung lượng trống để cài bộ model offline lần đầu.")
        }

        var copied = 0
        copied += copyAssets(context, "ocr", File(root, "ocr"), ocrAssets)
        copied += copyAssets(
            context,
            "data",
            File(root, "data"),
            listOf("vietnamese_lexicon.json")
        )
        copied += copyAssetTree(context, "models", root)

        val missingTts = ModelPackManager.validateInstalled(context)
        require(missingTts.isEmpty()) {
            "Thiếu model VieNeu/MOSS sau khi cài: ${missingTts.joinToString()}"
        }
        val requiredOcr = listOf(
            "ocr/ch_PP-OCRv4_det_infer.onnx",
            "ocr/vietocr_viesvtr_v7.onnx",
            "ocr/vietocr_keys.txt",
            "data/vietnamese_lexicon.json"
        )
        val missingOcr = requiredOcr.filter { !File(root, it).isFile || File(root, it).length() == 0L }
        require(missingOcr.isEmpty()) {
            "Thiếu model OCR/ từ điển tiếng Việt: ${missingOcr.joinToString()}"
        }
        copied
    }

    private fun copyAssets(
        context: Context,
        assetDirectory: String,
        target: File,
        names: List<String>
    ): Int {
        var copied = 0
        for (name in names) {
            if (copyAssetFile(context, "$assetDirectory/$name", File(target, name))) copied++
        }
        return copied
    }

    private fun copyAssetTree(context: Context, assetPath: String, target: File): Int {
        val children = context.assets.list(assetPath).orEmpty()
        if (children.isNotEmpty()) {
            if (!target.exists() && !target.mkdirs()) {
                error("Không tạo được thư mục model ${target.absolutePath}")
            }
            var copied = 0
            for (child in children) {
                copied += copyAssetTree(context, "$assetPath/$child", File(target, child))
            }
            return copied
        }
        return if (copyAssetFile(context, assetPath, target)) 1 else 0
    }

    private fun copyAssetFile(context: Context, assetPath: String, output: File): Boolean {
        val expectedLength = try {
            context.assets.openFd(assetPath).use { it.length }
        } catch (_: Exception) {
            -1L
        }
        if (output.isFile && output.length() > 0L &&
            (expectedLength < 0L || output.length() == expectedLength)
        ) return false

        val parent = output.parentFile ?: error("Đường dẫn model không hợp lệ: $assetPath")
        if (!parent.exists() && !parent.mkdirs()) {
            error("Không tạo được thư mục ${parent.absolutePath}")
        }
        val temporary = File(parent, output.name + ".part")
        try {
            context.assets.open(assetPath).use { input ->
                FileOutputStream(temporary).use { stream ->
                    input.copyTo(stream, 1024 * 1024)
                }
            }
            if (expectedLength > 0L && temporary.length() != expectedLength) {
                error("Model bị thiếu dữ liệu khi cài: $assetPath")
            }
            if (output.exists() && !output.delete()) error("Không thay thế được ${output.name}")
            if (!temporary.renameTo(output)) error("Không hoàn tất cài đặt ${output.name}")
            return true
        } catch (error: Exception) {
            temporary.delete()
            throw error
        }
    }
}
