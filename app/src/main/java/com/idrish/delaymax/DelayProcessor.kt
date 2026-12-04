package com.idrish.delaymax

import kotlin.math.roundToInt
import kotlin.math.sin

/** Sample-by-sample delay effects. Call processStereo from the audio thread only. */
class DelayProcessor(private val sampleRate: Int = 48_000) {
    enum class Mode { SINGLE, DUAL, PING_PONG, MODULATE, ANALOG, HOLD }

    private val maxDelaySamples = (sampleRate * 32 / 10).coerceAtLeast(8) // 3200 ms
    private val leftLine = FloatArray(maxDelaySamples + 1)
    private val rightLine = FloatArray(maxDelaySamples + 1)
    private var writeIndex = 0
    private val holdCapacity = sampleRate * 32 / 10
    private val holdLeft = FloatArray(holdCapacity)
    private val holdRight = FloatArray(holdCapacity)
    private var holdWriteIndex = 0
    private var holdStartIndex = 0
    private var holdReadIndex = 0
    @Volatile private var holdRecordedSamples = 0
    private var holdLengthSamples = sampleRate * 800 / 1000
    private var analogLeft = 0f
    private var analogRight = 0f
    private var modulationPhase = 0.0
    @Volatile var holdActive: Boolean = false
        private set

    /** Start a fresh recording window whose exact length is the selected delay period. */
    @Synchronized fun beginHoldRecording(periodMs: Float) {
        holdActive = false
        holdLengthSamples = (periodMs * sampleRate / 1000f).roundToInt().coerceIn(1, holdCapacity)
        holdLeft.fill(0f)
        holdRight.fill(0f)
        holdWriteIndex = 0
        holdStartIndex = 0
        holdReadIndex = 0
        holdRecordedSamples = 0
    }

    @Synchronized fun isHoldReady(): Boolean = holdRecordedSamples >= holdLengthSamples

    /** Freeze/repeat exactly one fully recorded delay-time segment, never the maximum buffer. */
    @Synchronized fun setHold(enabled: Boolean) {
        if (enabled && !holdActive) {
            if (holdRecordedSamples < holdLengthSamples) return
            holdStartIndex = (holdWriteIndex - holdLengthSamples + holdCapacity) % holdCapacity
            holdReadIndex = holdStartIndex
        }
        holdActive = enabled
    }

    @Synchronized fun stopHoldRecording() {
        holdActive = false
        holdRecordedSamples = 0
        holdWriteIndex = 0
        holdStartIndex = 0
        holdReadIndex = 0
        holdLeft.fill(0f)
        holdRight.fill(0f)
    }

    @Volatile var mode: Mode = Mode.SINGLE
    @Volatile var delayTimeMs: Float = 200f
        set(value) { field = value.coerceIn(1f, 3200f) }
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
            Mode.PING_PONG, Mode.MODULATE, Mode.ANALOG, Mode.HOLD -> delayed
        }
        val feedbackSignal = when (mode) {
            Mode.SINGLE, Mode.PING_PONG, Mode.MODULATE, Mode.ANALOG, Mode.HOLD -> delayed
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
        if (mode == Mode.HOLD) {
            if (!holdActive) {
                holdLeft[holdWriteIndex] = left
                holdRight[holdWriteIndex] = right
                holdWriteIndex = (holdWriteIndex + 1) % holdCapacity
                if (holdRecordedSamples < holdCapacity) holdRecordedSamples++
                output[0] = left
                output[1] = right
            } else {
                val heldL = holdLeft[holdReadIndex]
                val heldR = holdRight[holdReadIndex]
                output[0] = (left * (1f - mix) + heldL * mix).coerceIn(-1f, 1f)
                output[1] = (right * (1f - mix) + heldR * mix).coerceIn(-1f, 1f)
                holdReadIndex++
                if (holdReadIndex >= holdStartIndex + holdLengthSamples ||
                    holdReadIndex >= holdCapacity) holdReadIndex = holdStartIndex
            }
            return
        }
        val modulationOffset = if (mode == Mode.MODULATE) {
            val offset = (sin(modulationPhase) * sampleRate * 0.006).roundToInt()
            modulationPhase += 2.0 * Math.PI * 0.35 / sampleRate
            offset
        } else 0
        val sharedDelay = ((delayTimeMs * sampleRate / 1000f).roundToInt() + modulationOffset)
            .coerceIn(1, maxDelaySamples)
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
            Mode.SINGLE, Mode.MODULATE, Mode.ANALOG -> {
                wetL = delayedL
                wetR = delayedR
                leftLine[writeIndex] = left + delayedL * feedback
                rightLine[writeIndex] = right + delayedR * feedback
            }
            Mode.DUAL -> {
                // Independent left/right delay taps: one distinct time per channel.
                wetL = delayedL
                wetR = delayedR
                leftLine[writeIndex] = left + delayedL * feedback
                rightLine[writeIndex] = right + delayedR * feedback
            }
            Mode.PING_PONG -> {
                // Mono mic is fed into the left delay line; feedback crosses to the right,
                // then back to the left on the next repeat to create alternating stereo echoes.
                wetL = delayedL
                wetR = delayedR
                leftLine[writeIndex] = left + delayedR * feedback
                rightLine[writeIndex] = delayedL * feedback
            }
            Mode.HOLD -> {
                wetL = delayedL
                wetR = delayedR
                leftLine[writeIndex] = left
                rightLine[writeIndex] = right
            }
        }

        leftLine[writeIndex] = leftLine[writeIndex].coerceIn(-1.2f, 1.2f)
        rightLine[writeIndex] = rightLine[writeIndex].coerceIn(-1.2f, 1.2f)
        writeIndex = if (writeIndex + 1 == leftLine.size) 0 else writeIndex + 1
        if (mode == Mode.ANALOG) {
            analogLeft += (wetL - analogLeft) * 0.28f
            analogRight += (wetR - analogRight) * 0.28f
        }
        val finalWetL = if (mode == Mode.ANALOG) analogLeft else wetL
        val finalWetR = if (mode == Mode.ANALOG) analogRight else wetR
        val dry = 1f - mix
        output[0] = (left * dry + finalWetL * mix).coerceIn(-1f, 1f)
        output[1] = (right * dry + finalWetR * mix).coerceIn(-1f, 1f)
    }

    private fun wrap(index: Int): Int = if (index < 0) index + leftLine.size else index

    fun reset() {
        leftLine.fill(0f)
        rightLine.fill(0f)
        writeIndex = 0
        holdLeft.fill(0f)
        holdRight.fill(0f)
        holdWriteIndex = 0
        holdStartIndex = 0
        holdReadIndex = 0
        holdRecordedSamples = 0
        holdActive = false
        analogLeft = 0f
        analogRight = 0f
        modulationPhase = 0.0
    }
}
