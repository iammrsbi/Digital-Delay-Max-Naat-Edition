package com.idrish.delaymax

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Streams processed PCM to AudioTrack.
 * Streams short blocking chunks so Android audio drivers reliably consume the PCM.
 * Partial writes are retried until every sample has been accepted by AudioTrack.
 */
class PcmPreviewPlayer(
    sampleRate: Int,
    private val channels: Int,
    private val samples: FloatArray,
    private val preferredOutputDevice: AudioDeviceInfo? = null,
    private val onProgress: (Long) -> Unit = {},
    private val onComplete: () -> Unit = {},
    private val onError: (String) -> Unit = {}
) {
    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    @Volatile private var track: AudioTrack? = null
    @Volatile private var worker: Thread? = null
    private val sampleRateHz = sampleRate

    init {
        require(channels == 1 || channels == 2) { "Only mono or stereo preview is supported" }
        require(samples.isNotEmpty()) { "No decoded audio samples are available" }
        val channelMask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val minBuffer = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        require(minBuffer > 0) { "Audio output is not available on this device" }
        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setChannelMask(channelMask)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val output = AudioTrack.Builder()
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
        check(output.state == AudioTrack.STATE_INITIALIZED) {
            output.release()
            "Audio preview output could not be initialized"
        }
        if (preferredOutputDevice != null && !output.setPreferredDevice(preferredOutputDevice)) {
            output.release()
            throw IllegalStateException("Android could not select the requested audio output device")
        }
        track = output
    }

    fun play() {
        val output = track ?: return
        if (!running.compareAndSet(false, true)) return
        paused.set(false)
        try {
            output.play()
        } catch (error: Exception) {
            running.set(false)
            onError("Playback could not start: ${error.message ?: error.javaClass.simpleName}")
            return
        }
        worker = Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            // Keep writes short so pause/stop can interrupt promptly on vendor audio drivers.
            val block = ShortArray(512)
            var sampleIndex = 0
            var lastProgressAt = 0L
            try {
                while (running.get() && sampleIndex < samples.size) {
                    if (paused.get()) {
                        Thread.sleep(10)
                        continue
                    }
                    val count = minOf(block.size, samples.size - sampleIndex)
                    for (i in 0 until count) {
                        block[i] = (samples[sampleIndex + i].coerceIn(-1f, 1f) * 32767f)
                            .roundToInt().toShort()
                    }
                    var written = 0
                    while (running.get() && !paused.get() && written < count) {
                        // Explicit WRITE_BLOCKING avoids relying on the deprecated overload's
                        // device-dependent transfer behaviour. A zero write is retried; a
                        // negative result is surfaced as a real playback error.
                        val n = output.write(
                            block, written, count - written, AudioTrack.WRITE_BLOCKING
                        )
                        when {
                            n > 0 -> written += n
                            n == 0 -> Thread.sleep(5)
                            paused.get() || !running.get() -> break
                            else -> throw IllegalStateException("Audio output stopped (code $n)")
                        }
                    }
                    sampleIndex += written
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastProgressAt >= 100L) {
                        val playedFrames = output.playbackHeadPosition.toLong() and 0xffffffffL
                        onProgress(playedFrames * 1000L / sampleRateHz)
                        lastProgressAt = now
                    }
                }
                if (running.get() && sampleIndex >= samples.size) {
                    // Wait until the final queued audio has actually left the output buffer.
                    val totalFrames = samples.size / channels
                    while (running.get()) {
                        val playedFrames = output.playbackHeadPosition.toLong() and 0xffffffffL
                        onProgress(playedFrames * 1000L / sampleRateHz)
                        if (playedFrames >= totalFrames) break
                        Thread.sleep(20)
                    }
                    if (running.get()) onComplete()
                }
            } catch (error: Exception) {
                if (running.get()) onError(error.message ?: error.javaClass.simpleName)
            } finally {
                running.set(false)
            }
        }.apply { name = "DDM-File-Preview"; start() }
    }

    fun pause() {
        if (!running.get()) return
        paused.set(true)
        try { track?.pause() } catch (_: Exception) { }
    }

    fun resume() {
        if (!running.get() || !paused.get()) return
        try {
            track?.play()
            paused.set(false)
        } catch (error: Exception) {
            onError("Could not resume preview: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    fun stop() {
        running.set(false)
        paused.set(false)
        try { track?.pause(); track?.flush() } catch (_: Exception) { }
        try { worker?.join(500) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        worker = null
        try { track?.stop(); track?.release() } catch (_: Exception) { }
        track = null
    }
}
