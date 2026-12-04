package com.idrish.delaymax

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/** Streams processed PCM to AudioTrack without loading the entire song into a static track buffer. */
class PcmPreviewPlayer(
    sampleRate: Int,
    private val channels: Int,
    private val samples: FloatArray
) {
    private val running = AtomicBoolean(false)
    private var track: AudioTrack? = null
    private var worker: Thread? = null

    init {
        require(channels == 1 || channels == 2)
        val channelMask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val minBuffer = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        require(minBuffer > 0) { "Audio output is not available" }
        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setChannelMask(channelMask)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuffer * 2, 16_384))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        check(track?.state == AudioTrack.STATE_INITIALIZED) { "Audio preview could not start" }
    }

    fun play() {
        val output = track ?: return
        if (!running.compareAndSet(false, true)) return
        output.play()
        worker = Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val block = ShortArray(2048)
            var sampleIndex = 0
            while (running.get() && sampleIndex < samples.size) {
                val count = minOf(block.size, samples.size - sampleIndex)
                for (i in 0 until count) {
                    block[i] = (samples[sampleIndex + i].coerceIn(-1f, 1f) * 32767f)
                        .roundToInt().toShort()
                }
                var written = 0
                while (written < count && running.get()) {
                    val n = output.write(block, written, count - written, AudioTrack.WRITE_BLOCKING)
                    if (n <= 0) {
                        running.set(false)
                        break
                    }
                    written += n
                }
                sampleIndex += count
            }
            running.set(false)
        }.apply { name = "DDM-File-Preview"; start() }
    }

    fun stop() {
        running.set(false)
        try { track?.pause(); track?.flush() } catch (_: Exception) { }
        try { worker?.join(300) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        worker = null
        try { track?.stop(); track?.release() } catch (_: Exception) { }
        track = null
    }
}
