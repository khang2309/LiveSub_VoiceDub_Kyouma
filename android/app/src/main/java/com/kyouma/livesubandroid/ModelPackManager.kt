package com.kyouma.livesubandroid

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.github.junrar.Archive
import android.os.StatFs
import java.io.File
import java.io.FileOutputStream

/**
 * Copies a user-selected, already-extracted VieNeu/MOSS model directory into private app storage.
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

    /**
     * Imports the four user-provided RAR5 packages directly from Android's document picker.
     * Extraction is streamed to disk; model archives are never loaded into RAM.
     */
    fun importRarArchives(
        context: Context,
        archiveUris: List<Uri>,
        onProgress: (String) -> Unit = {}
    ): ImportResult {
        if (archiveUris.isEmpty()) return ImportResult(false, 0, emptyList(), "Chưa chọn file RAR.")
        val parent = context.filesDir
        val availableBytes = StatFs(parent.absolutePath).availableBytes
        if (availableBytes < 900_000_000L) {
            return ImportResult(false, 0, emptyList(), "Cần ít nhất 900 MB trống để giải nén an toàn bộ model.")
        }
        val staging = File(parent, "models-importing")
        deleteRecursively(staging)
        if (!staging.mkdirs() && !staging.isDirectory) {
            return ImportResult(false, 0, emptyList(), "Không tạo được thư mục tạm.")
        }

        var copied = 0
        var totalBytes = 0L
        val tempArchives = mutableListOf<File>()
        try {
            archiveUris.forEachIndexed { index, uri ->
                val archiveFile = File(context.cacheDir, "kyouma-model-$index.rar")
                tempArchives += archiveFile
                context.contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Không đọc được file RAR đã chọn." }
                    FileOutputStream(archiveFile).use { output -> input.copyTo(output, 1024 * 1024) }
                }
                onProgress("Đang giải nén gói ${index + 1}/${archiveUris.size}...")
                Archive(archiveFile).use { archive ->
                    for (header in archive.fileHeaders) {
                        val rawName = header.fileName.replace('\\', '/')
                        if (rawName.isBlank() || rawName.startsWith('/') ||
                            rawName.split('/').any { it == ".." } ||
                            rawName.startsWith("__MACOSX/") || rawName.endsWith(".DS_Store") ||
                            rawName.endsWith("vieneu_v3_heads.npz")
                        ) continue

                        val output = File(staging, rawName).canonicalFile
                        val rootPath = staging.canonicalPath + File.separator
                        require(output.path == staging.canonicalPath || output.path.startsWith(rootPath)) {
                            "Đường dẫn không an toàn trong RAR: $rawName"
                        }
                        if (header.isDirectory) {
                            if (!output.exists() && !output.mkdirs()) error("Không tạo được thư mục $rawName")
                            continue
                        }

                        val expected = header.fullUnpackSize
                        require(expected in 1L..700_000_000L) { "Kích thước file không hợp lệ: $rawName ($expected)" }
                        totalBytes += expected
                        require(totalBytes <= 1_500_000_000L) { "Tổng model vượt giới hạn 1,5 GB." }
                        if (!output.parentFile!!.exists() && !output.parentFile!!.mkdirs()) {
                            error("Không tạo được thư mục chứa $rawName")
                        }

                        val temporary = File(output.parentFile, output.name + ".part")
                        try {
                            FileOutputStream(temporary).use { stream -> archive.extractFile(header, stream) }
                            require(temporary.length() == expected) { "File giải nén thiếu dữ liệu: $rawName" }
                            if (output.exists() && !output.delete()) error("Không thay thế được $rawName")
                            if (!temporary.renameTo(output)) error("Không hoàn tất được $rawName")
                            copied++
                            if (copied % 8 == 0) onProgress("Đã giải nén $copied tệp model...")
                        } catch (error: Exception) {
                            temporary.delete()
                            // The NPZ is a redundant combined copy of the seven individual heads.
                            // The Android runtime uses vieneu_heads/*.bin, so it is safe to skip it.
                            if (rawName.endsWith("vieneu_v3_heads.npz")) {
                                onProgress("Bỏ qua gói heads NPZ dư thừa; dùng các file .bin riêng.")
                            } else {
                                throw error
                            }
                        }
                    }
                }
                archiveFile.delete()
            }

            val missing = validate(staging)
            if (missing.isNotEmpty()) {
                deleteRecursively(staging)
                return ImportResult(false, copied, missing, "Gói RAR chưa đủ thành phần bắt buộc; bộ model cũ được giữ nguyên.")
            }

            val destination = File(parent, "models")
            val backup = File(parent, "models-backup")
            deleteRecursively(backup)
            val hadPreviousPack = destination.exists()
            if (hadPreviousPack && !destination.renameTo(backup)) error("Không thể sao lưu bộ model hiện tại")
            try {
                if (!staging.renameTo(destination)) error("Không thể kích hoạt bộ model mới")
                deleteRecursively(backup)
            } catch (error: Exception) {
                deleteRecursively(destination)
                if (hadPreviousPack && backup.exists() && !backup.renameTo(destination)) {
                    throw IllegalStateException("Không khôi phục được bộ model cũ: ${error.message}", error)
                }
                throw error
            }
            return ImportResult(true, copied, emptyList(), "Đã giải nén và kích hoạt bộ model VieNeu + MOSS + OCR.")
        } catch (error: Exception) {
            deleteRecursively(staging)
            return ImportResult(false, copied, emptyList(), "Giải nén RAR thất bại: ${error.message ?: "lỗi không xác định"}")
        } finally {
            tempArchives.forEach { it.delete() }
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
            "moss_codec/moss_audio_tokenizer_decode_step.onnx",
            "moss_codec/moss_audio_tokenizer_decode_shared.data",
            "vieneu_heads/text_emb.bin",
            "vieneu_heads/audio_emb.bin",
            "vieneu_heads/xvec_w.bin",
            "vieneu_heads/xvec_b.bin",
            "vieneu_heads/xvec_ln_w.bin",
            "vieneu_heads/xvec_ln_b.bin",
            "vieneu_heads/xvec_ln_eps.bin"
        )
        return required.filter { !File(root, it).isFile || File(root, it).length() == 0L }
            .map { "models/$it" }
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
