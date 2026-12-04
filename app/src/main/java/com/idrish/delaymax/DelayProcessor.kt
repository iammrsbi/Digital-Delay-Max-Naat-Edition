package com.idrish.delaymax

class DelayProcessor(private val sampleRate: Int = 48_000) {
    private val ring = FloatArray(sampleRate * 2)
    private var writeIndex = 0
    var delayTimeMs = 200f
        set(value) { field = value.coerceIn(0f, 1000f) }
    var feedback = 0.25f
        set(value) { field = value.coerceIn(0f, 0.90f) }
    var echoLevel = 0.35f
        set(value) { field = value.coerceIn(0f, 1f) }
    fun process(input: Float): Float {
        val delaySamples = (delayTimeMs * sampleRate / 1000f).toInt().coerceIn(1, ring.size - 1)
        val readIndex = (writeIndex - delaySamples + ring.size) % ring.size
        val delayed = ring[readIndex]
        ring[writeIndex] = (input + delayed * feedback).coerceIn(-1f, 1f)
        writeIndex = (writeIndex + 1) % ring.size
        return (input + delayed * echoLevel).coerceIn(-1f, 1f)
    }
    fun reset() { ring.fill(0f); writeIndex = 0 }
}
