package com.kyouma.livesubandroid

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * Installs the OCR runtime assets bundled in the APK into app-private storage.
 * Files are copied once; no model archive import is required for OCR.
 */
object ModelAssetInstaller {
    private val ocrAssets = listOf(
        "vietocr_viesvtr_v7.onnx",
        "vietocr_keys.txt"
    )

    @Synchronized
    fun installBundledOcr(context: Context): Result<Int> = runCatching {
        val target = File(context.filesDir, "models/ocr")
        if (!target.exists() && !target.mkdirs()) error("Không tạo được thư mục OCR")
        var copied = 0
        for (name in ocrAssets) {
            val output = File(target, name)
            if (output.isFile && output.length() > 0L) continue
            val temporary = File(target, "$name.part")
            context.assets.open("ocr/$name").use { input ->
                FileOutputStream(temporary).use { out -> input.copyTo(out, 1024 * 1024) }
            }
            if (output.exists() && !output.delete()) error("Không thay thế được $name")
            if (!temporary.renameTo(output)) error("Không hoàn tất cài đặt $name")
            copied++
        }
        copied
    }
}
