package org.stypox.dicio.di

import org.dicio.skill.context.SpeechOutputDevice

/**
 * The speech device that is active right now, so the home screen can make it say a test phrase
 * without building a second engine (a second Piper engine would load another 113 MB model).
 */
object SpeechDevices {
    @Volatile
    var current: SpeechOutputDevice? = null
}
