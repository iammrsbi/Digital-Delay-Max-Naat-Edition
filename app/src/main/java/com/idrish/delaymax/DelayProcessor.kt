package com.idrish.delaymax

import kotlin.math.roundToInt

/** Sample-by-sample delay effects. Call processStereo from the audio thread only. */
class DelayProcessor(private val sampleRate: Int = 48_000) {
    enum class Mode { SINGLE, DUAL, PING_PONG }

    private val maxDelaySamples = sampleRate.coerceAtLeast(8) // 1000 ms
    private val leftLine = FloatArray(maxDelaySamples + 1)
    private val rightLine = FloatArray(maxDelaySamples + 1)
    private var writeIndex = 0

    @Volatile var mode: Mode = Mode.SINGLE
    @Volatile var delayTimeMs: Float = 200f
        set(value) { field = value.coerceIn(1f, 1000f) }
    @Volatile var leftDelayTimeMs: Float = 200f
        set(value) { field = value.coerceIn(1f, 1000f) }
    @Volatile var rightDelayTimeMs: Float = 350f
        set(value) { field = value.coerceIn(1f, 1000f) }
    @Volatile var feedback: Float = 0.25f
        set(value) { field = value.coerceIn(0f, 0.90f) }
    @Volatile var mix: Float = 0.35f
        set(value) { field = value.coerceIn(0f, 1f) }
    /** Second tap time is a proportion of the primary delay. */
    @Volatile var secondTapRatio: Float = 0.5f
        set(value) { field = value.coerceIn(0.1f, 0.95f) }

    /** Allocation-free mono path used by the live microphone engine. */
    fun process(input: Float): Float {
        val delay1 = (delayTimeMs * sampleRate / 1000f).roundToInt().coerceIn(1, maxDelaySamples)
        val delay2 = (delay1 * secondTapRatio).roundToInt().coerceIn(1, maxDelaySamples)
        val delayed = leftLine[wrap(writeIndex - delay1)]
        val tap2 = leftLine[wrap(writeIndex - delay2)]
        val wet = when (mode) {
            Mode.SINGLE -> delayed
            Mode.DUAL -> (delayed + tap2 * 0.5f) * (2f / 3f)
            Mode.PING_PONG -> delayed
        }
        val feedbackSignal = when (mode) {
            Mode.SINGLE, Mode.PING_PONG -> delayed
            Mode.DUAL -> delayed + tap2 * 0.5f
        }
        leftLine[writeIndex] = (input + feedbackSignal * feedback).coerceIn(-1.2f, 1.2f)
        writeIndex = if (writeIndex + 1 == leftLine.size) 0 else writeIndex + 1
        return (input * (1f - mix) + wet * mix).coerceIn(-1f, 1f)
    }

    fun processStereo(left: Float, right: Float): Pair<Float, Float> {
        val output = FloatArray(2)
        processStereo(left, right, output)
        return output[0] to output[1]
    }

    /** Allocation-free stereo path; output must contain at least two elements. */
    fun processStereo(left: Float, right: Float, output: FloatArray) {
        val sharedDelay = (delayTimeMs * sampleRate / 1000f).roundToInt().coerceIn(1, maxDelaySamples)
        val leftDelay = if (mode == Mode.DUAL) (leftDelayTimeMs * sampleRate / 1000f).roundToInt().coerceIn(1, maxDelaySamples) else sharedDelay
        val rightDelay = if (mode == Mode.DUAL) (rightDelayTimeMs * sampleRate / 1000f).roundToInt().coerceIn(1, maxDelaySamples) else sharedDelay
        val readL = wrap(writeIndex - leftDelay)
        val readR = wrap(writeIndex - rightDelay)
        val read2L = wrap(writeIndex - (leftDelay * secondTapRatio).roundToInt().coerceIn(1, maxDelaySamples))
        val read2R = wrap(writeIndex - (rightDelay * secondTapRatio).roundToInt().coerceIn(1, maxDelaySamples))
        val delayedL = leftLine[readL]
        val delayedR = rightLine[readR]
        val tap2L = leftLine[read2L]
        val tap2R = rightLine[read2R]

        val wetL: Float
        val wetR: Float
        when (mode) {
            Mode.SINGLE -> {
                wetL = delayedL
                wetR = delayedR
                leftLine[writeIndex] = left + delayedL * feedback
                rightLine[writeIndex] = right + delayedR * feedback
            }
            Mode.DUAL -> {
                wetL = (delayedL + tap2L * 0.5f) * (2f / 3f)
                wetR = (delayedR + tap2R * 0.5f) * (2f / 3f)
                leftLine[writeIndex] = left + (delayedL + tap2L * 0.5f) * feedback
                rightLine[writeIndex] = right + (delayedR + tap2R * 0.5f) * feedback
            }
            Mode.PING_PONG -> {
                // Mono mic is fed into the left delay line; feedback crosses to the right,
                // then back to the left on the next repeat to create alternating stereo echoes.
                wetL = delayedL
                wetR = delayedR
                leftLine[writeIndex] = left + delayedR * feedback
                rightLine[writeIndex] = delayedL * feedback
            }
        }

        leftLine[writeIndex] = leftLine[writeIndex].coerceIn(-1.2f, 1.2f)
        rightLine[writeIndex] = rightLine[writeIndex].coerceIn(-1.2f, 1.2f)
        writeIndex = if (writeIndex + 1 == leftLine.size) 0 else writeIndex + 1
        val dry = 1f - mix
        output[0] = (left * dry + wetL * mix).coerceIn(-1f, 1f)
        output[1] = (right * dry + wetR * mix).coerceIn(-1f, 1f)
    }

    private fun wrap(index: Int): Int = if (index < 0) index + leftLine.size else index

    fun reset() {
        leftLine.fill(0f)
        rightLine.fill(0f)
        writeIndex = 0
    }
}
