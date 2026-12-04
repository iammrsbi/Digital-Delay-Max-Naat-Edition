package com.idrish.delaymax

import android.content.Context
import android.media.*
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean

/** Initial low-latency-oriented PCM pass-through scaffold; DSP is connected in the next milestone. */
class AudioEngine {
    private val running = AtomicBoolean(false)
    private var recorder: AudioRecord? = null
    private var player: AudioTrack? = null
    private var worker: Thread? = null

    fun start(context: Context) {
        if (running.get()) return
        val rate = 48_000
        val inMin = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val outMin = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (inMin <= 0 || outMin <= 0) return
        val bytes = maxOf(inMin, outMin, 4096) * 2
        val input = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(bytes).build()
        val output = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(bytes).setTransferMode(AudioTrack.MODE_STREAM).build()
        if (input.state != AudioRecord.STATE_INITIALIZED || output.state != AudioTrack.STATE_INITIALIZED) {
            input.release(); output.release(); return
        }
        recorder = input; player = output; running.set(true)
        try { input.startRecording(); output.play() } catch (_: IllegalStateException) { stop(); return }
        worker = Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val buffer = ShortArray(512)
            while (running.get()) {
                val count = input.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                if (count > 0 && running.get()) output.write(buffer, 0, count, AudioTrack.WRITE_BLOCKING)
            }
        }.apply { name = "DDM-AudioThread"; start() }
    }
    fun stop() {
        running.set(false)
        try { recorder?.stop() } catch (_: Exception) { }
        try { player?.pause(); player?.flush(); player?.stop() } catch (_: Exception) { }
        worker?.join(300)
        worker = null
        recorder?.release(); player?.release()
        recorder = null; player = null
    }
    fun release() = stop()
}
