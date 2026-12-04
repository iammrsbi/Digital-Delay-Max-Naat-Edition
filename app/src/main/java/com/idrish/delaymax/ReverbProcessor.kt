package com.idrish.delaymax

import kotlin.math.exp

/** Lightweight Schroeder-style parallel feedback-delay reverb for real-time mono/stereo use. */
class ReverbProcessor(private val sampleRate: Int = 48_000) {
    enum class RoomPreset { SMALL_ROOM, PLATE, MASJID_HALL, BIG_HALL }

    private val combLengthsMs = floatArrayOf(29.7f, 37.1f, 41.1f, 43.7f)
    private val combs = Array(combLengthsMs.size) { i ->
        FloatArray((sampleRate * combLengthsMs[i] / 1000f * 2f).toInt().coerceAtLeast(2))
    }
    private val combIndices = IntArray(combs.size)
    private val allpassA = FloatArray((sampleRate * 0.005f).toInt().coerceAtLeast(1))
    private val allpassB = FloatArray((sampleRate * 0.0017f).toInt().coerceAtLeast(1))
    private var allpassIndexA = 0
    private var allpassIndexB = 0

    @Volatile var roomSize: Float = 0.65f
        set(value) { field = value.coerceIn(0f, 1f) }
    @Volatile var decay: Float = 0.62f
        set(value) {
            field = value.coerceIn(0f, 0.94f)
            decaySeconds = 0.4f + field * 3.3f
        }
    /** Target RT60 decay time in seconds, used by the Hall reverb mode. */
    @Volatile var decaySeconds: Float = 2.45f
        set(value) { field = value.coerceIn(0.2f, 8f) }
    @Volatile var mix: Float = 0.20f
        set(value) { field = value.coerceIn(0f, 1f) }

    fun applyPreset(preset: RoomPreset) {
        when (preset) {
            RoomPreset.SMALL_ROOM -> { roomSize = 0.20f; decay = 0.38f; mix = 0.16f }
            RoomPreset.PLATE -> { roomSize = 0.48f; decay = 0.66f; mix = 0.42f }
            RoomPreset.MASJID_HALL -> { roomSize = 0.68f; decay = 0.72f; mix = 0.38f }
            RoomPreset.BIG_HALL -> { roomSize = 1.0f; decay = 0.86f; mix = 0.48f }
        }
    }

    fun process(input: Float): Float {
        var sum = 0f
        for (i in combs.indices) {
            val line = combs[i]
            val index = combIndices[i]
            val delaySamples = (sampleRate * combLengthsMs[i] / 1000f * (0.75f + roomSize * 1.25f))
                .toInt().coerceIn(1, line.size - 1)
            val readIndex = if (index >= delaySamples) index - delaySamples else index - delaySamples + line.size
            val delayed = line[readIndex]
            val combSeconds = delaySamples.toFloat() / sampleRate.coerceAtLeast(1)
            val feedbackGain = exp(-6.907755f * combSeconds / decaySeconds).coerceIn(0f, 0.9995f)
            line[index] = (input + delayed * feedbackGain).coerceIn(-1.5f, 1.5f)
            combIndices[i] = if (index + 1 == line.size) 0 else index + 1
            sum += delayed
        }
        var wet = sum * 0.25f * (0.85f + roomSize * 0.30f)

        // Two low-cost all-pass diffusion stages reduce metallic comb ringing.
        val a = allpassA[allpassIndexA]
        val stageA = -wet + a
        allpassA[allpassIndexA] = wet + a * 0.5f
        allpassIndexA = if (allpassIndexA + 1 == allpassA.size) 0 else allpassIndexA + 1

        val b = allpassB[allpassIndexB]
        val stageB = -stageA + b
        allpassB[allpassIndexB] = stageA + b * 0.5f
        allpassIndexB = if (allpassIndexB + 1 == allpassB.size) 0 else allpassIndexB + 1

        return (input * (1f - mix) + stageB * mix).coerceIn(-1f, 1f)
    }

    fun reset() {
        combs.forEach { it.fill(0f) }
        combIndices.fill(0)
        allpassA.fill(0f)
        allpassB.fill(0f)
        allpassIndexA = 0
        allpassIndexB = 0
    }
}
