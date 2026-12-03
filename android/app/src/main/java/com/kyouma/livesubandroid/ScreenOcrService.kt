package com.kyouma.livesubandroid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.pm.ServiceInfo
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.DisplayMetrics
import android.view.WindowManager
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

class ScreenOcrService : Service(), TextToSpeech.OnInitListener {
    companion object {
        const val ACTION_START = "com.kyouma.livesubandroid.START_CAPTURE"
        const val ACTION_STOP = "com.kyouma.livesubandroid.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        const val EXTRA_TTS_VOICE = "tts_voice_name"
        const val EXTRA_VIENEU_VOICE = "vieneu_voice_name"
        const val EXTRA_SOURCE_APP_PACKAGE = "source_app_package"
        const val EXTRA_SOURCE_APP_LABEL = "source_app_label"
        private const val CHANNEL_ID = "kyouma_screen_reader"
        private const val NOTIFICATION_ID = 4102
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var selector: RegionSelector? = null
    private var floatingControls: android.view.View? = null
    private var captureStarted = false
    @Volatile private var scanningEnabled = true
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var requestedVoiceName: String? = null
    private var requestedVieNeuVoice: String? = null
    @Volatile private var vieNeuReady = false
    @Volatile private var vieNeuAudioPlayer: VieNeuAudioPlayer? = null
    @Volatile private var ocr: VietnameseOcr? = null
    private val modelInitExecutor = Executors.newSingleThreadExecutor()
    private val ttsInitExecutor = Executors.newSingleThreadExecutor()
    private val vieNeuSpeechExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(mainLooper)
    private val destroyed = AtomicBoolean(false)
    private var selectedRegion: RectF? = null
    private var selectionViewWidth = 0
    private var selectionViewHeight = 0
    private var requestedSourceAppPackage: String? = null
    private var requestedSourceAppLabel: String? = null
    private var scanHandler: Handler? = null
    private var scanThread: HandlerThread? = null
    private val processing = AtomicBoolean(false)
    private val firstFrameReceived = AtomicBoolean(false)
    private val captureSourceRejected = AtomicBoolean(false)
    @Volatile private var capturedContentVisible = true
    @Volatile private var capturedContentWidth = 0
    @Volatile private var capturedContentHeight = 0
    private var captureDensityDpi = 0
    private val spokenFilter = SpokenTextFilter()
    // Bounded look-ahead: one utterance is synthesized while AudioTrack plays,
    // with up to 16 ordered utterances waiting. Overflow is coalesced rather than
    // silently dropping the oldest dialogue line.
    private val pendingSpeech = ArrayDeque<String>()
    private val maxPendingSpeech = 16
    private val maxQueuedUtteranceChars = 1200
    private var speechInFlight = false
    private var currentAndroidUtterance: String? = null
    @Volatile private var operationStatus = "Đang khởi tạo dịch vụ"
    @Volatile private var ocrStatus = "OCR: đang khởi tạo"
    @Volatile private var ttsStatus = "VieNeu: đang khởi tạo"

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        tts = TextToSpeech(this, this)
        modelInitExecutor.execute {
            val installed = ModelAssetInstaller.installBundledOcr(this@ScreenOcrService)
            if (installed.isFailure) {
                android.util.Log.e("KyoumaOCR", "Bundled OCR model installation failed", installed.exceptionOrNull())
                updateNotification("Không cài được model OCR tích hợp")
                return@execute
            }
            if (destroyed.get()) return@execute
            if (!RustTextEngine.initialize(this@ScreenOcrService)) {
                android.util.Log.w("KyoumaOCR", "Rust Vietnamese lexicon engine unavailable; continuing with OCR fallback")
            }
            val recognizer = VietnameseOcr(
                context = this@ScreenOcrService,
                onText = { text ->
                    synchronized(pendingSpeech) {
                        if (destroyed.get()) return@synchronized
                        // Keep one OCR block as one utterance. Splitting every visual line
                        // forces a fresh VieNeu prefill/KV session per line and creates audible gaps.
                        // VietnameseTextPipeline applies the Rust lexicon exactly once,
                        // then removes OCR noise before the text enters the speech queue.
                        val cleaned = VietnameseTextPipeline.sanitizeForSpeech(
                            text.lines().joinToString(" ") { it.trim() }
                        ).replace(Regex("\\s+"), " ").trim()
                        if (cleaned.isNotBlank()) {
                            updateNotification("OCR hoạt động: đã nhận dạng ${cleaned.length} ký tự và chuyển sang hàng đợi đọc.")
                        }
                        // Never discard the tail of a large selected text region. Split it
                        // into bounded utterances before adding it to the bounded speech queue.
                        VietnameseTextPipeline.splitForSpeech(cleaned).forEach { utterance ->
                            if (utterance.length >= 2 && spokenFilter.shouldSpeak(utterance)) {
                                enqueueSpeechLocked(utterance)
                            }
                        }
                        flushSpeechQueue()
                    }
                },
                onError = { error ->
                    android.util.Log.e("KyoumaOCR", "OCR processing error", error)
                    updateNotification("Lỗi OCR: ${error.message ?: error.javaClass.simpleName}")
                },
                onModeChanged = { mode ->
                    android.util.Log.i("KyoumaOCR", "Recognition mode: $mode")
                    updateOcrStatus(mode)
                }
            )
            synchronized(this@ScreenOcrService) {
                if (destroyed.get()) recognizer.close() else ocr = recognizer
            }
            if (!destroyed.get()) android.util.Log.i("KyoumaOCR", "Vietnamese OCR recognizer initialized")
        }
        ttsInitExecutor.execute {
            val error = RustTextEngine.initializeTts(this@ScreenOcrService)
            if (destroyed.get()) return@execute
            if (error.isEmpty()) {
                vieNeuReady = true
                mainHandler.post {
                    updateTtsStatus("VieNeu + MOSS đã sẵn sàng")
                    synchronized(pendingSpeech) { flushSpeechQueue() }
                }
            } else {
                android.util.Log.i("KyoumaTTS", "VieNeu chưa khả dụng, giữ Android TTS dự phòng: $error")
                updateTtsStatus("VieNeu chưa sẵn sàng; dùng Android TTS dự phòng")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A stop request must never promote a newly-created service to a mediaProjection
        // foreground service: Android 14+ requires a live projection grant for that type.
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START) {
            stopSelf()
            return START_NOT_STICKY
        }
        val notification = buildNotification("Chờ chọn vùng văn bản")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        if (intent?.action == ACTION_START) {
            requestedVoiceName = intent.getStringExtra(EXTRA_TTS_VOICE)
            requestedVieNeuVoice = intent.getStringExtra(EXTRA_VIENEU_VOICE)
            requestedSourceAppPackage = intent.getStringExtra(EXTRA_SOURCE_APP_PACKAGE)
            requestedSourceAppLabel = intent.getStringExtra(EXTRA_SOURCE_APP_LABEL)
        }
        if (projection == null && intent?.action == ACTION_START) {
            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
            val data = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
            }
            if (data == null) {
                android.util.Log.e("KyoumaOCR", "MediaProjection consent data is missing")
                updateNotification("Không nhận được quyền chia sẻ màn hình. Hãy thử bắt đầu lại.")
                stopSelf()
                return START_NOT_STICKY
            }
            try {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projection = manager.getMediaProjection(resultCode, data)
                    ?: throw IllegalStateException("Android không cấp MediaProjection")
                projection?.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() { stopSelf() }
                    override fun onCapturedContentResize(width: Int, height: Int) {
                        if (width <= 0 || height <= 0) return
                        capturedContentWidth = width
                        capturedContentHeight = height
                        mainHandler.post { resizeCaptureSurface(width, height) }
                    }
                    override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
                        capturedContentVisible = isVisible
                        mainHandler.post {
                            updateNotification(if (isVisible) "Ứng dụng được chia sẻ đang hiển thị; tiếp tục OCR vùng đã chọn." else "Ứng dụng được chia sẻ đang bị che hoặc ẩn; tạm ngưng OCR cho đến khi hiển thị lại.")
                        }
                    }
                }, Handler(mainLooper))
                showRegionSelector()
            } catch (error: Exception) {
                android.util.Log.e("KyoumaOCR", "MediaProjection initialization failed", error)
                updateNotification("Không khởi tạo được chia sẻ màn hình: ${error.message ?: error.javaClass.simpleName}")
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun showRegionSelector() {
        scanningEnabled = false
        removeFloatingControls()
        removeSelector()
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = RegionSelector(this, { rect ->
            selectedRegion = rect
            // The selector and the captured display use the same full-screen coordinate space.
            selectionViewWidth = selector?.width ?: 0
            selectionViewHeight = selector?.height ?: 0
            removeSelector()
            if (captureStarted) {
                // A MediaProjection token creates one VirtualDisplay per session on Android 14+.
                // Re-selecting a region only changes the crop; it must not create another display.
                scanningEnabled = true
                showFloatingControls()
                updateNotification("Đã cập nhật vùng quét; OCR đang chạy trên ứng dụng đích.")
            } else {
                try {
                    startCapture()
                    showFloatingControls()
                } catch (error: Exception) {
                    android.util.Log.e("KyoumaOCR", "Failed to start screen capture", error)
                    updateNotification("Không bắt đầu được quét màn hình: ${error.message ?: error.javaClass.simpleName}")
                    stopSelf()
                }
            }
        }, {
            removeSelector()
            if (captureStarted) {
                scanningEnabled = true
                showFloatingControls()
                updateNotification("Đã hủy chọn vùng; tiếp tục quét vùng cũ.")
            } else {
                updateNotification("Chọn vùng bị hủy")
                stopSelf()
            }
        })
        selector = view
        val type = if (Build.VERSION.SDK_INT >= 26) {
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            android.view.WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            type,
            android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        )
        try {
            if (!android.provider.Settings.canDrawOverlays(this)) {
                updateNotification("Thiếu quyền hiển thị lớp chọn vùng. Hãy bật quyền này trong Cài đặt Android.")
                stopSelf()
                return
            }
            wm.addView(view, params)
            val sourceLabel = requestedSourceAppLabel ?: "ứng dụng đã chọn"
            updateNotification("Đang chờ khoanh vùng cho $sourceLabel. Android 14+: chọn Chia sẻ một ứng dụng; Android cũ hơn: chọn toàn bộ màn hình.")
        } catch (error: Exception) {
            android.util.Log.e("KyoumaOCR", "Không thể hiển thị RegionSelector overlay", error)
            updateNotification("Không mở được khung chọn vùng: ${error.message ?: "lỗi overlay"}")
            stopSelf()
        }
    }

    private fun removeSelector() {
        val view = selector ?: return
        try {
            (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(view)
        } catch (_: Exception) { }
        selector = null
    }

    /**
     * Persistent, draggable controls remain above the selected source app while OCR runs.
     * The projection itself continues in the foreground service when Kyouma's Activity is hidden.
     */
    private fun showFloatingControls() {
        if (!android.provider.Settings.canDrawOverlays(this) || destroyed.get()) return
        removeFloatingControls()
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val panel = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            setBackgroundColor(0xEE17394B.toInt())
        }
        val drag = android.widget.TextView(this).apply {
            text = "K"
            textSize = 18f
            setTextColor(android.graphics.Color.WHITE)
            gravity = android.view.Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            contentDescription = "Kéo để di chuyển thanh Kyouma"
        }
        fun control(label: String, action: () -> Unit) = android.widget.Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setOnClickListener { action() }
        }
        val pauseButton = control("Tạm dừng") {
            scanningEnabled = !scanningEnabled
            (panel.getChildAt(1) as? android.widget.Button)?.text =
                if (scanningEnabled) "Tạm dừng" else "Tiếp tục"
            updateNotification(if (scanningEnabled) "Đã tiếp tục OCR vùng chọn." else "Đã tạm dừng OCR; ứng dụng đích vẫn mở.")
        }
        val regionButton = control("Vùng") { showRegionSelector() }
        val stopButton = control("Dừng") { stopSelf() }
        panel.addView(drag)
        panel.addView(pauseButton)
        panel.addView(regionButton)
        panel.addView(stopButton)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            x = dp(12)
            y = dp(110)
        }
        drag.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    drag.tag = floatArrayOf(event.rawX, event.rawY)
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val previous = drag.tag as? FloatArray
                    if (previous != null) {
                        params.x += (event.rawX - previous[0]).toInt()
                        params.y += (event.rawY - previous[1]).toInt()
                        previous[0] = event.rawX
                        previous[1] = event.rawY
                        try { (getSystemService(WINDOW_SERVICE) as WindowManager).updateViewLayout(panel, params) }
                        catch (error: Exception) { android.util.Log.w("KyoumaOCR", "Overlay drag failed", error) }
                    }
                    true
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
        try {
            (getSystemService(WINDOW_SERVICE) as WindowManager).addView(panel, params)
            floatingControls = panel
        } catch (error: Exception) {
            android.util.Log.e("KyoumaOCR", "Cannot attach floating controls", error)
            updateNotification("Không hiển thị được nút nổi Kyouma: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun removeFloatingControls() {
        val view = floatingControls ?: return
        try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(view) }
        catch (_: Exception) { }
        floatingControls = null
    }

    private fun startCapture() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val width = capturedContentWidth.takeIf { it > 0 } ?: metrics.widthPixels
        val height = capturedContentHeight.takeIf { it > 0 } ?: metrics.heightPixels
        captureDensityDpi = metrics.densityDpi
        firstFrameReceived.set(false)
        imageReader = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 3)
        virtualDisplay = projection?.createVirtualDisplay(
            "KyoumaRegionOCR", width, height, captureDensityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader?.surface, null, mainHandler
        ) ?: throw IllegalStateException("Không tạo được VirtualDisplay")
        captureStarted = true
        scanningEnabled = true
        scanThread = HandlerThread("KyoumaOcrCapture").also { it.start() }
        scanHandler = Handler(scanThread!!.looper)
        updateNotification("Đã kết nối nguồn hình ảnh " + width + "×" + height + "; đang quét vùng đã chọn.")
        scheduleScan()
    }

    private fun resizeCaptureSurface(width: Int, height: Int) {
        if (!captureStarted || destroyed.get() || width <= 0 || height <= 0) return
        val current = imageReader
        if (current?.width == width && current.height == height) return
        try {
            val replacement = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 3)
            virtualDisplay?.resize(width, height, captureDensityDpi)
            virtualDisplay?.setSurface(replacement.surface)
            imageReader = replacement
            current?.close()
            firstFrameReceived.set(false)
            updateNotification("Kích thước cửa sổ được chia sẻ: " + width + "×" + height + "; đã cập nhật nguồn ảnh.")
        } catch (error: Exception) {
            android.util.Log.e("KyoumaOCR", "Không cập nhật được kích thước cửa sổ chia sẻ", error)
            updateNotification("Không cập nhật được kích thước cửa sổ: " + (error.message ?: error.javaClass.simpleName))
        }
    }

    private fun scheduleScan() {
        val task = object : Runnable {
            override fun run() {
                if (captureSourceRejected.get()) return
                if (!scanningEnabled || !capturedContentVisible || ocr == null) {
                    scanHandler?.postDelayed(this, 400L)
                    return
                }
                captureAndRecognize()
                scanHandler?.postDelayed(this, 1200L)
            }
        }
        scanHandler?.post(task)
    }

    private fun captureAndRecognize() {
        val reader = imageReader ?: return
        val region = selectedRegion ?: return
        if (!processing.compareAndSet(false, true)) return
        var image: android.media.Image? = null
        var fullBitmap: Bitmap? = null
        var cropBitmap: Bitmap? = null
        try {
            image = reader.acquireLatestImage()
            if (image == null) {
                processing.set(false)
                return
            }
            val frame = image
            if (firstFrameReceived.compareAndSet(false, true)) {
                updateNotification("ĐÃ NHẬN KHUNG HÌNH ${frame.width}×${frame.height}; đang xử lý OCR vùng đã chọn.")
            }
            val plane = frame.planes[0]
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * frame.width
            val paddedWidth = frame.width + rowPadding / pixelStride
            val frameBitmap = Bitmap.createBitmap(paddedWidth, frame.height, Bitmap.Config.ARGB_8888)
            fullBitmap = frameBitmap
            frameBitmap.copyPixelsFromBuffer(plane.buffer)
            val overlayWidth = selectionViewWidth
            val overlayHeight = selectionViewHeight
            if (overlayWidth <= 0 || overlayHeight <= 0) {
                throw IllegalStateException("Không xác định được kích thước lớp chọn vùng")
            }
            // App-window frames may have a different aspect ratio than the display.
            // Map the selected overlay rectangle proportionally into the current frame;
            // resize callbacks keep the surface dimensions synchronized.
            val mapped = ScreenRegionMapper.map(
                region.left, region.top, region.right, region.bottom,
                overlayWidth, overlayHeight, frame.width, frame.height
            )
            var selectedBitmap = Bitmap.createBitmap(
                frameBitmap, mapped.left, mapped.top, mapped.width, mapped.height
            )
            cropBitmap = selectedBitmap
            if (selectedBitmap !== frameBitmap) {
                frameBitmap.recycle()
                fullBitmap = null
            }
            frame.close()
            image = null

            // Cap OCR input width on high-density displays to bound transient RAM use.
            if (selectedBitmap.width > 1600) {
                val scaled = Bitmap.createScaledBitmap(
                    selectedBitmap, 1600,
                    (selectedBitmap.height * (1600f / selectedBitmap.width)).toInt().coerceAtLeast(1),
                    true
                )
                if (scaled !== selectedBitmap) selectedBitmap.recycle()
                selectedBitmap = scaled
                cropBitmap = scaled
            }

            val recognizer = ocr
            if (recognizer == null) {
                selectedBitmap.recycle()
                cropBitmap = null
                processing.set(false)
            } else {
                // Ownership transfers to the completion callback; keep the frame loop
                // from retaining crop buffers after an exception or asynchronous OCR.
                cropBitmap = null
                try {
                    recognizer.recognize(selectedBitmap) {
                        if (!selectedBitmap.isRecycled) selectedBitmap.recycle()
                        processing.set(false)
                    }
                } catch (error: Exception) {
                    if (!selectedBitmap.isRecycled) selectedBitmap.recycle()
                    throw error
                }
            }
        } catch (error: Exception) {
            image?.close()
            cropBitmap?.let { if (!it.isRecycled) it.recycle() }
            fullBitmap?.let { if (!it.isRecycled) it.recycle() }
            android.util.Log.e("KyoumaOCR", "Screen frame capture/crop failed", error)
            if (error.message?.startsWith("Nguồn chia sẻ không phải toàn màn hình") == true) {
                captureSourceRejected.set(true)
                scanningEnabled = false
                updateNotification("Đã dừng: bạn đã chọn chia sẻ một ứng dụng. Hãy Dừng phiên, bắt đầu lại và chọn Toàn bộ màn hình trong hộp thoại Android.")
            } else {
                updateNotification(
                    "Lỗi lấy ảnh màn hình: ${error.message ?: error.javaClass.simpleName}. Đang thử lại."
                )
            }
            processing.set(false)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("vi", "VN"))
            ttsReady = result != null && result >= TextToSpeech.LANG_AVAILABLE
            if (ttsReady) {
                requestedVoiceName?.let { name ->
                    tts?.voices?.firstOrNull { it.name == name }?.let { tts?.voice = it }
                }
                tts?.setSpeechRate(1.0f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { }
                    override fun onDone(utteranceId: String?) {
                        synchronized(pendingSpeech) {
                            currentAndroidUtterance = null
                            speechInFlight = false
                            flushSpeechQueue()
                        }
                    }
                    @Deprecated("Deprecated by Android")
                    override fun onError(utteranceId: String?) {
                        synchronized(pendingSpeech) {
                            currentAndroidUtterance?.let { spokenFilter.forget(it) }
                            currentAndroidUtterance = null
                            updateTtsStatus("Android TTS lỗi khi phát câu đọc; sẽ thử lại ở lần quét tiếp theo")
                            speechInFlight = false
                            flushSpeechQueue()
                        }
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        synchronized(pendingSpeech) {
                            currentAndroidUtterance?.let { spokenFilter.forget(it) }
                            currentAndroidUtterance = null
                            updateTtsStatus("Android TTS lỗi ($errorCode); sẽ thử lại ở lần quét tiếp theo")
                            speechInFlight = false
                            flushSpeechQueue()
                        }
                    }
                })
                synchronized(pendingSpeech) { flushSpeechQueue() }
                updateTtsStatus("Android TTS tiếng Việt đã sẵn sàng")
            } else {
                updateTtsStatus("Thiếu giọng tiếng Việt trong Android TTS")
            }
        } else {
            updateTtsStatus("Không khởi tạo được Android TTS")
        }
    }

    /** Must be called while holding pendingSpeech's monitor. */
    private fun enqueueSpeechLocked(utterance: String) {
        if (pendingSpeech.size < maxPendingSpeech) {
            pendingSpeech.addLast(utterance)
            return
        }
        // Preserve order under a burst of OCR results without allowing unbounded RAM use.
        // Merge overflow into the newest waiting item; never interrupt the sentence in flight.
        val previous = pendingSpeech.removeLast()
        val merged = "$previous $utterance"
        // When the bounded queue is saturated, retain the newest speech context.
        pendingSpeech.addLast(merged.takeLast(maxQueuedUtteranceChars))
    }

    private fun flushSpeechQueue() {
        if (speechInFlight) return
        val line = pendingSpeech.removeFirstOrNull() ?: return
        speechInFlight = true

        if (vieNeuReady) {
            vieNeuSpeechExecutor.execute {
                var error = ""
                try {
                    // Reuse one AudioTrack across all sentences in this reading session.
                    val sink = vieNeuAudioPlayer ?: VieNeuAudioPlayer().also { vieNeuAudioPlayer = it }
                    val framesBefore = sink.submittedFrames()
                    val synthesisStartedAt = System.nanoTime()
                    error = RustTextEngine.speakTts(line, requestedVieNeuVoice ?: "", sink)
                    if (error.isEmpty() && !sink.finishUtteranceAndDrain()) {
                        error = sink.error() ?: "Không phát hết dữ liệu âm thanh VieNeu"
                    }
                    sink.error()?.let { audioError -> if (error.isEmpty()) error = audioError }
                    val synthesisMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - synthesisStartedAt)
                    val audioSeconds = (sink.submittedFrames() - framesBefore).toDouble() / 48_000.0
                    val realTimeFactor = if (audioSeconds > 0.0) synthesisMs / (audioSeconds * 1000.0) else Double.NaN
                    android.util.Log.i(
                        "KyoumaTTS",
                        "VieNeu profile: chars=${line.length}, synthesisMs=$synthesisMs, audioSeconds=${"%.2f".format(Locale.US, audioSeconds)}, rtf=${"%.2f".format(Locale.US, realTimeFactor)}, underruns=${sink.underrunCount()}"
                    )
                } catch (failure: Exception) {
                    error = failure.message ?: "Lỗi phát âm thanh VieNeu"
                }
                mainHandler.post {
                    if (destroyed.get()) return@post
                    synchronized(pendingSpeech) {
                        speechInFlight = false
                        if (error.isNotEmpty()) {
                            vieNeuReady = false
                            vieNeuAudioPlayer?.close()
                            vieNeuAudioPlayer = null
                            pendingSpeech.addFirst(line)
                            updateTtsStatus("VieNeu lỗi; đang chuyển sang Android TTS")
                        }
                        flushSpeechQueue()
                    }
                }
            }
            return
        }

        val engine = tts
        if (!ttsReady || engine == null) {
            pendingSpeech.addFirst(line)
            speechInFlight = false
            return
        }
        // Preserve a bounded one-utterance queue and adapt system TTS speed to backlog.
        val queueDepth = pendingSpeech.size
        val adaptiveRate = when {
            queueDepth >= 6 -> 1.35f
            queueDepth >= 4 -> 1.25f
            queueDepth >= 2 -> 1.12f
            else -> 1.0f
        }
        engine.setSpeechRate(adaptiveRate)
        currentAndroidUtterance = line
        val result = engine.speak(line, TextToSpeech.QUEUE_FLUSH, null, "kyouma-${line.hashCode()}")
        if (result == TextToSpeech.ERROR) {
            currentAndroidUtterance = null
            spokenFilter.forget(line)
            updateTtsStatus("Android TTS từ chối câu đọc; sẽ thử lại ở lần quét tiếp theo")
            speechInFlight = false
            flushSpeechQueue()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Kyouma đọc màn hình", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        val builder = Notification.Builder(this, CHANNEL_ID)
        return builder.setContentTitle("Kyouma LiveSub")
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(message: String) {
        operationStatus = message
        refreshStatusNotification()
    }

    private fun updateOcrStatus(message: String) {
        ocrStatus = "OCR: $message"
        refreshStatusNotification()
    }

    private fun updateTtsStatus(message: String) {
        ttsStatus = "TTS: $message"
        refreshStatusNotification()
    }

    private fun refreshStatusNotification() {
        val message = listOf(operationStatus, ocrStatus, ttsStatus).joinToString(" • ")
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    override fun onDestroy() {
        destroyed.set(true)
        modelInitExecutor.shutdownNow()
        ttsInitExecutor.shutdownNow()
        vieNeuSpeechExecutor.shutdownNow()
        vieNeuAudioPlayer?.close()
        vieNeuAudioPlayer = null
        synchronized(this) {
            ocr?.close()
            ocr = null
        }
        removeSelector()
        removeFloatingControls()
        scanHandler?.removeCallbacksAndMessages(null)
        scanThread?.quitSafely()
        virtualDisplay?.release()
        imageReader?.close()
        projection?.stop()
        synchronized(pendingSpeech) {
            pendingSpeech.clear()
            speechInFlight = false
        }
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
