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
        delayProcessor.feedback = 0f
        delayProcessor.mix = 0f
        pingPongProcessor.mode = DelayProcessor.Mode.PING_PONG
        pingPongProcessor.delayTimeMs = 380f
        pingPongProcessor.feedback = 0.15f
        pingPongProcessor.mix = 0.20f
        reverbProcessor.roomSize = 0.75f
        rightReverbProcessor.roomSize = 0.75f
        reverbProcessor.mix = 0.16f
        rightReverbProcessor.mix = 0.16f
        reverbProcessor.decaySeconds = 2.8f
        rightReverbProcessor.decaySeconds = 2.8f
    }

    private val running = AtomicBoolean(false)
    private var recorder: AudioRecord? = null
    private var player: AudioTrack? = null
    private var worker: Thread? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var activeAudioManager: AudioManager? = null
    private var previousAudioMode: Int? = null

    @Volatile var inputGain: Float = 1f
        set(value) { field = value.coerceIn(0.1f, 3f) }

    @Volatile var outputRoute: String = "SPEAKER"

    /** Conservative live-monitor gain; speaker playback is additionally attenuated. */
    @Volatile var outputGain: Float = 0.40f
        set(value) { field = value.coerceIn(0.1f, 1.0f) }

    @Volatile var outputPeak: Float = 0f
        private set
    @Volatile var lastStartError: String? = null
        private set
    val isRunning: Boolean get() = running.get()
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


    @Volatile var noiseSuppressorEnabled: Boolean = true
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

    @Synchronized fun start(context: Context): Boolean {
        if (running.get()) return true
        lastStartError = null
        val inputMin = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val outputMin = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (inputMin <= 0 || outputMin <= 0) {
            lastStartError = "This phone does not support the required 48 kHz audio input/output."
            return false
        }

        val inputBytes = maxOf(inputMin, FRAMES_PER_BLOCK * 2) * 2
        val outputBytes = maxOf(outputMin, FRAMES_PER_BLOCK * 4) * 2
        val inputFormat = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val outputFormat = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()

        val input = try {
            // Use the handset microphone's normal capture path for full-band voice.
            // Hardware AEC/NS are attached explicitly below when the device supports them.
            AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(inputFormat).setBufferSizeInBytes(inputBytes).build()
        } catch (error: Exception) {
            lastStartError = "Phone microphone could not be opened: ${error.message ?: "device busy"}"
            return false
        }

        val output = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                )
                .setAudioFormat(outputFormat).setBufferSizeInBytes(outputBytes)
                .setTransferMode(AudioTrack.MODE_STREAM).build()
        } catch (error: Exception) {
            input.release()
            lastStartError = "Audio output could not be opened: ${error.message ?: "device unavailable"}"
            return false
        }

        if (input.state != AudioRecord.STATE_INITIALIZED || output.state != AudioTrack.STATE_INITIALIZED) {
            input.release()
            output.release()
            lastStartError = "Android could not initialize the microphone or speaker audio stream."
            return false
        }

        recorder = input
        player = output
        try {
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            activeAudioManager = manager
            previousAudioMode = manager.mode
            manager.mode = AudioManager.MODE_IN_COMMUNICATION
            // Always prefer the phone's built-in microphone, even when a Bluetooth
            // headset is connected for output.
            val builtInMic = manager
                .getDevices(AudioManager.GET_DEVICES_INPUTS)
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            if (builtInMic != null && !input.setPreferredDevice(builtInMic)) {
                throw IllegalStateException("Android could not select the built-in phone microphone")
            }

            // Route only playback. Bluetooth is output-only; microphone stays on the phone.
            val outputDevices = manager
                .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val requestedOutput = if (outputRoute == "BLUETOOTH") {
                outputDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (android.os.Build.VERSION.SDK_INT >= 31 && (
                        it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    ))
                }
            } else {
                outputDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            }
            if (outputRoute == "BLUETOOTH" && requestedOutput == null) {
                throw IllegalStateException("No supported Bluetooth audio output is connected")
            }
            if (requestedOutput != null && !output.setPreferredDevice(requestedOutput)) {
                throw IllegalStateException("Android could not select the requested audio output")
            }
            // Protect the built-in mic from speaker-to-mic acoustic feedback where supported.
            // AEC may reduce some room-return from the speaker; Bluetooth output avoids this path.
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(input.audioSessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(input.audioSessionId)?.apply { enabled = noiseSuppressorEnabled }
            }
            input.startRecording()
            output.setVolume(1.0f)
            output.play()
            running.set(true)
        } catch (error: Exception) {
            running.set(false)
            lastStartError = "Live audio could not start: ${error.message ?: error.javaClass.simpleName}"
            releaseAudioObjects()
            return false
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
                    if (count < 0) {
                        lastStartError = "Microphone input stream stopped (AudioRecord error $count)."
                        running.set(false)
                    }
                    continue
                }

                for (i in 0 until count) {
                    val rawMic = (inputPcm[i] / 32768f * inputGain).coerceIn(-1f, 1f)
                    // Keep acoustic speaker monitoring below unity. Bluetooth output does not
                    // feed directly back into the handset mic in the normal use case.
                    val routeSafeGain = if (outputRoute == "SPEAKER") outputGain.coerceAtMost(0.55f) else outputGain
                    val left: Float
                    val right: Float
                    if (effectsBypassed) {
                        // True pedal bypass: no compressor, EQ, delay, reverb or noise gate.
                        left = softLimit(rawMic * routeSafeGain)
                        right = left
                    } else {
                        var sample = dynamicsProcessor.process(rawMic)
                        sample = equalizerProcessor.process(sample)
                        delayProcessor.processStereo(sample, sample, stereo)
                        pingPongProcessor.processStereo(stereo[0], stereo[1], pingPong)
                        left = softLimit(reverbProcessor.process(pingPong[0]) * routeSafeGain)
                        right = softLimit(rightReverbProcessor.process(pingPong[1]) * routeSafeGain)
                    }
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
                        lastStartError = "Speaker output stream stopped (AudioTrack error $writtenSamples)."
                        running.set(false)
                        break
                    }
                    offsetFrames += writtenSamples / 2
                }
            }
        }.apply { name = "DDM-DSP-Audio"; start() }
        return true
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
        try {
            previousAudioMode?.let { activeAudioManager?.mode = it }
        } catch (_: Exception) { }
        previousAudioMode = null
        activeAudioManager = null
    }

    fun release() = stop()
}
