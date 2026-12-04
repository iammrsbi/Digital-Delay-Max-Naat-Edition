package com.idrish.delaymax

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Five-band peaking equalizer. Gains are in dB and are clamped to +/-12 dB. */
data class Equalizer(
    val hz60: Float = 0f,
    val hz230: Float = 0f,
    val hz910: Float = 0f,
    val hz3600: Float = 0f,
    val hz14000: Float = 0f
) {
    fun clamped() = copy(
        hz60 = hz60.coerceIn(-12f, 12f),
        hz230 = hz230.coerceIn(-12f, 12f),
        hz910 = hz910.coerceIn(-12f, 12f),
        hz3600 = hz3600.coerceIn(-12f, 12f),
        hz14000 = hz14000.coerceIn(-12f, 12f)
    )
}

/** Stateful biquad cascade. Construct once and process on the audio thread. */
class EqualizerProcessor(private val sampleRate: Int = 48_000) {
    private data class Coefficients(val b0: Float, val b1: Float, val b2: Float, val a1: Float, val a2: Float)
    private data class State(var z1: Float = 0f, var z2: Float = 0f)

    private val frequencies = floatArrayOf(60f, 230f, 910f, 3600f, 14000f)
    private val states = Array(5) { State() }
    @Volatile private var gains = Equalizer()
    private var coefficients = Array(5) { peaking(frequencies[it], 0f) }
    private var lastGains = gains

    fun setGains(value: Equalizer) { gains = value.clamped() }

    fun process(input: Float): Float {
        val current = gains
        if (current != lastGains) {
            val values = floatArrayOf(current.hz60, current.hz230, current.hz910, current.hz3600, current.hz14000)
            for (i in values.indices) coefficients[i] = peaking(frequencies[i], values[i])
            lastGains = current
        }
        var output = input
        for (i in coefficients.indices) {
            val c = coefficients[i]
            val s = states[i]
            val y = c.b0 * output + s.z1
            s.z1 = c.b1 * output - c.a1 * y + s.z2
            s.z2 = c.b2 * output - c.a2 * y
            output = y
        }
        return output.coerceIn(-1.5f, 1.5f)
    }

    private fun peaking(frequency: Float, gainDb: Float): Coefficients {
        val f = frequency.coerceIn(20f, sampleRate * 0.45f)
        val a = 10.0.pow((gainDb / 40.0).toDouble()).toFloat()
        val w0 = (2.0 * PI * f / sampleRate).toFloat()
        val alpha = sin(w0) / (2f * 1.0f) // Q = 1.0
        val cosW = cos(w0)
        val b0 = 1f + alpha * a
        val b1 = -2f * cosW
        val b2 = 1f - alpha * a
        val a0 = 1f + alpha / a
        val a1 = -2f * cosW
        val a2 = 1f - alpha / a
        return Coefficients(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }

    fun reset() { states.forEach { it.z1 = 0f; it.z2 = 0f } }
}
