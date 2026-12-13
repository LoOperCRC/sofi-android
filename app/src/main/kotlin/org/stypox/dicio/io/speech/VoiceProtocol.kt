package org.stypox.dicio.io.speech

/**
 * Acciones que viajan entre la app y el proceso donde vive la voz de Daniela.
 *
 * La voz corre aparte a propósito: es código nativo que la última vez se llevó la app entera
 * por delante (se cerraba sola al contestar). En su propio proceso, si se cae, la app sigue
 * viva y habla con la voz del teléfono.
 */
object VoiceProtocol {
    const val SERVICE_CLASS = "org.stypox.dicio.io.speech.VoiceService"

    const val ACTION_SPEAK = "org.stypox.dicio.voice.SPEAK"
    const val ACTION_WARM = "org.stypox.dicio.voice.WARM"
    const val ACTION_STOP = "org.stypox.dicio.voice.STOP"
    const val ACTION_SHUTDOWN = "org.stypox.dicio.voice.SHUTDOWN"

    const val ACTION_DONE = "org.stypox.dicio.voice.DONE"
    const val ACTION_STATUS = "org.stypox.dicio.voice.STATUS"

    const val EXTRA_TEXT = "text"
    const val EXTRA_ID = "id"
    const val EXTRA_OK = "ok"
    const val EXTRA_REASON = "reason"
    const val EXTRA_FATAL = "fatal"
    const val EXTRA_STATUS = "status"
}
