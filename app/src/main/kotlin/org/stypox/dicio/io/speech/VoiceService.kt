package org.stypox.dicio.io.speech

import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.SherpaLib
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipInputStream

/**
 * Voz de Daniela (Piper + sherpa-onnx) viviendo en su propio proceso (`:voice`).
 *
 * Por qué aparte: en la v7.0 la app se cerraba sola justo cuando iba a hablar, y no había forma
 * de saber si fue el motor nativo o el AudioTrack. Acá, si el motor se cae, se cae este proceso:
 * la app sigue abierta y el aviso llega a la pantalla principal por un broadcast.
 */
class VoiceService : Service() {

    private val worker = Executors.newSingleThreadExecutor()
    private val stopRequested = AtomicBoolean(false)
    // Si llega una frase nueva, las viejas que quedaron en cola ya no se dicen: si no, después
    // de una descarga larga Sofi contestaría cosas que Leo preguntó hace minutos.
    private val latestId = AtomicLong(0)

    @Volatile private var engine: OfflineTts? = null
    @Volatile private var loadError: String? = null

    override fun onBind(intent: Intent?): android.os.IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            VoiceProtocol.ACTION_SPEAK -> {
                val text = intent.getStringExtra(VoiceProtocol.EXTRA_TEXT).orEmpty()
                val id = intent.getLongExtra(VoiceProtocol.EXTRA_ID, 0L)
                latestId.set(id)
                stopRequested.set(false)
                worker.execute { speak(text, id) }
            }
            VoiceProtocol.ACTION_WARM -> worker.execute { ensureEngine() }
            VoiceProtocol.ACTION_STOP -> stopRequested.set(true)
            VoiceProtocol.ACTION_SHUTDOWN -> {
                worker.execute { releaseEngine() }
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseEngine()
        worker.shutdown()
        super.onDestroy()
    }

    private fun report(status: String) {
        sendBroadcast(
            Intent(VoiceProtocol.ACTION_STATUS)
                .setPackage(packageName)
                .putExtra(VoiceProtocol.EXTRA_STATUS, status)
        )
    }

    private fun reportDone(id: Long, ok: Boolean, reason: String?, fatal: Boolean = false) {
        sendBroadcast(
            Intent(VoiceProtocol.ACTION_DONE)
                .setPackage(packageName)
                .putExtra(VoiceProtocol.EXTRA_ID, id)
                .putExtra(VoiceProtocol.EXTRA_OK, ok)
                .putExtra(VoiceProtocol.EXTRA_REASON, reason)
                .putExtra(VoiceProtocol.EXTRA_FATAL, fatal)
        )
    }

    private fun speak(text: String, id: Long) {
        if (id != latestId.get()) {
            // quedó vieja mientras esperaba: se avisa que terminó y no se dice nada
            reportDone(id, true, null)
            return
        }
        try {
            val e = ensureEngine()
            if (e == null) {
                // el motor no se puede cargar: no tiene sentido volver a intentarlo
                reportDone(id, false, loadError ?: "no se pudo cargar el motor", fatal = true)
                return
            }
            val sr = e.sampleRate()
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
            var written = 0L
            try {
                at.play()
                e.generateWithCallback(text, 0, 1.0f) { samples ->
                    if (stopRequested.get() || id != latestId.get()) {
                        0
                    } else {
                        at.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                        written += samples.size
                        1
                    }
                }
                if (written == 0L) throw IllegalStateException("el motor no devolvió audio")
                val deadline = System.currentTimeMillis() + written * 1000L / sr + 1500L
                while (!stopRequested.get() && id == latestId.get() && at.playbackHeadPosition < written &&
                    System.currentTimeMillis() < deadline
                ) {
                    Thread.sleep(20)
                }
            } finally {
                try { at.stop() } catch (_: Throwable) {}
                at.release()
            }
            reportDone(id, true, null)
        } catch (t: Throwable) {
            Log.e(TAG, "no pude hablar", t)
            reportDone(id, false, "${t.javaClass.simpleName}: ${t.message}")
        }
    }

    @Synchronized
    private fun ensureEngine(): OfflineTts? {
        engine?.let { return it }
        loadError?.let { return null }
        try {
            val root = File(filesDir, "piper")
            val dir = File(root, "voz")
            val ok = File(root, "voz.ok")
            if (!ok.exists()) {
                report("Descargando la voz de Daniela (125 MB). Mientras tanto habla la voz del teléfono.")
                root.mkdirs()
                dir.deleteRecursively()
                downloadAndUnzip(root)
                ok.writeText("ok")
            }
            val lib = File(dir, "libsherpa-onnx-jni.so")
            if (lib.exists()) {
                lib.setReadOnly()
                SherpaLib.path = lib.absolutePath
            }
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = File(dir, "es_AR-daniela-high.onnx").absolutePath,
                        tokens = File(dir, "tokens.txt").absolutePath,
                        dataDir = File(dir, "espeak-ng-data").absolutePath,
                    ),
                    numThreads = 2,
                    debug = false,
                    provider = "cpu",
                )
            )
            val e = OfflineTts(config = config)
            // Prueba de verdad antes de confiar en el motor: si no sintetiza una palabra corta,
            // no se usa y la app habla con la voz del teléfono.
            val probe = e.generate("Hola.", 0, 1.0f)
            if (probe.samples.isEmpty()) {
                throw IllegalStateException("la prueba de voz no devolvió audio")
            }
            engine = e
            report("Voz de Daniela lista (${e.sampleRate()} Hz).")
            return e
        } catch (t: Throwable) {
            Log.e(TAG, "no pude cargar la voz", t)
            loadError = "${t.javaClass.simpleName}: ${t.message}"
            report("No pude cargar la voz de Daniela ($loadError). Habla la voz del teléfono.")
            try { File(File(filesDir, "piper"), "voz.ok").delete() } catch (_: Throwable) {}
            return null
        }
    }

    private fun releaseEngine() {
        val e = engine
        engine = null
        try { e?.release() } catch (_: Throwable) {}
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

    companion object {
        private val TAG = VoiceService::class.simpleName
        const val MODEL_URL =
            "https://github.com/LoOperCRC/sofi-android/releases/download/models-v1/sofi-voz-v2.zip"
    }
}
