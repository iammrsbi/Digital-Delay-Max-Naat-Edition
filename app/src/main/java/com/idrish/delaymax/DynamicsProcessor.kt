package com.idrish.delaymax

import kotlin.math.abs
import kotlin.math.pow

/**
 * Lightweight real-time dynamics stage. Call process() once per sample on the audio thread.
 * Compressor amount is 0..1; noise reduction is an adaptive downward expander/gate, not
 * a studio spectral denoiser. Android's platform NoiseSuppressor is used separately when available.
 */
class DynamicsProcessor {
    @Volatile var compressorEnabled: Boolean = false
    @Volatile var compressorAmount: Float = 0.5f
        set(value) { field = value.coerceIn(0f, 1f) }

    @Volatile var noiseReduction: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f) }

    private var envelope = 0.0001f
    private var noiseFloor = 0.0015f
    private var gain = 1f

    fun process(input: Float): Float {
        val level = abs(input)
        val attack = if (level > envelope) 0.35f else 0.004f
        envelope += (level - envelope) * attack

        val nr = noiseReduction
        if (nr > 0f) {
            // Track the background estimate slowly; fast rises are treated as wanted speech.
            if (level < noiseFloor * 2.8f) noiseFloor += (level - noiseFloor) * 0.0008f
            val floor = (noiseFloor * (1.8f + nr * 5.0f)).coerceIn(0.001f, 0.12f)
            val attenuation = (0.12f + nr * 0.82f)
            val gateTarget = if (envelope < floor) {
                (1f - attenuation * (1f - envelope / floor.coerceAtLeast(0.0001f))).coerceIn(0.08f, 1f)
            } else 1f
            gain += (gateTarget - gain) * if (gateTarget < gain) 0.08f else 0.003f
        } else {
            gain += (1f - gain) * 0.01f
        }

        var output = input * gain
        if (compressorEnabled) {
            val amount = compressorAmount
            val threshold = (0.42f - amount * 0.30f).coerceAtLeast(0.08f)
            val ratio = 1f + amount * 7f
            val magnitude = abs(output)
            if (magnitude > threshold) {
                val compressed = threshold + (magnitude - threshold).pow(1f / ratio)
                output = (if (output < 0f) -1f else 1f) * compressed
            }
        }
        return output.coerceIn(-1f, 1f)
    }

    fun reset() {
        envelope = 0.0001f
        noiseFloor = 0.0015f
        gain = 1f
    }
}
