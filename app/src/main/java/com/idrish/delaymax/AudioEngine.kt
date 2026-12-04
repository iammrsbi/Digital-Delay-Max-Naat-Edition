package com.idrish.delaymax

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Live mono microphone engine. Processing order: Mic -> EQ -> Delay -> Reverb -> Speaker.
 * Android audio latency and acoustic feedback depend on the device and route; headphones are
 * strongly recommended when monitoring through a speaker.
 */
class AudioEngine {
    companion object {
        const val SAMPLE_RATE = 48_000
        private const val FRAMES_PER_BLOCK = 256
    }

    val delayProcessor = DelayProcessor(SAMPLE_RATE)
    val reverbProcessor = ReverbProcessor(SAMPLE_RATE)
    val equalizerProcessor = EqualizerProcessor(SAMPLE_RATE)

    private val running = AtomicBoolean(false)
    private var recorder: AudioRecord? = null
    private var player: AudioTrack? = null
    private var worker: Thread? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    @Volatile var inputGain: Float = 1f
        set(value) { field = value.coerceIn(0.1f, 3f) }

    fun setDelay(mode: DelayProcessor.Mode, timeMs: Float, feedback: Float, mix: Float) {
        delayProcessor.mode = mode
        delayProcessor.delayTimeMs = timeMs
        delayProcessor.feedback = feedback
        delayProcessor.mix = mix
    }

    fun setEqualizer(gains: Equalizer) = equalizerProcessor.setGains(gains)

    @Synchronized fun start(context: Context) {
        if (running.get()) return
        val inMin = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val outMin = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (inMin <= 0 || outMin <= 0) return

        val bufferBytes = maxOf(inMin, outMin, FRAMES_PER_BLOCK * 2) * 2
        val formatIn = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val formatOut = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()

        val input = try {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(formatIn).setBufferSizeInBytes(bufferBytes).build()
        } catch (_: Exception) { return }
        val output = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                )
                .setAudioFormat(formatOut).setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM).build()
        } catch (_: Exception) {
            input.release()
            return
        }

        if (input.state != AudioRecord.STATE_INITIALIZED || output.state != AudioTrack.STATE_INITIALIZED) {
            input.release()
            output.release()
            return
        }

        recorder = input
        player = output
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(input.audioSessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(input.audioSessionId)?.apply { enabled = true }
            }
            input.startRecording()
            output.play()
            running.set(true)
        } catch (_: Exception) {
            running.set(false)
            releaseAudioObjects()
            return
        }

        worker = Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val pcm = ShortArray(FRAMES_PER_BLOCK)
            while (running.get()) {
                val count = try {
                    input.read(pcm, 0, pcm.size, AudioRecord.READ_BLOCKING)
                } catch (_: Exception) { -1 }
                if (count <= 0) {
                    if (count < 0) running.set(false)
                    continue
                }
                for (i in 0 until count) {
                    var sample = pcm[i] / 32768f
                    sample = (sample * inputGain).coerceIn(-1f, 1f)
                    sample = equalizerProcessor.process(sample)
                    val delayed = delayProcessor.process(sample)
                    val processed = reverbProcessor.process(delayed)
                    pcm[i] = (processed.coerceIn(-1f, 1f) * 32767f).roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                var offset = 0
                while (offset < count && running.get()) {
                    val written = try {
                        output.write(pcm, offset, count - offset, AudioTrack.WRITE_BLOCKING)
                    } catch (_: Exception) { -1 }
                    if (written <= 0) { running.set(false); break }
                    offset += written
                }
            }
        }.apply { name = "DDM-DSP-Audio"; start() }
    }

    @Synchronized fun stop() {
        running.set(false)
        try { recorder?.stop() } catch (_: Exception) { }
        try { worker?.join(500) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        worker = null
        releaseAudioObjects()
        delayProcessor.reset()
        reverbProcessor.reset()
        equalizerProcessor.reset()
    }

    private fun releaseAudioObjects() {
        try { echoCanceler?.release() } catch (_: Exception) { }
        try { noiseSuppressor?.release() } catch (_: Exception) { }
        echoCanceler = null
        noiseSuppressor = null
        try { player?.pause(); player?.flush(); player?.stop() } catch (_: Exception) { }
        try { recorder?.release() } catch (_: Exception) { }
        try { player?.release() } catch (_: Exception) { }
        recorder = null
        player = null
    }

    fun release() = stop()
}
