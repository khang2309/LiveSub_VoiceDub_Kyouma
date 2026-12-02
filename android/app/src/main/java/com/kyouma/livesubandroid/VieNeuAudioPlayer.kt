package com.kyouma.livesubandroid

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import android.os.Process

/**
 * One persistent AudioTrack for the lifetime of the screen-reading session.
 * JNI only enqueues PCM; a dedicated writer thread performs blocking AudioTrack writes.
 */
class VieNeuAudioPlayer : AutoCloseable, RustTextEngine.PcmChunkCallback {
    private val track: AudioTrack
    private val queue = LinkedBlockingQueue<ShortArray>(32)
    private val closing = AtomicBoolean(false)
    private val pendingChunks = AtomicInteger(0)
    private val writtenFrames = AtomicLong(0)
    private val drainMonitor = Object()
    @Volatile private var failure: String? = null
    @Volatile private var finishCurrentUtterance = false
    @Volatile private var hasStartedPlayback = false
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
            // Keep a larger native playback buffer to tolerate Android scheduling jitter.
            .setBufferSizeInBytes((minimum * 6).coerceAtLeast(64 * 1024))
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
        // JNI creates a fresh ShortArray for every callback; retaining this managed array is safe.
        // Avoid a second full PCM copy on the audio hot path.
        val copy = samples
        try {
            while (!closing.get() && failure == null) {
                pendingChunks.incrementAndGet()
                if (queue.offer(copy, 200, TimeUnit.MILLISECONDS)) {
                    synchronized(drainMonitor) { drainMonitor.notifyAll() }
                    return
                }
                pendingChunks.decrementAndGet()
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            failure = "Luồng nhận PCM bị gián đoạn"
            synchronized(drainMonitor) { drainMonitor.notifyAll() }
        }
    }

    /**
     * Called when one utterance has finished generating.
     * Wait only until its PCM has been submitted to AudioTrack, not until it
     * has physically finished playing. This lets the next utterance synthesize
     * while the current utterance is still playing from AudioTrack's buffer.
     */
    fun finishUtteranceAndDrain(timeoutMs: Long = 120_000): Boolean {
        finishCurrentUtterance = true
        synchronized(drainMonitor) { drainMonitor.notifyAll() }
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        synchronized(drainMonitor) {
            while (pendingChunks.get() > 0 && failure == null && !closing.get()) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0) {
                    failure = "Hết thời gian chờ đưa PCM vào bộ phát"
                    break
                }
                TimeUnit.NANOSECONDS.timedWait(
                    drainMonitor,
                    minOf(remaining, TimeUnit.MILLISECONDS.toNanos(10))
                )
            }
        }
        finishCurrentUtterance = false
        return pendingChunks.get() == 0 && failure == null
    }

    private fun writeQueuedAudio() {
        val prebuffer = ArrayList<ShortArray>(4)
        var bufferedSamples = 0
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            while (!closing.get() || queue.isNotEmpty() || pendingChunks.get() > 0) {
                val chunk = queue.poll(30, TimeUnit.MILLISECONDS)
                if (chunk == null) {
                    if (!hasStartedPlayback && prebuffer.isNotEmpty() && finishCurrentUtterance) {
                        startAndFlush(prebuffer)
                        prebuffer.clear()
                        bufferedSamples = 0
                    }
                    continue
                }
                if (!hasStartedPlayback) {
                    prebuffer.add(chunk)
                    bufferedSamples += chunk.size
                    if (bufferedSamples >= PREBUFFER_SAMPLES || finishCurrentUtterance) {
                        startAndFlush(prebuffer)
                        prebuffer.clear()
                        bufferedSamples = 0
                    }
                } else {
                    writeFully(chunk)
                    completeChunk()
                }
            }
            if (!hasStartedPlayback && prebuffer.isNotEmpty()) {
                startAndFlush(prebuffer)
            }
        } catch (error: Exception) {
            failure = error.message ?: "Lỗi ghi âm thanh PCM"
            synchronized(drainMonitor) { drainMonitor.notifyAll() }
        }
    }

    private fun startAndFlush(chunks: List<ShortArray>) {
        if (!hasStartedPlayback) {
            track.play()
            hasStartedPlayback = true
        }
        chunks.forEach {
            writeFully(it)
            completeChunk()
        }
    }

    // Standalone audition only: live sentence chaining must not wait for speaker playback.
    fun awaitPlaybackComplete(timeoutMs: Long = 120_000): Boolean {
        val targetFrames = writtenFrames.get()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (!closing.get() && failure == null &&
            java.lang.Integer.toUnsignedLong(track.playbackHeadPosition) < targetFrames) {
            if (System.nanoTime() >= deadline) return false
            try {
                Thread.sleep(5)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return failure == null &&
            java.lang.Integer.toUnsignedLong(track.playbackHeadPosition) >= targetFrames
    }

    private fun writeFully(samples: ShortArray) {
        var offset = 0
        while (offset < samples.size && failure == null && !closing.get()) {
            val written = track.write(samples, offset, samples.size - offset, AudioTrack.WRITE_BLOCKING)
            if (written <= 0) {
                failure = "AudioTrack ghi PCM thất bại: $written"
                return
            }
            offset += written
            writtenFrames.addAndGet(written.toLong())
        }
    }

    private fun completeChunk() {
        pendingChunks.decrementAndGet()
        synchronized(drainMonitor) { drainMonitor.notifyAll() }
    }

    /** Diagnostic counters for measuring synthesis throughput and AudioTrack underruns. */
    fun submittedFrames(): Long = writtenFrames.get()

    fun underrunCount(): Int = try {
        if (android.os.Build.VERSION.SDK_INT >= 24) track.underrunCount else -1
    } catch (_: Exception) { -1 }

    fun error(): String? = failure

    override fun close() {
        if (!closing.compareAndSet(false, true)) return
        synchronized(drainMonitor) { drainMonitor.notifyAll() }

        // Stop the native sink first so a blocking writer can return promptly.
        // Never wait 15 seconds on Android's main thread when the user stops a scan.
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
        } catch (_: Exception) { }
        writer.interrupt()
        try {
            writer.join(500)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        track.release()
    }

    companion object {
        private const val SAMPLE_RATE = 48_000
        // Start after a short 83 ms cushion, then play each arriving chunk immediately.
        private const val PREBUFFER_SAMPLES = SAMPLE_RATE / 12
    }
}
