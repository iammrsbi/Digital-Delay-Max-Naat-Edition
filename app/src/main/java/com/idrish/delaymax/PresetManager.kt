package com.idrish.delaymax

data class VocalPreset(
    val name: String,
    val delayMs: Float,
    val feedback: Float,
    val echoLevel: Float,
    val reverbMix: Float,
    val reverbDecay: Float
)

object PresetManager {
    val presets = listOf(
        VocalPreset("Naat Khawani", 200f, 0.28f, 0.32f, 0.22f, 0.58f),
        VocalPreset("Hamd", 240f, 0.22f, 0.28f, 0.28f, 0.62f),
        VocalPreset("Manqabat", 320f, 0.34f, 0.38f, 0.25f, 0.64f),
        VocalPreset("Live Stage", 180f, 0.20f, 0.25f, 0.18f, 0.48f),
        VocalPreset("Masjid Hall", 420f, 0.18f, 0.22f, 0.42f, 0.72f)
    )
}
