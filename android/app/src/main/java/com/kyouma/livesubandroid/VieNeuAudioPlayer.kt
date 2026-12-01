package com.kyouma.livesubandroid

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Decouples VieNeu's JNI synthesis callback from AudioTrack writes.
 * A short bounded PCM pre-buffer absorbs uneven inference callback timing.
 */
class VieNeuAudioPlayer : AutoCloseable, RustTextEngine.PcmChunkCallback {
    private val track: AudioTrack
    private val queue = LinkedBlockingQueue<ShortArray>(24)
    private val closing = AtomicBoolean(false)
    @Volatile private var failure: String? = null
    private val writer: Thread

    init {
        val minimum = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        require(minimum > 0) { "Thiết bị không hỗ trợ AudioTrack 48 kHz mono" }
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes((minimum * 4).coerceAtLeast(32 * 1024))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        check(track.state == AudioTrack.STATE_INITIALIZED) { "Không khởi tạo được AudioTrack" }

        writer = Thread({ writeQueuedAudio() }, "KyoumaVieNeuAudio").apply {
            isDaemon = true
            start()
        }
    }

    override fun onPcmChunk(samples: ShortArray) {
        if (samples.isEmpty() || failure != null || closing.get()) return
        try {
            // Copy because the native engine may reuse its JNI buffer after callback returns.
            val copy = samples.copyOf()
            while (!closing.get() && failure == null) {
                if (queue.offer(copy, 250, TimeUnit.MILLISECONDS)) return
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            failure = "Luồng nhận PCM bị gián đoạn"
        }
    }

    private fun writeQueuedAudio() {
        val prebuffer = ArrayList<ShortArray>(4)
        var bufferedSamples = 0
        var started = false
        try {
            while (!closing.get() || queue.isNotEmpty()) {
                val chunk = queue.poll(40, TimeUnit.MILLISECONDS) ?: continue
                if (!started) {
                    prebuffer.add(chunk)
                    bufferedSamples += chunk.size
                    // Hold roughly 125 ms before playback to smooth irregular model callbacks.
                    if (bufferedSamples < PREBUFFER_SAMPLES && !closing.get()) continue
                    track.play()
                    started = true
                    for (buffered in prebuffer) writeFully(buffered)
                    prebuffer.clear()
                } else {
                    writeFully(chunk)
                }
            }
            if (!started && prebuffer.isNotEmpty()) {
                track.play()
                prebuffer.forEach(::writeFully)
            }
        } catch (error: Exception) {
            failure = error.message ?: "Lỗi ghi âm thanh PCM"
        }
    }

    private fun writeFully(samples: ShortArray) {
        var offset = 0
        while (offset < samples.size && failure == null) {
            val written = track.write(samples, offset, samples.size - offset, AudioTrack.WRITE_BLOCKING)
            if (written <= 0) {
                failure = "AudioTrack ghi PCM thất bại: $written"
                return
            }
            offset += written
        }
    }

    fun error(): String? = failure

    override fun close() {
        closing.set(true)
        try {
            writer.join(15_000)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        if (writer.isAlive) {
            writer.interrupt()
            try { track.pause() } catch (_: Exception) { }
            try { track.flush() } catch (_: Exception) { }
        }
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
        } catch (_: Exception) { }
        track.release()
    }

    companion object {
        private const val SAMPLE_RATE = 48_000
        private const val PREBUFFER_SAMPLES = SAMPLE_RATE / 8
    }
}
