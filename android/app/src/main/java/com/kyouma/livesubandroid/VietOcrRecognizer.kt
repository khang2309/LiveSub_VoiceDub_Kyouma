package com.kyouma.livesubandroid

import android.graphics.Bitmap
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Offline VietOCR SVTR line recognizer.
 *
 * Text-line boxes are supplied by the screen text detector; this class performs
 * recognition with the project's Vietnamese ONNX model and CTC decoding.
 */
class VietOcrRecognizer(
    modelFile: File,
    dictionaryFile: File
) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val sessionOptions: OrtSession.SessionOptions
    private val session: OrtSession
    /** NNAPI is attempted first; unsupported operators/devices retain a safe CPU path. */
    val executionProvider: String

    private fun createSessionOptions() = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(max(2, Runtime.getRuntime().availableProcessors() / 2))
        setInterOpNumThreads(1)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }

    init {
        val nnapiOptions = createSessionOptions()
        var nnapiSession: OrtSession? = null
        var nnapiFailure: Exception? = null
        try {
            nnapiOptions.addNnapi()
            nnapiSession = env.createSession(modelFile.absolutePath, nnapiOptions)
        } catch (error: Exception) {
            nnapiFailure = error
            runCatching { nnapiOptions.close() }
        }

        if (nnapiSession != null) {
            session = nnapiSession
            sessionOptions = nnapiOptions
            executionProvider = "NNAPI ưu tiên; ONNX Runtime tự phân node không hỗ trợ về CPU"
            android.util.Log.i("KyoumaOCR", "VietOCR session created with NNAPI: $modelFile")
        } else {
            val cpuOptions = createSessionOptions()
            try {
                session = env.createSession(modelFile.absolutePath, cpuOptions)
                sessionOptions = cpuOptions
                executionProvider = "CPU (NNAPI không khả dụng)"
                android.util.Log.w(
                    "KyoumaOCR",
                    "NNAPI unavailable; using CPU for VietOCR: ${nnapiFailure?.message}"
                )
            } catch (cpuError: Exception) {
                cpuOptions.close()
                throw cpuError
            }
        }
    }

    private val inputName = session.inputInfo.keys.first()
    private val inputInfo = session.inputInfo[inputName]?.info as? TensorInfo
        ?: error("VietOCR input is not a tensor")
    private val outputName = session.outputInfo.keys.first()
    private val alphabet = dictionaryFile.readLines(Charsets.UTF_8)
        .map { it.trimEnd('\r') }
        .filter { it.isNotEmpty() }

    private val inputHeight: Int = inputInfo.shape.getOrNull(2)?.takeIf { it > 0 }?.toInt() ?: 64
    private val inputWidth: Int = inputInfo.shape.getOrNull(3)?.takeIf { it > 0 }?.toInt() ?: 320

    data class Recognition(val text: String, val confidence: Float)

    init {
        require(inputInfo.shape.size == 4 && inputInfo.shape[1] == 3L) {
            "Unsupported VietOCR input tensor: ${inputInfo.shape.contentToString()}"
        }
        require(alphabet.isNotEmpty()) { "VietOCR dictionary is empty" }
    }

    @Synchronized
    fun recognizeLine(bitmap: Bitmap): Recognition {
        val resized = resizeAndPad(bitmap, inputWidth, inputHeight)
        val pixels = FloatArray(3 * inputHeight * inputWidth)
        var p = 0
        for (y in 0 until inputHeight) {
            for (x in 0 until inputWidth) {
                val color = resized.getPixel(x, y)
                pixels[p++] = (((color shr 16) and 0xff) / 127.5f) - 1f
                pixels[p++] = (((color shr 8) and 0xff) / 127.5f) - 1f
                pixels[p++] = ((color and 0xff) / 127.5f) - 1f
            }
        }
        resized.recycle()

        // Convert interleaved RGB to NCHW, the layout used by the exported SVTR graph.
        val nchw = FloatArray(pixels.size)
        val plane = inputHeight * inputWidth
        for (i in 0 until plane) {
            nchw[i] = pixels[i * 3]
            nchw[plane + i] = pixels[i * 3 + 1]
            nchw[2 * plane + i] = pixels[i * 3 + 2]
        }
        val shape = longArrayOf(1, 3, inputHeight.toLong(), inputWidth.toLong())
        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(nchw), shape)
        try {
            session.run(mapOf(inputName to tensor)).use { result ->
                val raw = result.get(outputName).orElseThrow().value
                val timeSteps: Array<FloatArray> = when (raw) {
                    is Array<*> -> {
                        val first = raw.firstOrNull()
                        when (first) {
                            is Array<*> -> first.map { it as FloatArray }.toTypedArray()
                            is FloatArray -> raw.map { it as FloatArray }.toTypedArray()
                            else -> error("Unsupported VietOCR output tensor")
                        }
                    }
                    else -> error("Unsupported VietOCR output: ${raw.javaClass.name}")
                }
                return decodeCtc(timeSteps)
            }
        } finally {
            tensor.close()
        }
    }

    private fun decodeCtc(steps: Array<FloatArray>): Recognition {
        val text = StringBuilder()
        var previous = -1
        var confidenceSum = 0f
        var confidenceCount = 0
        for (row in steps) {
            if (row.isEmpty()) continue
            var bestIndex = 0
            var best = row[0]
            for (i in 1 until row.size) {
                if (row[i] > best) {
                    best = row[i]
                    bestIndex = i
                }
            }
            // CTC blank is index 0; dictionary character 0 maps to output index 1.
            if (bestIndex != 0 && bestIndex != previous) {
                val charIndex = bestIndex - 1
                if (charIndex in alphabet.indices) text.append(alphabet[charIndex])
                confidenceSum += best
                confidenceCount++
            }
            previous = bestIndex
        }
        return Recognition(text.toString().trim(), if (confidenceCount == 0) 0f else confidenceSum / confidenceCount)
    }

    private fun resizeAndPad(source: Bitmap, width: Int, height: Int): Bitmap {
        val scale = min(height.toFloat() / source.height, width.toFloat() / source.width)
        val scaledWidth = max(1, (source.width * scale).toInt()).coerceAtMost(width)
        val scaledHeight = max(1, (source.height * scale).toInt()).coerceAtMost(height)
        val scaled = Bitmap.createScaledBitmap(source, scaledWidth, scaledHeight, true)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        // PaddleOCR RecResizeImg normalizes RGB to [-1, 1] and pads the remaining
        // tensor area with zero. Pixel 128 is approximately zero after normalization.
        output.eraseColor(android.graphics.Color.rgb(128, 128, 128))
        val canvas = android.graphics.Canvas(output)
        canvas.drawBitmap(scaled, 0f, 0f, null)
        if (scaled !== source) scaled.recycle()
        return output
    }

    override fun close() {
        try { session.close() } finally { sessionOptions.close() }
    }
}
