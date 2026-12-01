package com.kyouma.livesubandroid

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * Installs bundled Vietnamese OCR and Rust lexicon assets into app-private storage.
 * Model files are copied once using temporary files to avoid partial installations.
 */
object ModelAssetInstaller {
    private val ocrAssets = listOf(
        "vietocr_viesvtr_v7.onnx",
        "vietocr_keys.txt"
    )

    @Synchronized
    fun installBundledOcr(context: Context): Result<Int> = runCatching {
        val root = File(context.filesDir, "models")
        val copied = copyAssets(context, "ocr", File(root, "ocr"), ocrAssets)
        copied + copyAssets(
            context,
            "data",
            File(root, "data"),
            listOf("vietnamese_lexicon.json")
        )
    }

    private fun copyAssets(
        context: Context,
        assetDirectory: String,
        target: File,
        names: List<String>
    ): Int {
        if (!target.exists() && !target.mkdirs()) error("Không tạo được ${target.absolutePath}")
        var copied = 0
        for (name in names) {
            val output = File(target, name)
            if (output.isFile && output.length() > 0L) continue
            val temporary = File(target, "$name.part")
            context.assets.open("$assetDirectory/$name").use { input ->
                FileOutputStream(temporary).use { out -> input.copyTo(out, 1024 * 1024) }
            }
            if (output.exists() && !output.delete()) error("Không thay thế được $name")
            if (!temporary.renameTo(output)) error("Không hoàn tất cài đặt $name")
            copied++
        }
        return copied
    }
}
