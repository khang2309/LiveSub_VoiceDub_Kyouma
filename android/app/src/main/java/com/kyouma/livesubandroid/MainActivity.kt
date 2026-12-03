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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    companion object {
        private const val REQUEST_OVERLAY = 7101
        private const val REQUEST_CAPTURE = 7102
        private const val REQUEST_MODEL_FOLDER = 7103
        private const val REQUEST_MODEL_ARCHIVES = 7104
        private const val REQUEST_NOTIFICATIONS = 7105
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
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()
        val preferences = getSharedPreferences("kyouma", MODE_PRIVATE)
        selectedSystemVoice = preferences.getString("tts_voice", null)
        selectedVieNeuVoice = preferences.getString("vieneu_voice", null)
        selectedAppPackage = preferences.getString("source_app_package", null)
        selectedAppLabel = preferences.getString("source_app_label", null)
        tts = TextToSpeech(this, this)
        val title = TextView(this).apply { text = "Kyouma LiveSub"; textSize = 25f; gravity = Gravity.CENTER }
        status = TextView(this).apply {
            text = "Đang chuẩn bị bộ model OCR và giọng đọc tiếng Việt offline..."
            textSize = 16f; gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        val chooseApp = Button(this).apply {
            text = if (Build.VERSION.SDK_INT >= 34) "BẮT ĐẦU OCR & CHỌN ỨNG DỤNG" else "1. CHỌN ỨNG DỤNG"
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= 34) beginPermissionFlow() else showAppPicker()
            }
        }
        val startScan = Button(this).apply {
            text = "2. CHỌN VÙNG QUÉT & BẮT ĐẦU"
            setOnClickListener { beginPermissionFlow() }
            visibility = if (Build.VERSION.SDK_INT >= 34) android.view.View.GONE else android.view.View.VISIBLE
        }
        val stopScan = Button(this).apply {
            text = "DỪNG QUÉT / ĐỌC"
            setOnClickListener {
                val stopped = stopService(Intent(this@MainActivity, ScreenOcrService::class.java))
                status.text = if (stopped) {
                    "Đã gửi yêu cầu dừng quét và đọc màn hình."
                } else {
                    "Hiện không có phiên quét nào đang chạy."
                }
            }
        }
        val chooseVoice = Button(this).apply {
            text = "CHỌN GIỌNG VIENEU"
            setOnClickListener { showVieNeuVoicePicker() }
        }
        val testVieNeuVoice = Button(this).apply {
            text = "THỬ GIỌNG VIENEU ĐANG CHỌN"
            setOnClickListener {
                if (!bundledModelsReady) {
                    status.text = "Bộ model offline chưa sẵn sàng. Chờ cài đặt hoàn tất."
                    return@setOnClickListener
                }
                status.text = "Đang tổng hợp và phát thử bằng VieNeu..."
                modelImportExecutor.execute {
                    var message = RustTextEngine.initializeTts(this@MainActivity)
                    var player: VieNeuAudioPlayer? = null
                    if (message.isEmpty()) {
                        try {
                            val sink = VieNeuAudioPlayer()
                            player = sink
                            message = RustTextEngine.speakTts(
                                "Xin chào, đây là giọng đọc tiếng Việt của VieNeu.",
                                selectedVieNeuVoice ?: "",
                                sink
                            )
                            if (message.isEmpty() && !sink.finishUtteranceAndDrain()) {
                                message = sink.error() ?: "Không thể chuyển PCM vào bộ phát."
                            }
                            if (message.isEmpty() && !sink.awaitPlaybackComplete()) {
                                message = sink.error() ?: "Hết thời gian chờ phát hết câu thử."
                            }
                            sink.error()?.let { audioError -> if (message.isEmpty()) message = audioError }
                        } catch (error: Exception) {
                            message = error.message ?: "Không phát được âm thanh VieNeu."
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
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(36), dp(24), dp(36))
            addView(title)
            addView(status)
            addView(chooseApp)
            addView(startScan)
            addView(stopScan)
            addView(chooseVoice)
            addView(testVieNeuVoice)
        }
        val rootScroll = android.widget.ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        // Apps targeting Android 15+ draw edge-to-edge. Keep controls clear of
        // the status and navigation bars instead of letting them cover the UI.
        ViewCompat.setOnApplyWindowInsetsListener(rootScroll) { view, windowInsets ->
            val bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            windowInsets
        }
        setContentView(rootScroll)
        ViewCompat.requestApplyInsets(rootScroll)

        // Stream the bundled models to app-private storage with a bounded 1 MiB buffer.
        modelImportExecutor.execute {
            val result = ModelAssetInstaller.installBundledModels(this@MainActivity)
            mainHandler.post {
                bundledModelsReady = result.isSuccess
                status.text = result.fold(
                    { if (Build.VERSION.SDK_INT >= 34) "Đã sẵn sàng offline. Bấm Chọn ứng dụng; Android sẽ cho chọn cửa sổ cần OCR." else "Đã sẵn sàng offline. Chọn ứng dụng và bắt đầu quét." },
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
                getSharedPreferences("kyouma", MODE_PRIVATE).edit()
                    .putString("source_app_package", selectedAppPackage)
                    .putString("source_app_label", selectedAppLabel)
                    .apply()
                val launchIntent = packageManager.getLaunchIntentForPackage(selectedAppPackage!!)
                if (launchIntent == null) {
                    status.text = "Đã chọn ${selectedAppLabel}, nhưng Android không cung cấp lối mở ứng dụng này."
                    return@setItems
                }
                try {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launchIntent)
                    status.text = "Đã chọn và mở ${selectedAppLabel}. Hãy để ứng dụng này ở phía trước, sau đó quay lại Kyouma bằng màn hình ứng dụng gần đây và bấm 2. Lưu ý: ở hộp thoại Android phải chọn Toàn bộ màn hình (không chọn Share one app). Kyouma chỉ OCR vùng bạn khoanh, nhưng quyền MediaProjection sẽ chia sẻ toàn màn hình."
                } catch (error: Exception) {
                    android.util.Log.e("KyoumaOCR", "Cannot launch selected source app: ${selectedAppPackage}", error)
                    status.text = "Không mở được ${selectedAppLabel}: ${error.message ?: error.javaClass.simpleName}"
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun beginPermissionFlow() {
        // Android 14+ supplies its own app/window chooser through MediaProjection.
        // Do not launch a package from our legacy picker: that only opens the app and
        // does not bind the capture session to the selected app window.
        val useSystemAppPicker = Build.VERSION.SDK_INT >= 34
        if (useSystemAppPicker) {
            selectedAppPackage = null
            selectedAppLabel = null
        }
        val sourcePackage = selectedAppPackage
        if (!useSystemAppPicker && sourcePackage.isNullOrBlank()) {
            status.text = "Hãy chọn ứng dụng cần quét trước."
            return
        }
        if (!useSystemAppPicker) {
            val sourceStillInstalled = try {
                packageManager.getApplicationInfo(sourcePackage!!, 0)
                true
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                false
            }
            if (!sourceStillInstalled) {
                selectedAppPackage = null
                selectedAppLabel = null
                getSharedPreferences("kyouma", MODE_PRIVATE).edit()
                    .remove("source_app_package")
                    .remove("source_app_label")
                    .apply()
                status.text = "Ứng dụng đã chọn không còn được cài đặt. Hãy chọn lại ứng dụng nguồn."
                showAppPicker()
                return
            }
        }
        if (!bundledModelsReady) {
            status.text = "Bộ model offline đang được cài đặt hoặc có lỗi. Chưa thể bắt đầu quét."
            return
        }
        AlertDialog.Builder(this)
            .setTitle(if (useSystemAppPicker) "Chọn ứng dụng cần OCR" else "Chuẩn bị quét ${selectedAppLabel ?: "ứng dụng"}")
            .setMessage(if (useSystemAppPicker)
                "Android sẽ hiện trình chọn chia sẻ. Chọn CHIA SẺ MỘT ỨNG DỤNG, sau đó chọn ứng dụng cần đọc. Kyouma sẽ nhận khung hình của ứng dụng đó, cho phép khoanh vùng và chỉ gửi vùng đã chọn vào OCR."
            else
                "Mở ứng dụng đích trước khi bắt đầu. Android 9–13 chỉ hỗ trợ chia sẻ toàn màn hình; Kyouma sẽ cắt vùng bạn khoanh trước khi đưa ảnh vào OCR.")
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Tiếp tục") { _, _ ->
                if (!Settings.canDrawOverlays(this)) {
                    status.text = "Hãy bật quyền Cho phép hiển thị trên ứng dụng khác, sau đó quay lại Kyouma."
                    startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), REQUEST_OVERLAY)
                } else requestNotificationPermissionOrCapture()
            }
            .show()
    }

    private fun requestNotificationPermissionOrCapture() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            status.text = "Cần cho phép thông báo để hiển thị trạng thái quét và lỗi."
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        } else {
            requestScreenCapture()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS) {
            if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                status.text = "Đã cấp quyền thông báo. Đang mở hộp thoại chia sẻ màn hình..."
            } else {
                status.text = "Bạn từ chối thông báo. Android có thể ẩn thông báo dịch vụ; vẫn tiếp tục xin quyền chia sẻ màn hình."
            }
            requestScreenCapture()
        }
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val captureIntent = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(
                android.media.projection.MediaProjectionConfig.createConfigForUserChoice()
            )
        } else {
            manager.createScreenCaptureIntent()
        }
        android.util.Log.i("KyoumaOCR", "Launching MediaProjection consent flow; sdk=${Build.VERSION.SDK_INT}")
        startActivityForResult(captureIntent, REQUEST_CAPTURE)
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
                val dataPresent = data != null
                android.util.Log.w(
                    "KyoumaOCR",
                    "MediaProjection consent did not return usable data: resultCode=$resultCode, dataPresent=$dataPresent"
                )
                status.text = when {
                    resultCode != RESULT_OK -> "Android đã hủy/từ chối chia sẻ (mã $resultCode). Hãy thử lại và xác nhận Bắt đầu ngay sau khi chọn ứng dụng."
                    else -> "Android trả quyền chia sẻ nhưng không có dữ liệu phiên. Hãy thử lại; nếu vẫn lỗi, gửi ảnh màn hình và log."
                }
                return
            }
            android.util.Log.i("KyoumaOCR", "MediaProjection consent granted; starting OCR service.")
            // The system picker, not Kyouma, determines which app/window is shared.
            // Do not launch another app or delay service startup: Android 12+ may reject
            // starting the foreground service after this Activity is backgrounded.
            val serviceIntent = Intent(this@MainActivity, ScreenOcrService::class.java).apply {
                action = ScreenOcrService.ACTION_START
                putExtra(ScreenOcrService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenOcrService.EXTRA_RESULT_DATA, data)
                putExtra(ScreenOcrService.EXTRA_TTS_VOICE, selectedSystemVoice)
                putExtra(ScreenOcrService.EXTRA_VIENEU_VOICE, selectedVieNeuVoice)
                putExtra(ScreenOcrService.EXTRA_SOURCE_APP_PACKAGE, selectedAppPackage)
                putExtra(ScreenOcrService.EXTRA_SOURCE_APP_LABEL, selectedAppLabel)
            }
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
                status.text = "Đang mở khung chọn vùng quét..."
                moveTaskToBack(true)
            } catch (error: Exception) {
                status.text = "Không khởi động được dịch vụ quét: ${error.message ?: error.javaClass.simpleName}"
                android.util.Log.e("KyoumaOCR", "Cannot start ScreenOcrService", error)
            }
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
        // Let an in-progress model copy finish, but do not leave one executor thread
        // alive for every Activity recreation.
        modelImportExecutor.shutdown()
        tts?.stop(); tts?.shutdown(); tts = null
        super.onDestroy()
    }
}
