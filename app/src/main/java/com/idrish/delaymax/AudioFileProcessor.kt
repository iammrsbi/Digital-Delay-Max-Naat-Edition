package com.idrish.delaymax

import android.content.ContentResolver
import android.net.Uri
import io.github.yuroyami.kiteaudio.codec.AudioKodec
import io.github.yuroyami.kiteaudio.codec.EncodeTarget
import io.github.yuroyami.kiteaudio.core.AudioFormat
import java.io.IOException

data class ProcessedAudio(
    val format: AudioFormat,
    val samples: FloatArray,
    val durationSeconds: Double
)

/**
 * Offline file effects. Decodes to Float32 PCM, applies the same delay/reverb/EQ/dynamics
 * DSP classes used by the live engine, then encodes a real WAV or MP3 bitstream.
 */
object AudioFileProcessor {
    private const val MAX_INPUT_BYTES = 64 * 1024 * 1024

    fun decodeAndProcess(
        resolver: ContentResolver,
        uri: Uri,
        delayMs: Float,
        feedback: Float,
        echoMix: Float,
        reverbSize: Float,
        reverbMix: Float,
        reverbDecay: Float,
        equalizer: Equalizer,
        compressorEnabled: Boolean,
        compressorAmount: Float,
        noiseReduction: Float,
        outputGain: Float
    ): ProcessedAudio {
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_INPUT_BYTES) throw IOException("Audio file is larger than 64 MB")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: throw IOException("Unable to read selected audio file")

        val decoded = AudioKodec.decode(bytes)
        val format = decoded.format
        val channels = format.channels
        if (channels !in 1..2) throw IOException("Please choose a mono or stereo audio file")
        if (decoded.frames <= 0) throw IOException("The selected audio file contains no audio")

        val delay = DelayProcessor(format.sampleRate).apply {
            mode = DelayProcessor.Mode.SINGLE
            delayTimeMs = delayMs
            feedback = feedback
            mix = echoMix
        }
        val reverbL = ReverbProcessor(format.sampleRate).apply {
            roomSize = reverbSize
            mix = reverbMix
            decay = reverbDecay
        }
        val reverbR = ReverbProcessor(format.sampleRate).apply {
            roomSize = reverbSize
            mix = reverbMix
            decay = reverbDecay
        }
        val eqL = EqualizerProcessor(format.sampleRate).apply { setGains(equalizer) }
        val eqR = EqualizerProcessor(format.sampleRate).apply { setGains(equalizer) }
        val dynamics = DynamicsProcessor().apply {
            this.compressorEnabled = compressorEnabled
            this.compressorAmount = compressorAmount
            this.noiseReduction = noiseReduction
        }
        val source = decoded.samples
        val result = FloatArray(source.size)
        if (channels == 1) {
            for (frame in 0 until decoded.frames) {
                var sample = dynamics.process(source[frame])
                sample = eqL.process(sample)
                sample = delay.process(sample)
                result[frame] = reverbL.process(sample)
            }
        } else {
            val stereo = FloatArray(2)
            for (frame in 0 until decoded.frames) {
                val index = frame * 2
                val left = eqL.process(dynamics.process(source[index]))
                val right = eqR.process(dynamics.process(source[index + 1]))
                delay.processStereo(left, right, stereo)
                result[index] = reverbL.process(stereo[0])
                result[index + 1] = reverbR.process(stereo[1])
            }
        }
        for (i in result.indices) {
            result[i] = softLimit(result[i] * outputGain)
        }
        return ProcessedAudio(format, result, decoded.durationSeconds)
    }

    private fun softLimit(sample: Float): Float {
        val magnitude = kotlin.math.abs(sample)
        if (magnitude <= 0.88f) return sample
        val limited = 0.88f + 0.12f * (1f - kotlin.math.exp(-((magnitude - 0.88f) / 0.12f)))
        return (if (sample < 0f) -limited else limited).coerceIn(-0.999f, 0.999f)
    }

    fun encode(audio: ProcessedAudio, mp3: Boolean): ByteArray {
        val target = if (mp3) EncodeTarget.mp3(192_000) else EncodeTarget.wav(16)
        return AudioKodec.encode(audio.samples, audio.format, target)
    }

    fun save(resolver: ContentResolver, uri: Uri, bytes: ByteArray) {
        resolver.openOutputStream(uri, "w")?.use { it.write(bytes) }
            ?: throw IOException("Unable to create the output file")
    }
}
