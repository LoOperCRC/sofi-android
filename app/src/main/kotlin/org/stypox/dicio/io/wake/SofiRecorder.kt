package org.stypox.dicio.io.wake

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Records the mic audio that WakeService already captures (16 kHz mono) into a WAV file. */
object SofiRecorder {
    private val lock = Any()
    private var raf: RandomAccessFile? = null
    private var file: File? = null
    private var bytes = 0L
    @Volatile private var recording = false
    @Volatile var lastSavedName: String? = null

    fun isRecording() = recording

    fun start(ctx: Context) = synchronized(lock) {
        if (recording) return@synchronized
        try {
            val f = File(ctx.cacheDir, "sofi-rec.wav")
            val r = RandomAccessFile(f, "rw")
            r.setLength(0)
            r.write(ByteArray(44))
            raf = r; file = f; bytes = 0; recording = true
        } catch (t: Throwable) {
            Log.e("SofiRecorder", "start", t)
            recording = false
        }
    }

    fun write(audio: ShortArray, n: Int) {
        if (!recording) return
        synchronized(lock) {
            val r = raf ?: return
            try {
                val bb = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until n) bb.putShort(audio[i])
                r.write(bb.array())
                bytes += n * 2
            } catch (t: Throwable) {
                Log.e("SofiRecorder", "write", t)
            }
        }
    }

    /** Returns the saved file name, or null if nothing was recording / save failed. */
    fun stop(ctx: Context): String? = synchronized(lock) {
        if (!recording) return@synchronized null
        recording = false
        val r = raf; val f = file
        raf = null; file = null
        if (r == null || f == null) return@synchronized null
        try {
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()); h.putInt((36 + bytes).toInt())
            h.put("WAVEfmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(1)
            h.putInt(16000); h.putInt(32000); h.putShort(2); h.putShort(16)
            h.put("data".toByteArray()); h.putInt(bytes.toInt())
            r.seek(0); r.write(h.array()); r.close()
            val name = "Sofi-" + SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.US).format(Date()) + ".wav"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cv = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/x-wav")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Sofi")
                }
                val uri = ctx.contentResolver.insert(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cv)!!
                ctx.contentResolver.openOutputStream(uri)!!.use { out ->
                    f.inputStream().use { it.copyTo(out) }
                }
            } else {
                val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "Sofi")
                dir.mkdirs()
                f.copyTo(File(dir, name), overwrite = true)
            }
            f.delete()
            lastSavedName = name
            name
        } catch (t: Throwable) {
            Log.e("SofiRecorder", "stop", t)
            null
        }
    }
}
