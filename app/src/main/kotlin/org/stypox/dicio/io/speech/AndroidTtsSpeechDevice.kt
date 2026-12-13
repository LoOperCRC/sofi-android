package org.stypox.dicio.io.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import org.dicio.skill.context.SpeechOutputDevice
import org.stypox.dicio.R
import java.util.Locale

class AndroidTtsSpeechDevice(private var context: Context, locale: Locale) : SpeechOutputDevice {
    private var textToSpeech: TextToSpeech? = null
    private var initializedCorrectly = false
    private val runnablesWhenFinished: MutableList<Runnable> = ArrayList()
    private var lastUtteranceId = 0

    init {
        textToSpeech = TextToSpeech(context) { status: Int ->
            if (status == TextToSpeech.SUCCESS) {
                textToSpeech?.run {
                    // Sofi habla en español; si el teléfono no tiene los datos de español, se
                    // usa el idioma del sistema antes que quedarse callada.
                    val errorCode = setLanguage(locale)
                    if (errorCode >= 0) {
                        initializedCorrectly = true
                        VoiceStatus.set("Voz del teléfono (${locale.language}).")
                        installListener()
                    } else {
                        val fallbackCode = setLanguage(Locale.getDefault())
                        if (fallbackCode >= 0) {
                            initializedCorrectly = true
                            VoiceStatus.set(
                                "Voz del teléfono, pero no hay datos en español ($errorCode): " +
                                    "habla en ${Locale.getDefault().language}."
                            )
                            installListener()
                        } else {
                            Log.e(TAG, "Unsupported language: $errorCode")
                            VoiceStatus.set(
                                "La voz del teléfono no tiene idioma disponible ($errorCode). " +
                                    "El texto queda en pantalla."
                            )
                            handleInitializationError(R.string.android_tts_unsupported_language)
                        }
                    }
                }
            } else {
                Log.e(TAG, "TTS error: $status")
                VoiceStatus.set(
                    "La voz del teléfono no arrancó (error $status). El texto queda en pantalla."
                )
                handleInitializationError(R.string.android_tts_error)
            }
        }
    }

    private fun installListener() {
        textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {}
            override fun onDone(utteranceId: String) {
                if ("dicio_$lastUtteranceId" == utteranceId) {
                    // run only when the last enqueued utterance is finished
                    for (runnable in runnablesWhenFinished) {
                        runnable.run()
                    }
                    runnablesWhenFinished.clear()
                }
            }

            @Suppress("OVERRIDE_DEPRECATION")
            @Deprecated("")
            override fun onError(utteranceId: String) {
                Log.e(TAG, "utterance error: $utteranceId")
            }
        })
    }

    override fun speak(speechOutput: String) {
        if (initializedCorrectly) {
            lastUtteranceId += 1
            textToSpeech?.speak(
                speechOutput, TextToSpeech.QUEUE_ADD, null,
                "dicio_$lastUtteranceId"
            )
        } else {
            Toast.makeText(context, speechOutput, Toast.LENGTH_LONG).show()
        }
    }

    override fun stopSpeaking() {
        textToSpeech?.stop()
    }

    override val isSpeaking: Boolean
        get() = textToSpeech?.isSpeaking == true

    override fun runWhenFinishedSpeaking(runnable: Runnable) {
        if (isSpeaking) {
            runnablesWhenFinished.add(runnable)
        } else {
            runnable.run()
        }
    }

    override fun cleanup() {
        textToSpeech?.apply {
            shutdown()
            textToSpeech = null
        }
    }

    private fun handleInitializationError(@StringRes errorString: Int) {
        Toast.makeText(context, errorString, Toast.LENGTH_SHORT).show()
        cleanup()
    }

    companion object {
        val TAG: String = AndroidTtsSpeechDevice::class.simpleName!!
    }
}
