package com.kyouma.livesubandroid

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/**
 * Plays VieNeu's 48 kHz mono signed-16 PCM chunks without buffering a whole utterance.
 * The native callback blocks only while AudioTrack's bounded stream buffer has room.
 */
class VieNeuAudioPlayer : AutoCloseable, RustTextEngine.PcmChunkCallback {
    private val track: AudioTrack
    @Volatile private var failure: String? = null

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
            .setBufferSizeInBytes((minimum * 2).coerceAtLeast(16 * 1024))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        check(track.state == AudioTrack.STATE_INITIALIZED) { "Không khởi tạo được AudioTrack" }
        track.play()
    }

    override fun onPcmChunk(samples: ShortArray) {
        if (samples.isEmpty() || failure != null) return
        var offset = 0
        while (offset < samples.size) {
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
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
        } catch (_: Exception) { }
        track.release()
    }

    companion object {
        private const val SAMPLE_RATE = 48_000
    }
}
