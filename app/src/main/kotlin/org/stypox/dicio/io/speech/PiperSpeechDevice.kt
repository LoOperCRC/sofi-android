package org.stypox.dicio.io.speech

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.os.Build
import org.dicio.skill.context.SpeechOutputDevice
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Voz de Daniela, hablada desde el proceso `:voice` (ver [VoiceService]).
 *
 * La app no carga el modelo ni la librería nativa: manda el texto y espera el aviso de que
 * terminó. Si el proceso de la voz se cae, se cuelga o dice que no puede, esta clase habla con
 * la voz del teléfono. Una frase nunca se queda sin decir y la app nunca se cierra por culpa
 * del motor de voz.
 */
class PiperSpeechDevice(private val context: Context, locale: Locale) : SpeechOutputDevice {
    private val fallback = AndroidTtsSpeechDevice(context, locale)
    private val main = Handler(Looper.getMainLooper())
    private val pending = AtomicInteger(0)
    private val nextId = AtomicInteger(0)
    private val whenFinished = CopyOnWriteArrayList<Runnable>()
    private val inFlight = ConcurrentHashMap<Int, String>()
    private val watchdogs = ConcurrentHashMap<Int, Runnable>()

    @Volatile private var broken: String? = null
    @Volatile private var failures = 0

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                VoiceProtocol.ACTION_STATUS -> {
                    val status = intent.getStringExtra(VoiceProtocol.EXTRA_STATUS).orEmpty()
                    if (status.isNotEmpty()) VoiceStatus.set(status)
                }
                VoiceProtocol.ACTION_DONE -> {
                    val id = intent.getLongExtra(VoiceProtocol.EXTRA_ID, 0L).toInt()
                    val ok = intent.getBooleanExtra(VoiceProtocol.EXTRA_OK, false)
                    val reason = intent.getStringExtra(VoiceProtocol.EXTRA_REASON)
                    val fatal = intent.getBooleanExtra(VoiceProtocol.EXTRA_FATAL, false)
                    finish(id, ok, reason, fatal)
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(VoiceProtocol.ACTION_DONE)
            addAction(VoiceProtocol.ACTION_STATUS)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "no pude escuchar al proceso de la voz", t)
        }
        VoiceStatus.set("Preparando la voz de Daniela…")
        send(VoiceProtocol.ACTION_WARM, null, 0)
    }

    private fun send(action: String, text: String?, id: Int): Boolean {
        return try {
            val intent = Intent(action).setClassName(context, VoiceProtocol.SERVICE_CLASS)
            if (text != null) intent.putExtra(VoiceProtocol.EXTRA_TEXT, text)
            intent.putExtra(VoiceProtocol.EXTRA_ID, id.toLong())
            context.startService(intent)
            true
        } catch (t: Throwable) {
            Log.e(TAG, "no pude arrancar el proceso de la voz", t)
            false
        }
    }

    override fun speak(speechOutput: String) {
        if (broken != null) {
            fallback.speak(speechOutput)
            return
        }
        val id = nextId.incrementAndGet()
        inFlight[id] = speechOutput
        pending.incrementAndGet()
        if (!send(VoiceProtocol.ACTION_SPEAK, speechOutput, id)) {
            finish(id, false, "no pude arrancar la voz", false)
            return
        }

        // Si el proceso de la voz muere, nadie avisa: un reloj por frase garantiza que la app
        // diga algo igual. 4 s de base más el tiempo que razonablemente tarda en hablar.
        val timeout = Runnable {
            if (inFlight.containsKey(id)) {
                // no es un fallo definitivo: puede ser que esté bajando el modelo todavía
                finish(id, false, "todavía no está lista", false)
            }
        }
        watchdogs[id] = timeout
        main.postDelayed(timeout, 6000L + 150L * speechOutput.length)
    }

    private fun finish(id: Int, ok: Boolean, reason: String?, fatal: Boolean = false) {
        val text = inFlight.remove(id) ?: return
        watchdogs.remove(id)?.let { main.removeCallbacks(it) }
        if (!ok) {
            if (!fatal) failures += 1
            Log.e(TAG, "la voz de Daniela falló: $reason")
            if (reason != null && reason.isNotBlank()) {
                VoiceStatus.set("La voz de Daniela falló ($reason). Habla la voz del teléfono.")
            }
            if (fatal) broken = reason ?: "no se pudo cargar el motor"
            try { fallback.speak(text) } catch (_: Throwable) {}
        } else {
            failures = 0
        }
        if (pending.decrementAndGet() <= 0) {
            pending.set(0)
            val toRun = whenFinished.toList()
            whenFinished.clear()
            main.post { toRun.forEach { it.run() } }
        }
    }

    override fun stopSpeaking() {
        send(VoiceProtocol.ACTION_STOP, null, 0)
        inFlight.keys.toList().forEach { id ->
            watchdogs.remove(id)?.let { main.removeCallbacks(it) }
            inFlight.remove(id)
        }
        pending.set(0)
        fallback.stopSpeaking()
    }

    override val isSpeaking: Boolean
        get() = pending.get() > 0 || fallback.isSpeaking

    override fun runWhenFinishedSpeaking(runnable: Runnable) {
        if (pending.get() > 0) {
            whenFinished.add(runnable)
        } else {
            fallback.runWhenFinishedSpeaking(runnable)
        }
    }

    override fun cleanup() {
        try { context.unregisterReceiver(receiver) } catch (_: Throwable) {}
        send(VoiceProtocol.ACTION_SHUTDOWN, null, 0)
        fallback.cleanup()
    }

    companion object {
        private val TAG = PiperSpeechDevice::class.simpleName
    }
}
