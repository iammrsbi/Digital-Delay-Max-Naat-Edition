package com.idrish.delaymax

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Mono microphone input with stereo output.
 * Signal path: Mic -> Dynamics -> EQ -> Dual Delay -> Ping Pong -> Hall Reverb -> Master Gain/Limiter -> Output.
 * Actual latency and available input effects vary by Android device and audio route.
 */
class AudioEngine {
    companion object {
        const val SAMPLE_RATE = 48_000
        private const val FRAMES_PER_BLOCK = 256
    }

    val delayProcessor = DelayProcessor(SAMPLE_RATE)
    val pingPongProcessor = DelayProcessor(SAMPLE_RATE)
    val reverbProcessor = ReverbProcessor(SAMPLE_RATE)
    private val rightReverbProcessor = ReverbProcessor(SAMPLE_RATE)
    val equalizerProcessor = EqualizerProcessor(SAMPLE_RATE)
    val dynamicsProcessor = DynamicsProcessor()

    init {
        delayProcessor.mode = DelayProcessor.Mode.DUAL
        delayProcessor.leftDelayTimeMs = 320f
        delayProcessor.rightDelayTimeMs = 450f
        delayProcessor.feedback = 0.35f
        delayProcessor.mix = 0.40f
        pingPongProcessor.mode = DelayProcessor.Mode.PING_PONG
        pingPongProcessor.delayTimeMs = 380f
        pingPongProcessor.feedback = 0.30f
        pingPongProcessor.mix = 0.40f
        reverbProcessor.roomSize = 0.75f
        rightReverbProcessor.roomSize = 0.75f
        reverbProcessor.mix = 0.30f
        rightReverbProcessor.mix = 0.30f
        reverbProcessor.decaySeconds = 2.8f
        rightReverbProcessor.decaySeconds = 2.8f
    }

    private val running = AtomicBoolean(false)
    private var recorder: AudioRecord? = null
    private var player: AudioTrack? = null
    private var worker: Thread? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    @Volatile var inputGain: Float = 1f
        set(value) { field = value.coerceIn(0.1f, 3f) }

    @Volatile var outputRoute: String = "SPEAKER"

    @Volatile var outputGain: Float = 2.0f
        set(value) { field = value.coerceIn(0.5f, 3.0f) }

    @Volatile var outputPeak: Float = 0f
        private set
    @Volatile private var effectsBypassed: Boolean = false

    fun setBypass(enabled: Boolean) { effectsBypassed = enabled }

    fun beginHoldRecording(periodMs: Float) {
        pingPongProcessor.mode = DelayProcessor.Mode.HOLD
        pingPongProcessor.beginHoldRecording(periodMs)
    }

    fun isHoldReady(): Boolean = pingPongProcessor.isHoldReady()

    fun setHold(enabled: Boolean) { pingPongProcessor.setHold(enabled) }

    fun stopHoldRecording() { pingPongProcessor.stopHoldRecording() }

    fun setPedalMode(modeName: String) {
        pingPongProcessor.mode = when (modeName) {
            "Modulate" -> DelayProcessor.Mode.MODULATE
            "Analog" -> DelayProcessor.Mode.ANALOG
            "HOLD" -> DelayProcessor.Mode.HOLD
            else -> DelayProcessor.Mode.PING_PONG
        }
    }


    @Volatile var noiseSuppressorEnabled: Boolean = false
        set(value) {
            field = value
            try { noiseSuppressor?.enabled = value } catch (_: Exception) { }
        }

    fun setCompressor(enabled: Boolean, amount: Float) {
        dynamicsProcessor.compressorEnabled = enabled
        dynamicsProcessor.compressorAmount = amount
    }

    fun setNoiseReduction(amount: Float) {
        dynamicsProcessor.noiseReduction = amount
    }

    fun setReverb(roomSize: Float, mix: Float, decay: Float = reverbProcessor.decay) {
        reverbProcessor.roomSize = roomSize
        rightReverbProcessor.roomSize = roomSize
        reverbProcessor.mix = mix
        rightReverbProcessor.mix = mix
        reverbProcessor.decay = decay
        rightReverbProcessor.decay = decay
    }

    fun setDualDelay(leftMs: Float, rightMs: Float, feedback: Float = 0.35f, mix: Float = 0.40f) {
        delayProcessor.mode = DelayProcessor.Mode.DUAL
        delayProcessor.leftDelayTimeMs = leftMs
        delayProcessor.rightDelayTimeMs = rightMs
        delayProcessor.feedback = feedback
        delayProcessor.mix = mix
    }

    fun setPingPong(delayMs: Float, feedback: Float, mix: Float) {
        pingPongProcessor.mode = DelayProcessor.Mode.PING_PONG
        pingPongProcessor.delayTimeMs = delayMs
        pingPongProcessor.feedback = feedback
        pingPongProcessor.mix = mix
    }

    fun setHallReverb(roomSize: Float, wetMix: Float, decaySeconds: Float) {
        reverbProcessor.roomSize = roomSize
        rightReverbProcessor.roomSize = roomSize
        reverbProcessor.mix = wetMix
        rightReverbProcessor.mix = wetMix
        reverbProcessor.decaySeconds = decaySeconds
        rightReverbProcessor.decaySeconds = decaySeconds
    }

    fun setDelay(mode: DelayProcessor.Mode, timeMs: Float, feedback: Float, mix: Float) {
        delayProcessor.mode = mode
        delayProcessor.delayTimeMs = timeMs
        delayProcessor.feedback = feedback
        delayProcessor.mix = mix
    }

    fun setEqualizer(gains: Equalizer) = equalizerProcessor.setGains(gains)

    fun applyPreset(preset: VocalPreset) {
        pingPongProcessor.mode = DelayProcessor.Mode.PING_PONG
        pingPongProcessor.delayTimeMs = preset.delayMs
        pingPongProcessor.feedback = preset.feedback
        pingPongProcessor.mix = preset.echoLevel
        reverbProcessor.mix = preset.reverbMix
        rightReverbProcessor.mix = preset.reverbMix
        reverbProcessor.decay = preset.reverbDecay
        rightReverbProcessor.decay = preset.reverbDecay
        preset.roomPreset?.let {
            reverbProcessor.applyPreset(it)
            rightReverbProcessor.applyPreset(it)
            // Preserve the exact preset mix after applying room defaults.
            reverbProcessor.mix = preset.reverbMix
            rightReverbProcessor.mix = preset.reverbMix
            reverbProcessor.decay = preset.reverbDecay
            rightReverbProcessor.decay = preset.reverbDecay
        }
        equalizerProcessor.setGains(preset.equalizer)
    }

    @Synchronized fun start(context: Context) {
        if (running.get()) return
        val inputMin = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val outputMin = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (inputMin <= 0 || outputMin <= 0) return

        val inputBytes = maxOf(inputMin, FRAMES_PER_BLOCK * 2) * 2
        val outputBytes = maxOf(outputMin, FRAMES_PER_BLOCK * 4) * 2
        val inputFormat = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val outputFormat = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()

        val input = try {
            // Prefer a clean/unprocessed mic path so Android voice-call processing does not
            // pump or smear the intentional delay/reverb. Fall back for devices that reject it.
            val preferredSource = if (android.os.Build.VERSION.SDK_INT >= 24)
                MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.MIC
            try {
                AudioRecord.Builder().setAudioSource(preferredSource)
                    .setAudioFormat(inputFormat).setBufferSizeInBytes(inputBytes).build()
            } catch (_: Exception) {
                AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(inputFormat).setBufferSizeInBytes(inputBytes).build()
            }
        } catch (_: Exception) { return }

        val output = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                )
                .setAudioFormat(outputFormat).setBufferSizeInBytes(outputBytes)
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
            // Always prefer the phone's built-in microphone, even when a Bluetooth
            // headset is connected for output.
            val builtInMic = (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
                .getDevices(AudioManager.GET_DEVICES_INPUTS)
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            if (builtInMic != null) input.setPreferredDevice(builtInMic)

            // Route only playback. Bluetooth is output-only; microphone stays on the phone.
            val outputDevices = (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
                .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val requestedOutput = if (outputRoute == "BLUETOOTH") {
                outputDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (android.os.Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
                }
            } else {
                outputDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            }
            requestedOutput?.let { output.setPreferredDevice(it) }
            // Do not force hardware AEC: it can cancel the app's own delay/reverb return.
            // Noise suppression remains user-toggleable and defaults OFF for a natural vocal tone.
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(input.audioSessionId)?.apply { enabled = noiseSuppressorEnabled }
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
            val inputPcm = ShortArray(FRAMES_PER_BLOCK)
            val outputPcm = ShortArray(FRAMES_PER_BLOCK * 2)
            val stereo = FloatArray(2)
            val pingPong = FloatArray(2)
            while (running.get()) {
                val count = try {
                    input.read(inputPcm, 0, inputPcm.size, AudioRecord.READ_BLOCKING)
                } catch (_: Exception) { -1 }
                if (count <= 0) {
                    if (count < 0) running.set(false)
                    continue
                }

                for (i in 0 until count) {
                    var sample = inputPcm[i] / 32768f
                    sample = (sample * inputGain).coerceIn(-1f, 1f)
                    sample = dynamicsProcessor.process(sample)
                    sample = equalizerProcessor.process(sample)
                    delayProcessor.processStereo(sample, sample, stereo)
                    pingPongProcessor.processStereo(stereo[0], stereo[1], pingPong)
                    val left = if (effectsBypassed) softLimit(sample * outputGain) else softLimit(reverbProcessor.process(pingPong[0]) * outputGain)
                    val right = if (effectsBypassed) softLimit(sample * outputGain) else softLimit(rightReverbProcessor.process(pingPong[1]) * outputGain)
                    val peak = maxOf(abs(left), abs(right))
                    outputPeak = maxOf(outputPeak * 0.92f, peak)
                    outputPcm[i * 2] = toPcm16(left)
                    outputPcm[i * 2 + 1] = toPcm16(right)
                }

                var offsetFrames = 0
                while (offsetFrames < count && running.get()) {
                    val writtenSamples = try {
                        output.write(
                            outputPcm, offsetFrames * 2, (count - offsetFrames) * 2,
                            AudioTrack.WRITE_BLOCKING
                        )
                    } catch (_: Exception) { -1 }
                    if (writtenSamples <= 0) {
                        running.set(false)
                        break
                    }
                    offsetFrames += writtenSamples / 2
                }
            }
        }.apply { name = "DDM-DSP-Audio"; start() }
    }

    /** Soft-knee ceiling limits overloads while allowing the master gain to lift quiet output. */
    private fun softLimit(sample: Float): Float {
        val magnitude = abs(sample)
        if (magnitude <= 0.88f) return sample
        val limited = 0.88f + 0.12f * (1f - kotlin.math.exp(-((magnitude - 0.88f) / 0.12f)))
        return (if (sample < 0f) -limited else limited).coerceIn(-0.999f, 0.999f)
    }

    private fun toPcm16(sample: Float): Short =
        (sample.coerceIn(-1f, 1f) * 32767f).roundToInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    @Synchronized fun stop() {
        running.set(false)
        try { recorder?.stop() } catch (_: Exception) { }
        try { worker?.join(500) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        worker = null
        releaseAudioObjects()
        delayProcessor.reset()
        pingPongProcessor.reset()
        reverbProcessor.reset()
        rightReverbProcessor.reset()
        equalizerProcessor.reset()
        dynamicsProcessor.reset()
        outputPeak = 0f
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
