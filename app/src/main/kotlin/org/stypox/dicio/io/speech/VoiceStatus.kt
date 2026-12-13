package org.stypox.dicio.io.speech

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Which voice engine is actually going to talk, and if it is not Daniela, why not.
 *
 * This exists because the first build could be silent and there was no way to tell from the
 * phone whether the Piper engine had loaded, whether it had failed, or whether the Android
 * voice was the one speaking. Now the home card shows this line, so "no habla" becomes a
 * sentence the user can read instead of a guess.
 */
object VoiceStatus {
    val state = MutableStateFlow("Arrancando el motor de voz…")

    fun set(text: String) {
        state.value = text
    }
}
