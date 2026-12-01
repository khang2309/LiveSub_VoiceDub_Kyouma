package com.kyouma.livesubandroid

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    companion object {
        private const val REQUEST_OVERLAY = 7101
        private const val REQUEST_CAPTURE = 7102
        private const val REQUEST_MODEL_FOLDER = 7103
        private const val REQUEST_MODEL_ARCHIVES = 7104
    }

    private var tts: TextToSpeech? = null
    private lateinit var status: TextView
    private var ttsReady = false
    private var selectedAppPackage: String? = null
    private var selectedAppLabel: String? = null
    @Volatile private var bundledModelsReady = false
    private var selectedSystemVoice: String? = null
    private var selectedVieNeuVoice: String? = null
    private val modelImportExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedSystemVoice = getSharedPreferences("kyouma", MODE_PRIVATE).getString("tts_voice", null)
        selectedVieNeuVoice = getSharedPreferences("kyouma", MODE_PRIVATE).getString("vieneu_voice", null)
        tts = TextToSpeech(this, this)
        val title = TextView(this).apply { text = "Kyouma LiveSub"; textSize = 25f; gravity = Gravity.CENTER }
        status = TextView(this).apply {
            text = "Đang chuẩn bị bộ model OCR và giọng đọc tiếng Việt offline..."
            textSize = 16f; gravity = Gravity.CENTER; setPadding(24, 24, 24, 24)
        }
        val chooseApp = Button(this).apply {
            text = "Chọn ứng dụng cần quét"
            setOnClickListener { showAppPicker() }
        }
        val start = Button(this).apply {
            text = "Bắt đầu quét ứng dụng đã chọn"
            setOnClickListener { beginPermissionFlow() }
        }
        val stop = Button(this).apply {
            text = "Dừng đọc màn hình"
            setOnClickListener {
                startService(Intent(this@MainActivity, ScreenOcrService::class.java).setAction(ScreenOcrService.ACTION_STOP))
                status.text = "Đã gửi yêu cầu dừng."
            }
        }
        val testVoice = Button(this).apply {
            text = "Kiểm tra giọng đọc tiếng Việt"
            setOnClickListener {
                if (ttsReady) {
                    tts?.speak("Xin chào, đây là giọng đọc thử nghiệm tiếng Việt.", TextToSpeech.QUEUE_FLUSH, null, "kyouma-tts-test")
                    status.text = "Đang phát câu thử bằng giọng tiếng Việt của bộ TTS trên máy."
                } else {
                    status.text = "Thiết bị chưa có giọng tiếng Việt. Hãy cài dữ liệu giọng nói trong cài đặt TTS."
                }
            }
        }
        val chooseVoice = Button(this).apply {
            text = "Chọn giọng đọc có sẵn trên máy"
            setOnClickListener { showVoicePicker() }
        }
        val chooseVieNeuVoice = Button(this).apply {
            text = "Chọn giọng VieNeu tiếng Việt"
            setOnClickListener { showVieNeuVoicePicker() }
        }
        val testVieNeuVoice = Button(this).apply {
            text = "Thử giọng VieNeu đang chọn"
            setOnClickListener {
                if (!bundledModelsReady) {
                    status.text = "Bộ model offline chưa sẵn sàng. Chờ quá trình cài đặt hoàn tất."
                    return@setOnClickListener
                }
                status.text = "Đang tổng hợp và phát thử bằng VieNeu..."
                modelImportExecutor.execute {
                    var player: VieNeuAudioPlayer? = null
                    var message = RustTextEngine.initializeTts(this@MainActivity)
                    if (message.isEmpty()) {
                        try {
                            val sink = VieNeuAudioPlayer()
                            player = sink
                            message = RustTextEngine.speakTts(
                                "Xin chào, đây là giọng đọc tiếng Việt của VieNeu.",
                                selectedVieNeuVoice ?: "",
                                sink
                            )
                            sink.error()?.let { if (message.isEmpty()) message = it }
                        } catch (error: Exception) {
                            message = error.message ?: "Không phát được âm thanh VieNeu"
                        } finally {
                            player?.close()
                        }
                    }
                    mainHandler.post {
                        status.text = if (message.isEmpty()) "VieNeu đã phát xong câu thử." else "Lỗi VieNeu: $message"
                    }
                }
            }
        }
        val checkModels = Button(this).apply {
            text = "Kiểm tra khả năng nạp model ONNX"
            setOnClickListener {
                if (!bundledModelsReady) {
                    status.text = "Bộ model offline chưa sẵn sàng. Chờ quá trình cài đặt hoàn tất."
                    return@setOnClickListener
                }
                status.text = "Đang mở lần lượt các model ONNX để kiểm tra..."
                modelImportExecutor.execute {
                    val checks = try { OnnxModelDiagnostics.inspect(this@MainActivity) }
                    catch (error: Exception) { emptyList() }
                    mainHandler.post {
                        status.text = if (checks.isEmpty()) {
                            "Không khởi tạo được ONNX Runtime hoặc bộ model chưa đầy đủ."
                        } else {
                            checks.joinToString("\\n\\n") { check ->
                                if (check.success) {
                                    "OK: ${check.relativePath}\\nInput: ${check.inputs.joinToString()}\\nOutput: ${check.outputs.joinToString()}"
                                } else {
                                    "LỖI: ${check.relativePath}\\n${check.error}"
                                }
                            } + "\\n\\nĐây mới là kiểm tra nạp graph, chưa chạy suy luận OCR/TTS."
                        }
                    }
                }
            }
        }
        val installVoice = Button(this).apply {
            text = "Cài đặt / chọn giọng tiếng Việt"
            setOnClickListener {
                try {
                    startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
                } catch (_: Exception) {
                    try {
                        startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                    } catch (_: Exception) {
                        status.text = "Không mở được cài đặt TTS. Vào Cài đặt Android > Ngôn ngữ và nhập liệu > Đầu ra chuyển văn bản thành giọng nói."
                    }
                }
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(24, 36, 24, 36)
            addView(title); addView(status); addView(chooseApp); addView(start); addView(stop); addView(testVoice); addView(chooseVoice); addView(installVoice); addView(chooseVieNeuVoice); addView(testVieNeuVoice); addView(checkModels)
        })

        // Stream the bundled models to app-private storage with a bounded 1 MiB buffer.
        modelImportExecutor.execute {
            val result = ModelAssetInstaller.installBundledModels(this@MainActivity)
            mainHandler.post {
                bundledModelsReady = result.isSuccess
                status.text = result.fold(
                    { "Đã sẵn sàng offline. Đã cài/cập nhật $it tệp model. Chọn ứng dụng và bắt đầu quét." },
                    { "Không cài được bộ model offline: ${it.message ?: it.javaClass.simpleName}" }
                )
            }
        }
    }

    private fun chooseModelArchives() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, REQUEST_MODEL_ARCHIVES)
    }

    private fun chooseModelFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_MODEL_FOLDER)
    }

    private fun showVieNeuVoicePicker() {
        if (!bundledModelsReady) {
            status.text = "Bộ model offline chưa sẵn sàng. Chờ quá trình cài đặt hoàn tất."
            return
        }
        status.text = "Đang khởi tạo VieNeu và nạp model vào bộ nhớ..."
        modelImportExecutor.execute {
            val error = RustTextEngine.initializeTts(this@MainActivity)
            val voices = if (error.isEmpty()) RustTextEngine.listTtsVoices() else emptyList()
            mainHandler.post {
                if (error.isNotEmpty()) {
                    status.text = "Chưa nạp được VieNeu: $error"
                } else if (voices.isEmpty()) {
                    status.text = "Model đã nạp nhưng không tìm thấy danh sách giọng VieNeu."
                } else {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Chọn giọng VieNeu")
                        .setItems(voices.toTypedArray()) { _, index ->
                            selectedVieNeuVoice = voices[index]
                            getSharedPreferences("kyouma", MODE_PRIVATE).edit()
                                .putString("vieneu_voice", voices[index]).apply()
                            status.text = "Đã chọn giọng VieNeu: ${voices[index]}"
                        }
                        .setNegativeButton("Hủy", null)
                        .show()
                }
            }
        }
    }

    private fun showVoicePicker() {
        val available = tts?.voices?.filter { it.locale.language == "vi" }?.sortedBy { it.name }.orEmpty()
        if (available.isEmpty()) {
            status.text = "Chưa có giọng tiếng Việt trong Android TTS. Cài dữ liệu giọng nói trước."
            return
        }
        val labels = available.map { voice ->
            "${voice.name} (${if (voice.isNetworkConnectionRequired) "cần mạng" else "ngoại tuyến"})"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn giọng tiếng Việt trên thiết bị")
            .setItems(labels) { _, index ->
                val voice = available[index]
                selectedSystemVoice = voice.name
                getSharedPreferences("kyouma", MODE_PRIVATE).edit().putString("tts_voice", voice.name).apply()
                tts?.voice = voice
                status.text = "Đã chọn giọng hệ thống: ${voice.name}"
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showAppPicker() {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcherIntent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase(Locale.ROOT) }

        if (apps.isEmpty()) {
            status.text = "Không tìm thấy ứng dụng có thể mở."
            return
        }
        val labels = apps.map { it.loadLabel(packageManager).toString() }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn ứng dụng cần quét")
            .setItems(labels) { _, index ->
                val selected = apps[index]
                selectedAppPackage = selected.activityInfo.packageName
                selectedAppLabel = labels[index]
                status.text = "Đã chọn: ${selectedAppLabel}. Khi bắt đầu, ứng dụng này sẽ được mở để quét."
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun beginPermissionFlow() {
        if (!bundledModelsReady) {
            status.text = "Bộ model offline đang được cài đặt hoặc có lỗi. Chưa thể bắt đầu quét."
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            status.text = "Hãy bật quyền Cho phép hiển thị trên ứng dụng khác, sau đó quay lại ứng dụng."
            startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), REQUEST_OVERLAY)
        } else requestScreenCapture()
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
    }

    @Deprecated("Legacy activity result API is retained for broad Android compatibility.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_MODEL_ARCHIVES) {
            if (resultCode != RESULT_OK || data == null) {
                status.text = "Chưa chọn gói RAR."
                return
            }
            val uris = mutableListOf<Uri>()
            data.clipData?.let { clip ->
                for (index in 0 until clip.itemCount) uris += clip.getItemAt(index).uri
            } ?: data.data?.let { uris += it }
            if (uris.isEmpty()) {
                status.text = "Không lấy được file RAR đã chọn."
                return
            }
            status.text = "Đang giải nén ${uris.size} gói RAR vào bộ nhớ riêng. Không đóng ứng dụng..."
            modelImportExecutor.execute {
                val result = ModelPackManager.importRarArchives(this@MainActivity, uris) { message ->
                    mainHandler.post { status.text = message }
                }
                mainHandler.post {
                    status.text = if (result.success) {
                        "Đã nhập ${result.copiedFiles} tệp. ${result.message}\nTiếp theo chọn giọng VieNeu hoặc bắt đầu quét."
                    } else {
                        "Nhập model thất bại. ${result.message}\nThiếu: ${result.missing.joinToString()}"
                    }
                }
            }
            return
        }
        if (requestCode == REQUEST_MODEL_FOLDER) {
            if (resultCode != RESULT_OK || data?.data == null) {
                status.text = "Chưa chọn thư mục model."
                return
            }
            val uri = data.data!!
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) { }
            status.text = "Đang nhập model. Hãy giữ ứng dụng mở; lần đầu có thể mất vài phút."
            modelImportExecutor.execute {
                val result = ModelPackManager.importExtractedTree(this, uri) { message ->
                    mainHandler.post { status.text = message }
                }
                mainHandler.post {
                    status.text = if (result.success) {
                        "Đã nhập ${result.copiedFiles} tệp model. ${result.message}\nLưu ý: model đã được lưu, engine ONNX/VieNeu vẫn cần được tích hợp và kiểm thử."
                    } else {
                        "Chưa nhập được model (${result.copiedFiles} tệp). ${result.message}\nThiếu:\n${result.missing.joinToString("\\n")}"
                    }
                }
            }
            return
        }
        if (requestCode == REQUEST_OVERLAY) {
            if (Settings.canDrawOverlays(this)) requestScreenCapture()
            else status.text = "Chưa được cấp quyền hiển thị trên ứng dụng khác."
            return
        }
        if (requestCode == REQUEST_CAPTURE) {
            if (resultCode != RESULT_OK || data == null) {
                status.text = "Bạn chưa cấp quyền chia sẻ màn hình."
                return
            }
            // Bring the target app to the foreground first. Starting the overlay service
            // immediately can race the app launch and leave the selector behind the app.
            var launchFailed = false
            selectedAppPackage?.let { targetPackage ->
                val launchIntent = packageManager.getLaunchIntentForPackage(targetPackage)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try { startActivity(launchIntent) } catch (_: Exception) { launchFailed = true }
                } else launchFailed = true
            }
            if (launchFailed) {
                status.text = "Không mở được ứng dụng đã chọn; vẫn có thể quét màn hình hiện tại."
            }
            mainHandler.postDelayed({
                val serviceIntent = Intent(this@MainActivity, ScreenOcrService::class.java).apply {
                    action = ScreenOcrService.ACTION_START
                    putExtra(ScreenOcrService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(ScreenOcrService.EXTRA_RESULT_DATA, data)
                    putExtra(ScreenOcrService.EXTRA_TTS_VOICE, selectedSystemVoice)
                    putExtra(ScreenOcrService.EXTRA_VIENEU_VOICE, selectedVieNeuVoice)
                }
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
                status.text = "Kéo ngón tay để khoanh vùng văn bản cần quét."
                moveTaskToBack(true)
            }, 900L)
        }
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val languageResult = tts?.setLanguage(Locale("vi", "VN"))
            ttsReady = languageResult != null && languageResult != TextToSpeech.LANG_MISSING_DATA &&
                languageResult != TextToSpeech.LANG_NOT_SUPPORTED
            selectedSystemVoice?.let { name -> tts?.voices?.firstOrNull { it.name == name }?.let { tts?.voice = it } }
        }
    }

    override fun onDestroy() {
        tts?.stop(); tts?.shutdown(); tts = null
        super.onDestroy()
    }
}
