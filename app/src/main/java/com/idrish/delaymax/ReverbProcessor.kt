package com.idrish.delaymax

class ReverbProcessor(sampleRate: Int = 48_000) {
    private val lines = arrayOf(
        FloatArray((sampleRate * 0.0297f).toInt().coerceAtLeast(1)),
        FloatArray((sampleRate * 0.0371f).toInt().coerceAtLeast(1)),
        FloatArray((sampleRate * 0.0411f).toInt().coerceAtLeast(1))
    )
    private val indices = IntArray(lines.size)
    var mix = 0.20f
        set(value) { field = value.coerceIn(0f, 1f) }
    var decay = 0.55f
        set(value) { field = value.coerceIn(0f, 0.90f) }
    fun process(input: Float): Float {
        var wet = 0f
        for (i in lines.indices) {
            val line = lines[i]
            val delayed = line[indices[i]]
            line[indices[i]] = (input + delayed * decay).coerceIn(-1f, 1f)
            indices[i] = (indices[i] + 1) % line.size
            wet += delayed
        }
        return (input * (1f - mix) + (wet / lines.size) * mix).coerceIn(-1f, 1f)
    }
    fun reset() { lines.forEach { it.fill(0f) }; indices.fill(0) }
}
