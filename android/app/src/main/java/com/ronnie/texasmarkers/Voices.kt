package com.ronnie.texasmarkers

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice

/** Picks and lists the voices the app can use: US English, installed, and working with no signal. */
object Voices {
    val SPEEDS = listOf("Slower" to 0.85f, "Normal" to 0.95f, "Faster" to 1.1f)

    const val SAMPLE = "Historical marker on your right, about a quarter mile ahead. " +
        "Bear County Courthouse. Built in eighteen ninety-six by Reverend John H Jones."

    fun usable(tts: TextToSpeech): List<Voice> =
        runCatching { tts.voices }.getOrNull().orEmpty()
            .filter {
                it.locale.language == "en" && it.locale.country == "US" &&
                    !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            }
            .sortedWith(compareByDescending<Voice> { it.quality }.thenBy { it.name })

    /** The voice you chose, if it's still installed; otherwise the best one available. */
    fun choose(tts: TextToSpeech, preferred: String?): Voice? {
        val voices = usable(tts)
        return voices.firstOrNull { it.name == preferred } ?: voices.firstOrNull()
    }

    fun qualityLabel(v: Voice) = when {
        v.quality >= Voice.QUALITY_VERY_HIGH -> "very high quality"
        v.quality >= Voice.QUALITY_HIGH -> "high quality"
        v.quality >= Voice.QUALITY_NORMAL -> "normal quality"
        else -> "basic quality"
    }
}
