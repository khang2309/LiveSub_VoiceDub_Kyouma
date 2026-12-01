package com.kyouma.livesubandroid

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    companion object {
        private const val REQUEST_OVERLAY = 7101
        private const val REQUEST_CAPTURE = 7102
    }

    private var tts: TextToSpeech? = null
    private lateinit var status: TextView
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        val title = TextView(this).apply { text = "Kyouma LiveSub"; textSize = 25f; gravity = Gravity.CENTER }
        status = TextView(this).apply {
            text = "Đọc văn bản tiếng Việt trên màn hình.\n\n1. Cấp quyền hiển thị trên ứng dụng khác.\n2. Cho phép Android chia sẻ màn hình.\n3. Kéo để khoanh vùng văn bản cần đọc.\n4. Ứng dụng tự quét khoảng mỗi 1,2 giây."
            textSize = 16f; gravity = Gravity.CENTER; setPadding(24, 24, 24, 24)
        }
        val start = Button(this).apply {
            text = "Chọn vùng và bắt đầu đọc"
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
            addView(title); addView(status); addView(start); addView(stop); addView(testVoice); addView(installVoice)
        })
    }

    private fun beginPermissionFlow() {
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
            val serviceIntent = Intent(this, ScreenOcrService::class.java).apply {
                action = ScreenOcrService.ACTION_START
                putExtra(ScreenOcrService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenOcrService.EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
            status.text = "Đang mở lớp chọn vùng. Hãy kéo một hình chữ nhật quanh phần văn bản."
            moveTaskToBack(true)
        }
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val languageResult = tts?.setLanguage(Locale("vi", "VN"))
            ttsReady = languageResult != null && languageResult != TextToSpeech.LANG_MISSING_DATA &&
                languageResult != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    override fun onDestroy() {
        tts?.stop(); tts?.shutdown(); tts = null
        super.onDestroy()
    }
}
