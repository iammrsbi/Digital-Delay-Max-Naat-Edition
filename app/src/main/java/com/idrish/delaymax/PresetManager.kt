package com.idrish.delaymax

data class VocalPreset(
    val name: String,
    val delayMs: Float,
    val feedback: Float,
    val echoLevel: Float,
    val reverbMix: Float,
    val reverbDecay: Float,
    val equalizer: Equalizer = Equalizer(),
    val roomPreset: ReverbProcessor.RoomPreset? = null
)

object PresetManager {
    // Percent-style controls are stored as 0.0..1.0 fractions.
    val presets = listOf(
        VocalPreset(
            name = "Naat Khawani",
            delayMs = 380f,
            feedback = 0.35f,
            echoLevel = 0.35f,
            reverbMix = 0.45f,
            reverbDecay = 0.72f,
            equalizer = Equalizer(
                hz60 = -2f, hz230 = -1f, hz910 = 1.5f, hz3600 = 3f, hz14000 = 1.5f
            ),
            roomPreset = ReverbProcessor.RoomPreset.MASJID_HALL
        ),
        VocalPreset(
            name = "Hamd",
            delayMs = 250f,
            feedback = 0.25f,
            echoLevel = 0.35f,
            reverbMix = 0.30f,
            reverbDecay = 0.62f
        ),
        VocalPreset(
            name = "Manqabat",
            delayMs = 450f,
            feedback = 0.45f,
            echoLevel = 0.38f,
            reverbMix = 0.55f,
            reverbDecay = 0.76f
        ),
        VocalPreset(
            name = "Live Stage",
            delayMs = 320f,
            feedback = 0.30f,
            echoLevel = 0.35f,
            reverbMix = 0.60f,
            reverbDecay = 0.86f,
            roomPreset = ReverbProcessor.RoomPreset.BIG_HALL
        )
    )

    fun find(name: String): VocalPreset? = presets.firstOrNull { it.name == name }
}
