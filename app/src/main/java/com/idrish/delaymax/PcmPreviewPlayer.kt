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
    private val samples: FloatArray,
    private val onDiagnostic: (String) -> Unit = {}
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
        onDiagnostic("AudioTrack init state=${track?.state} (1=INITIALIZED), sampleRate=$sampleRate, channels=$channels, session=${track?.audioSessionId}")
    }

    fun play() {
        val output = track ?: return
        if (!running.compareAndSet(false, true)) return
        try {
            output.play()
            onDiagnostic("AudioTrack.play() called; state=${output.state}, playState=${output.playState} (3=PLAYING)")
        } catch (error: Exception) {
            running.set(false)
            onDiagnostic("AudioTrack.play() EXCEPTION: ${error.javaClass.simpleName}: ${error.message}")
            return
        }
        worker = Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val block = ShortArray(2048)
            var sampleIndex = 0
            var writeCalls = 0
            var lastWriteReturn = 0
            while (running.get() && sampleIndex < samples.size) {
                val count = minOf(block.size, samples.size - sampleIndex)
                for (i in 0 until count) {
                    block[i] = (samples[sampleIndex + i].coerceIn(-1f, 1f) * 32767f)
                        .roundToInt().toShort()
                }
                var written = 0
                while (written < count && running.get()) {
                    val n = try {
                        output.write(block, written, count - written, AudioTrack.WRITE_BLOCKING)
                    } catch (error: Exception) {
                        onDiagnostic("AudioTrack.write() EXCEPTION: ${error.javaClass.simpleName}: ${error.message}")
                        running.set(false)
                        break
                    }
                    writeCalls++
                    lastWriteReturn = n
                    if (writeCalls == 1) onDiagnostic("AudioTrack.write() first return=$n; state=${output.state}; playState=${output.playState}")
                    if (n <= 0) {
                        onDiagnostic("PLAYBACK ERROR: AudioTrack.write() returned $n; writes=$writeCalls; offset=$sampleIndex/${samples.size}")
                        running.set(false)
                        break
                    }
                    written += n
                }
                sampleIndex += count
            }
            running.set(false)
            onDiagnostic("Preview worker finished; writes=$writeCalls; lastWriteReturn=$lastWriteReturn; AudioTrack state=${output.state}; playState=${output.playState}; playbackHead=${output.playbackHeadPosition}; samplesSent=$sampleIndex/${samples.size}")
        }.apply { name = "DDM-File-Preview"; start() }
    }

    fun pause() {
        try { track?.pause() } catch (_: Exception) { }
    }

    fun resume() {
        try {
            if (track?.state == AudioTrack.STATE_INITIALIZED) track?.play()
        } catch (_: Exception) { }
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
