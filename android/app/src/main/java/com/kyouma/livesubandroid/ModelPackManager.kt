package com.kyouma.livesubandroid

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream

/**
 * Copies a user-selected, already-extracted model directory into private app storage.
 *
 * Expected layout:
 *   models/vieneu/
 *   models/vieneu_heads/
 *   models/moss_codec/
 *   models/ocr/
 *
 * The original archives are not unpacked here. SAF exposes extracted files and
 * directories only; importing a 600+ MiB model pack is intentionally done off the UI thread.
 */
object ModelPackManager {
    data class ImportResult(
        val success: Boolean,
        val copiedFiles: Int,
        val missing: List<String>,
        val message: String
    )

    fun importExtractedTree(
        context: Context,
        treeUri: Uri,
        onProgress: (String) -> Unit = {}
    ): ImportResult {
        val tree = DocumentFile.fromTreeUri(context, treeUri)
            ?: return ImportResult(false, 0, emptyList(), "Không đọc được thư mục đã chọn.")

        val source = tree.findFile("models")?.takeIf { it.isDirectory } ?: tree
        val parent = context.filesDir
        val staging = File(parent, "models-importing")
        val destination = File(parent, "models")

        deleteRecursively(staging)
        if (!staging.mkdirs() && !staging.isDirectory) {
            return ImportResult(false, 0, emptyList(), "Không tạo được thư mục model trong bộ nhớ ứng dụng.")
        }

        var copied = 0
        try {
            copyDirectory(context, source, staging) { name ->
                copied++
                if (copied % 20 == 0) onProgress("Đã sao chép $copied tệp: $name")
            }

            val missing = validate(staging)
            if (missing.isNotEmpty()) {
                deleteRecursively(staging)
                return ImportResult(
                    false, copied, missing,
                    "Thư mục đã chọn chưa đủ model bắt buộc. Không thay thế bộ model hiện tại."
                )
            }

            // Replace the active pack transactionally: never delete the working models
            // until the fully validated staging directory has taken its place.
            val backup = File(parent, "models-backup")
            deleteRecursively(backup)
            val hadPreviousPack = destination.exists()
            if (hadPreviousPack && !destination.renameTo(backup)) {
                error("Không thể bảo vệ bộ model hiện tại trước khi thay thế")
            }
            try {
                if (!staging.renameTo(destination)) {
                    // Copy to a second temporary directory, then rename into place.
                    val replacement = File(parent, "models-replacement")
                    deleteRecursively(replacement)
                    copyLocalDirectory(staging, replacement)
                    if (!replacement.renameTo(destination)) {
                        deleteRecursively(replacement)
                        error("Không thể đưa bộ model mới vào vị trí sử dụng")
                    }
                    deleteRecursively(staging)
                }
                deleteRecursively(backup)
            } catch (error: Exception) {
                deleteRecursively(destination)
                if (hadPreviousPack && backup.exists() && !backup.renameTo(destination)) {
                    throw IllegalStateException(
                        "Nhập model thất bại và không tự khôi phục được bộ model cũ: ${error.message}",
                        error
                    )
                }
                throw error
            }
            return ImportResult(true, copied, emptyList(), "Đã nhập bộ model vào bộ nhớ riêng của ứng dụng.")
        } catch (error: Exception) {
            deleteRecursively(staging)
            return ImportResult(false, copied, emptyList(), "Nhập model thất bại: ${error.message ?: "lỗi không xác định"}")
        }
    }

    fun validateInstalled(context: Context): List<String> = validate(File(context.filesDir, "models"))

    private fun validate(root: File): List<String> {
        val required = listOf(
            "vieneu/vieneu_prefill.onnx",
            "vieneu/vieneu_decode_step.onnx",
            "vieneu/vieneu_acoustic_cached.onnx",
            "vieneu/tokenizer.json",
            "vieneu/sea_g2p.bin",
            "vieneu/vieneu_backbone_shared.data",
            "moss_codec/moss_audio_tokenizer_decode_full.onnx",
            "moss_codec/moss_audio_tokenizer_decode_shared.data",
            "ocr/ch_PP-OCRv4_det_infer.onnx",
            "ocr/vietocr_viesvtr_v7.onnx",
            "ocr/vietocr_keys.txt"
        )
        val missing = required.filter { !File(root, it).isFile || File(root, it).length() == 0L }
            .map { "models/$it" }
        if (File(root, "vieneu_heads").listFiles()?.none { it.isFile && it.length() > 0L } != false) {
            return missing + "models/vieneu_heads/* (không tìm thấy trọng số heads)"
        }
        return missing
    }

    private fun copyDirectory(
        context: Context,
        source: DocumentFile,
        target: File,
        onFileCopied: (String) -> Unit
    ) {
        if (!target.exists() && !target.mkdirs()) error("Không tạo được ${target.name}")
        for (child in source.listFiles()) {
            val name = child.name ?: continue
            if (name == "__MACOSX" || name == ".DS_Store" || name.endsWith(".rar", true)) continue
            val output = File(target, name)
            if (child.isDirectory) {
                copyDirectory(context, child, output, onFileCopied)
            } else if (child.isFile) {
                val temp = File(target, "$name.part")
                context.contentResolver.openInputStream(child.uri).use { input ->
                    requireNotNull(input) { "Không mở được $name" }
                    FileOutputStream(temp).use { outputStream -> input.copyTo(outputStream, 1024 * 1024) }
                }
                if (output.exists() && !output.delete()) error("Không ghi đè được $name")
                if (!temp.renameTo(output)) error("Không hoàn tất được $name")
                onFileCopied(name)
            }
        }
    }

    private fun copyLocalDirectory(source: File, target: File) {
        if (!target.exists() && !target.mkdirs()) error("Không tạo được thư mục model")
        source.listFiles()?.forEach { file ->
            val out = File(target, file.name)
            if (file.isDirectory) copyLocalDirectory(file, out)
            else file.inputStream().use { input -> FileOutputStream(out).use { output -> input.copyTo(output) } }
        }
    }

    private fun deleteRecursively(file: File) {
        if (file.isDirectory) file.listFiles()?.forEach(::deleteRecursively)
        if (file.exists()) file.delete()
    }
}
