package org.stypox.dicio.io.wake

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Diagnostics for the "Hey Sofi" wake word, shown on the home screen so the user can see
 * whether they are being heard. The detection counter and the peak score are persisted in
 * SharedPreferences, so they survive the process being killed (e.g. by the battery manager)
 * and can be checked after testing with the screen off.
 */
object WakeDiagnostics {
    private const val PREFS_NAME = "sofi_prefs"
    private const val KEY_THRESHOLD = "wake_threshold"
    private const val KEY_DETECTION_COUNT = "wake_detection_count"
    private const val KEY_PEAK_SCORE = "wake_peak_score"

    /**
     * Default threshold, intentionally less strict than the previously hardcoded 0.9f.
     * Adjustable from the home screen diagnostics card.
     */
    const val DEFAULT_THRESHOLD = 0.3f

    /** Score of the most recent audio frame, in-memory only, updates a few times per second. */
    val lastScore = MutableStateFlow(0f)

    /** Highest score seen since the last detection or reset. Persisted. */
    val lastPeakScore = MutableStateFlow(0f)

    /** How many times the wake word was detected and reacted to. Persisted. */
    val detectionCount = MutableStateFlow(0)

    private var loaded = false

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        val prefs = prefs(context)
        detectionCount.value = prefs.getInt(KEY_DETECTION_COUNT, 0)
        lastPeakScore.value = prefs.getFloat(KEY_PEAK_SCORE, 0f)
        loaded = true
    }

    fun threshold(context: Context): Float {
        return prefs(context).getFloat(KEY_THRESHOLD, DEFAULT_THRESHOLD)
    }

    fun setThreshold(context: Context, value: Float) {
        prefs(context).edit().putFloat(KEY_THRESHOLD, value).apply()
    }

    /** Called for every processed audio frame, with its wake word score. */
    fun noteScore(context: Context, score: Float) {
        ensureLoaded(context)
        lastScore.value = score
        if (score > lastPeakScore.value) {
            lastPeakScore.value = score
            prefs(context).edit().putFloat(KEY_PEAK_SCORE, score).apply()
        }
    }

    /** Called when the wake word was detected and the app reacted to it. */
    fun noteDetection(context: Context) {
        ensureLoaded(context)
        val newCount = detectionCount.value + 1
        detectionCount.value = newCount
        lastPeakScore.value = 0f
        prefs(context).edit()
            .putInt(KEY_DETECTION_COUNT, newCount)
            .putFloat(KEY_PEAK_SCORE, 0f)
            .apply()
    }

    fun reset(context: Context) {
        detectionCount.value = 0
        lastPeakScore.value = 0f
        lastScore.value = 0f
        prefs(context).edit()
            .putInt(KEY_DETECTION_COUNT, 0)
            .putFloat(KEY_PEAK_SCORE, 0f)
            .apply()
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
