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

data class SoundStylePreset(
    val name: String,
    val description: String,
    val delayMs: Float,
    val feedback: Float,
    val echoLevel: Float,
    val reverbMix: Float,
    val reverbDecay: Float,
    val roomSize: Float,
    val equalizer: Equalizer,
    val compressorEnabled: Boolean = false,
    val compressorAmount: Float = 0.35f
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

    // Inspired sound profiles only; these are DSP starting points, not hardware emulations.
    val soundStyles = listOf(
        SoundStylePreset(
            name = "Shure KSM9 Style",
            description = "Clean, smooth and sweet vocal presence",
            delayMs = 180f,
            feedback = 0.18f,
            echoLevel = 0.22f,
            reverbMix = 0.24f,
            reverbDecay = 0.52f,
            roomSize = 0.38f,
            equalizer = Equalizer(-1f, -1f, 1f, 2.5f, 1.5f),
            compressorEnabled = true,
            compressorAmount = 0.28f
        ),
        SoundStylePreset(
            name = "Lexicon PCM92 Style",
            description = "Long, lush and smooth Reverb/Echo tails",
            delayMs = 520f,
            feedback = 0.48f,
            echoLevel = 0.46f,
            reverbMix = 0.68f,
            reverbDecay = 0.90f,
            roomSize = 0.92f,
            equalizer = Equalizer(-1f, 0f, 1f, 1.5f, 1f),
            compressorEnabled = false
        ),
        SoundStylePreset(
            name = "Bose L1 Pro32 Style",
            description = "Full, warm and weighty vocal body",
            delayMs = 280f,
            feedback = 0.28f,
            echoLevel = 0.32f,
            reverbMix = 0.42f,
            reverbDecay = 0.70f,
            roomSize = 0.72f,
            equalizer = Equalizer(3f, 2f, 0.5f, 1f, 0.5f),
            compressorEnabled = true,
            compressorAmount = 0.42f
        )
    )

    fun find(name: String): VocalPreset? = presets.firstOrNull { it.name == name }
    fun findSoundStyle(name: String): SoundStylePreset? = soundStyles.firstOrNull { it.name == name }
}
