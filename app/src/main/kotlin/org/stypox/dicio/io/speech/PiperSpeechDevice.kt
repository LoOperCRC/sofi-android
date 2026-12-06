package org.stypox.dicio.io.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.SherpaLib
import org.dicio.skill.context.SpeechOutputDevice
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream

/**
 * Sofi: voz Piper (es_AR daniela, high) offline con sherpa-onnx.
 * La primera vez baja el modelo (unos 115 MB) y mientras tanto habla con la voz de Android.
 */
class PiperSpeechDevice(private val context: Context, locale: Locale) : SpeechOutputDevice {
    private val fallback = AndroidTtsSpeechDevice(context, locale)
    private val main = Handler(Looper.getMainLooper())
    private val loader = Executors.newSingleThreadExecutor()
    private val player = Executors.newSingleThreadExecutor()
    private val pending = AtomicInteger(0)
    private val generation = AtomicInteger(0)
    private val whenFinished = CopyOnWriteArrayList<Runnable>()

    @Volatile private var tts: OfflineTts? = null
    @Volatile private var track: AudioTrack? = null
    @Volatile private var released = false

    init {
        loader.execute { loadModel() }
    }

    private fun toast(text: String) {
        main.post { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    }

    private fun loadModel() {
        try {
            val root = File(context.filesDir, "piper")
            val dir = File(root, "voz")
            val ok = File(root, "voz.ok")
            if (!ok.exists()) {
                toast("Sofi: descargando su voz (125 MB), un momento. Mientras tanto usa la voz del teléfono.")
                root.mkdirs()
                dir.deleteRecursively()
                downloadAndUnzip(root)
                ok.writeText("ok")
            }
            if (released) return
            val lib = File(dir, "libsherpa-onnx-jni.so")
            lib.setReadOnly()
            SherpaLib.path = lib.absolutePath
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = File(dir, "es_AR-daniela-high.onnx").absolutePath,
                        tokens = File(dir, "tokens.txt").absolutePath,
                        dataDir = File(dir, "espeak-ng-data").absolutePath,
                    ),
                    numThreads = 4,
                    debug = false,
                    provider = "cpu",
                )
            )
            val engine = OfflineTts(config = config)
            if (released) {
                engine.release()
                return
            }
            tts = engine
            if (!File(root, "voz.avisada").exists()) {
                File(root, "voz.avisada").writeText("1")
                toast("Sofi: su voz nueva está lista.")
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Piper load failed", t)
            toast("Sofi: no pude cargar su voz nueva (${t.javaClass.simpleName}). Uso la voz del teléfono.")
            // borra una descarga a medias para reintentar la próxima vez
            try { File(File(context.filesDir, "piper"), "voz.ok").delete() } catch (_: Throwable) {}
        }
    }

    private fun downloadAndUnzip(root: File) {
        val conn = URL(MODEL_URL).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 20000
        conn.readTimeout = 30000
        conn.connect()
        if (conn.responseCode != 200) throw RuntimeException("HTTP ${conn.responseCode}")
        val rootPath = root.canonicalPath
        ZipInputStream(conn.inputStream.buffered()).use { zin ->
            var entry = zin.nextEntry
            while (entry != null) {
                val out = File(root, entry.name)
                if (!out.canonicalPath.startsWith(rootPath + File.separator)) {
                    throw SecurityException("bad zip entry")
                }
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { fos -> zin.copyTo(fos, 64 * 1024) }
                }
                entry = zin.nextEntry
            }
        }
        conn.disconnect()
    }

    override fun speak(speechOutput: String) {
        val engine = tts
        if (engine == null) {
            fallback.speak(speechOutput)
            return
        }
        val myGen = generation.get()
        pending.incrementAndGet()
        player.execute {
            try {
                if (myGen == generation.get() && !released) {
                    synthesizeAndPlay(engine, speechOutput, myGen)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Piper speak failed", t)
            } finally {
                if (pending.decrementAndGet() == 0) {
                    val toRun = whenFinished.toList()
                    whenFinished.clear()
                    main.post { toRun.forEach { it.run() } }
                }
            }
        }
    }

    private fun synthesizeAndPlay(engine: OfflineTts, text: String, myGen: Int) {
        val sr = engine.sampleRate()
        val minBuf = AudioTrack.getMinBufferSize(
            sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT
        )
        val at = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, sr * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = at
        var written = 0L
        try {
            at.play()
            engine.generateWithCallback(text, 0, 1.0f) { samples ->
                if (myGen != generation.get() || released) {
                    0
                } else {
                    at.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                    written += samples.size
                    1
                }
            }
            // wait until everything written has been played (or we are stopped)
            val deadline = System.currentTimeMillis() + written * 1000L / sr + 1500L
            while (myGen == generation.get() && !released &&
                at.playbackHeadPosition < written &&
                System.currentTimeMillis() < deadline
            ) {
                Thread.sleep(20)
            }
        } finally {
            try { at.stop() } catch (_: Throwable) {}
            at.release()
            if (track === at) track = null
        }
    }

    override fun stopSpeaking() {
        generation.incrementAndGet()
        try { track?.pause(); track?.flush() } catch (_: Throwable) {}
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
        released = true
        generation.incrementAndGet()
        val engine = tts
        tts = null
        player.execute { try { engine?.release() } catch (_: Throwable) {} }
        player.shutdown()
        loader.shutdown()
        fallback.cleanup()
    }

    companion object {
        private val TAG = PiperSpeechDevice::class.simpleName
        const val MODEL_URL =
            "https://github.com/LoOperCRC/sofi-android/releases/download/models-v1/sofi-voz-v2.zip"
    }
}
