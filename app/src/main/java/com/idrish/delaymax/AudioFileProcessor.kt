package com.idrish.delaymax

import android.content.ContentResolver
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

data class AudioFormatInfo(val sampleRate: Int, val channels: Int)

data class AudioSignalStats(val peak: Float, val rms: Float, val sampleCount: Int) {
    fun display(label: String): String =
        "$label peak=${"%.6f".format(peak)} (${(peak * 100f).toInt()}%), RMS=${"%.6f".format(rms)}, samples=$sampleCount"
}

data class ProcessedAudio(
    val format: AudioFormatInfo,
    val samples: FloatArray,
    val durationSeconds: Double,
    val decodedStats: AudioSignalStats,
    val processedStats: AudioSignalStats
)

/**
 * Decodes supported container/codecs with Android MediaExtractor/MediaCodec,
 * applies the app's native DSP, and writes standard 16-bit PCM WAV files.
 */
object AudioFileProcessor {
    private const val MAX_INPUT_BYTES = 32 * 1024 * 1024
    private const val TIMEOUT_US = 10_000L

    fun decodeAndProcess(
        resolver: ContentResolver,
        uri: Uri,
        leftDelayMs: Float,
        rightDelayMs: Float,
        dualFeedback: Float,
        dualMix: Float,
        pingPongDelayMs: Float,
        pingPongFeedback: Float,
        pingPongMix: Float,
        reverbSize: Float,
        reverbMix: Float,
        reverbDecaySeconds: Float,
        equalizer: Equalizer,
        compressorEnabled: Boolean,
        compressorAmount: Float,
        noiseReduction: Float,
        outputGain: Float
    ): ProcessedAudio {
        val decoded = decodeWithPlatformCodec(resolver, uri)
        val decodedStats = measureSignal(decoded.samples)
        val channels = decoded.format.channels
        if (channels !in 1..2) throw IOException("Please choose a mono or stereo audio file")
        if (decoded.samples.isEmpty()) throw IOException("The selected audio file contains no audio")

        val format = decoded.format
        val dualDelay = DelayProcessor(format.sampleRate).apply {
            mode = DelayProcessor.Mode.DUAL
            this.leftDelayTimeMs = leftDelayMs
            this.rightDelayTimeMs = rightDelayMs
            this.feedback = dualFeedback
            mix = dualMix
        }
        val pingPong = DelayProcessor(format.sampleRate).apply {
            mode = DelayProcessor.Mode.PING_PONG
            delayTimeMs = pingPongDelayMs
            feedback = pingPongFeedback
            mix = pingPongMix
        }
        val reverbL = ReverbProcessor(format.sampleRate).apply {
            roomSize = reverbSize
            mix = reverbMix
            decaySeconds = reverbDecaySeconds
        }
        val reverbR = ReverbProcessor(format.sampleRate).apply {
            roomSize = reverbSize
            mix = reverbMix
            decaySeconds = reverbDecaySeconds
        }
        val eqL = EqualizerProcessor(format.sampleRate).apply { setGains(equalizer) }
        val eqR = EqualizerProcessor(format.sampleRate).apply { setGains(equalizer) }
        val dynamics = DynamicsProcessor().apply {
            this.compressorEnabled = compressorEnabled
            this.compressorAmount = compressorAmount
            this.noiseReduction = noiseReduction
        }

        val source = decoded.samples
        val outputChannels = 2
        val result = FloatArray((source.size / channels) * outputChannels)
        val dual = FloatArray(2)
        val ping = FloatArray(2)
        for (frame in 0 until source.size / channels) {
            val index = frame * channels
            val inputLeft = eqL.process(dynamics.process(source[index]))
            val inputRight = if (channels == 2) eqR.process(dynamics.process(source[index + 1])) else inputLeft
            dualDelay.processStereo(inputLeft, inputRight, dual)
            pingPong.processStereo(dual[0], dual[1], ping)
            val outputIndex = frame * 2
            result[outputIndex] = softLimit(reverbL.process(ping[0]) * outputGain)
            result[outputIndex + 1] = softLimit(reverbR.process(ping[1]) * outputGain)
        }
        val processedStats = measureSignal(result)
        return ProcessedAudio(
            AudioFormatInfo(format.sampleRate, outputChannels), result, decoded.durationSeconds,
            decodedStats, processedStats
        )
    }

    private data class DecodedPcm(
        val format: AudioFormatInfo,
        val samples: FloatArray,
        val durationSeconds: Double
    )

    private fun decodeWithPlatformCodec(resolver: ContentResolver, uri: Uri): DecodedPcm {
        val afd = resolver.openAssetFileDescriptor(uri, "r")
            ?: throw IOException("Unable to open selected audio file")
        afd.use { descriptor ->
            val extractor = MediaExtractor()
            var decoder: MediaCodec? = null
            try {
                // Some document providers expose a valid file descriptor but report UNKNOWN_LENGTH (-1).
                // Passing that negative length to the ranged overload can make MediaExtractor reject
                // otherwise playable audio files. Use the descriptor overload for unknown-length sources.
                if (descriptor.length >= 0L) {
                    extractor.setDataSource(descriptor.fileDescriptor, descriptor.startOffset, descriptor.length)
                } else {
                    extractor.setDataSource(descriptor.fileDescriptor)
                }
                var trackIndex = -1
                var inputFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val candidate = extractor.getTrackFormat(i)
                    val trackMime = candidate.getString(MediaFormat.KEY_MIME) ?: continue
                    if (trackMime.startsWith("audio/")) {
                        trackIndex = i
                        inputFormat = candidate
                        break
                    }
                }
                if (trackIndex < 0 || inputFormat == null) throw IOException("No audio track found")
                extractor.selectTrack(trackIndex)
                val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                    ?: throw IOException("Unknown audio format")
                val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION))
                    inputFormat.getLong(MediaFormat.KEY_DURATION) else 0L
                decoder = MediaCodec.createDecoderByType(mime)
                decoder.configure(inputFormat, null, null, 0)
                decoder.start()

                val pcm = ByteArrayOutputStream()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

                while (!outputDone) {
                    if (!inputDone) {
                        val inputIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                        if (inputIndex >= 0) {
                            val inputBuffer = decoder.getInputBuffer(inputIndex)
                                ?: throw IOException("Decoder input buffer unavailable")
                            inputBuffer.clear()
                            val size = extractor.readSampleData(inputBuffer, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    when (val outputIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outputFormat = decoder.outputFormat
                            sampleRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            val encoding = if (outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING))
                                outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            else android.media.AudioFormat.ENCODING_PCM_16BIT
                            if (encoding != android.media.AudioFormat.ENCODING_PCM_16BIT) {
                                throw IOException("This device returned unsupported PCM output")
                            }
                        }
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        else -> if (outputIndex >= 0) {
                            val outputBuffer = decoder.getOutputBuffer(outputIndex)
                            if (outputBuffer != null && info.size > 0) {
                                outputBuffer.position(info.offset)
                                outputBuffer.limit(info.offset + info.size)
                                if (pcm.size().toLong() + info.size > MAX_INPUT_BYTES) {
                                    throw IOException("Decoded audio is too large for safe in-memory preview. Please choose a shorter file.")
                                }
                                val chunk = ByteArray(info.size)
                                outputBuffer.get(chunk)
                                pcm.write(chunk)
                            }
                            outputDone = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            decoder.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }

                if (sampleRate <= 0 || channels !in 1..2) throw IOException("Unsupported audio channel format")
                val bytes = pcm.toByteArray()
                if (bytes.size < 2) throw IOException("The selected audio file contains no decoded audio")
                val sampleBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                val samples = FloatArray(bytes.size / 2) { sampleBuffer.short / 32768f }
                return DecodedPcm(
                    AudioFormatInfo(sampleRate, channels),
                    samples,
                    if (durationUs > 0) durationUs / 1_000_000.0
                    else samples.size.toDouble() / (sampleRate * channels)
                )
            } catch (error: IOException) {
                throw error
            } catch (error: Exception) {
                throw IOException("Android could not decode this audio file: ${error.message ?: "unsupported format"}", error)
            } finally {
                try { decoder?.stop() } catch (_: Exception) { }
                try { decoder?.release() } catch (_: Exception) { }
                extractor.release()
            }
        }
    }

    private fun measureSignal(samples: FloatArray): AudioSignalStats {
        if (samples.isEmpty()) return AudioSignalStats(0f, 0f, 0)
        var peak = 0f
        var sumSquares = 0.0
        for (sample in samples) {
            peak = maxOf(peak, abs(sample))
            sumSquares += sample.toDouble() * sample.toDouble()
        }
        return AudioSignalStats(peak, kotlin.math.sqrt(sumSquares / samples.size).toFloat(), samples.size)
    }

    private fun softLimit(sample: Float): Float {
        val magnitude = abs(sample)
        if (magnitude <= 0.88f) return sample
        val limited = 0.88f + 0.12f * (1f - exp(-((magnitude - 0.88f) / 0.12f)))
        return (if (sample < 0f) -limited else limited).coerceIn(-0.999f, 0.999f)
    }

    fun encodeWav(audio: ProcessedAudio): ByteArray {
        val channels = audio.format.channels
        val sampleRate = audio.format.sampleRate
        val dataSize = audio.samples.size * 2
        val output = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        output.put("RIFF".toByteArray(Charsets.US_ASCII))
        output.putInt(36 + dataSize)
        output.put("WAVE".toByteArray(Charsets.US_ASCII))
        output.put("fmt ".toByteArray(Charsets.US_ASCII))
        output.putInt(16)
        output.putShort(1)
        output.putShort(channels.toShort())
        output.putInt(sampleRate)
        output.putInt(sampleRate * channels * 2)
        output.putShort((channels * 2).toShort())
        output.putShort(16)
        output.put("data".toByteArray(Charsets.US_ASCII))
        output.putInt(dataSize)
        for (sample in audio.samples) {
            val value = (sample.coerceIn(-1f, 1f) * 32767f).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            output.putShort(value.toShort())
        }
        return output.array()
    }

    fun save(resolver: ContentResolver, uri: Uri, bytes: ByteArray) {
        resolver.openOutputStream(uri, "w")?.use { it.write(bytes) }
            ?: throw IOException("Unable to create the output file")
    }
}
