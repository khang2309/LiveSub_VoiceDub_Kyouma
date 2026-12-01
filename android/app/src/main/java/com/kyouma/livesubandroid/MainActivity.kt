package com.kyouma.livesubandroid

import android.app.Activity
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private lateinit var status: TextView
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        val title = TextView(this).apply {
            text = "Kyouma LiveSub"
            textSize = 25f
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            text = "Bản thử nghiệm Android đang được xây dựng.\n\nBước hiện tại: nền tảng OCR tiếng Việt và bộ lọc nội dung trùng lặp.\n\nTiếp theo: xin quyền quay màn hình, chọn vùng quét và đọc tự động."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(24, 24, 24, 24)
        }
        val testVoice = Button(this).apply {
            text = "Kiểm tra giọng đọc tiếng Việt"
            setOnClickListener {
                if (ttsReady) {
                    tts?.speak("Xin chào, đây là giọng đọc thử nghiệm tiếng Việt.", TextToSpeech.QUEUE_FLUSH, null, "kyouma-tts-test")
                } else {
                    status.text = "Đang khởi tạo bộ đọc tiếng Việt. Vui lòng thử lại."
                }
            }
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 36, 24, 36)
            addView(title)
            addView(status)
            addView(testVoice)
        }
        setContentView(layout)
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val languageResult = tts?.setLanguage(Locale("vi", "VN"))
            ttsReady = languageResult != null &&
                languageResult != TextToSpeech.LANG_MISSING_DATA &&
                languageResult != TextToSpeech.LANG_NOT_SUPPORTED
            if (!ttsReady) {
                status.text = "Thiết bị chưa có dữ liệu giọng đọc tiếng Việt. Hãy cài dữ liệu tiếng Việt trong cài đặt Text-to-Speech của Android."
            }
        } else {
            status.text = "Không khởi tạo được Text-to-Speech trên thiết bị."
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}
