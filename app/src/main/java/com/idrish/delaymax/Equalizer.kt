package com.idrish.delaymax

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
