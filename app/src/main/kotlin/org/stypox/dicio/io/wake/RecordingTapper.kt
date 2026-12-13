package org.stypox.dicio.io.wake

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.RandomAccessFile

/**
 * Writes the audio the wake service is already listening to into a WAV file.
 *
 * "Hey Sofi, graba audio" cannot open a second microphone: on Android the recorder and the wake
 * service would fight over it, and the wake word would stop working exactly when the user needs it
 * to say "detener la grabación". So recording taps the frames the wake service already reads.
 * Consequence worth knowing: the recording is 16 kHz mono, the same quality the detector uses.
 */
object RecordingTapper {
    private const val SAMPLE_RATE = 16000

    private var file: File? = null
    private var out: RandomAccessFile? = null
    private var samples: Long = 0

    @get:Synchronized
    val isRecording: Boolean
        get() = out != null

    @Synchronized
    fun start(context: Context): File {
        finish()
        val dir = File(context.filesDir, "grabaciones").apply { mkdirs() }
        val target = File(dir, "sofi-" + System.currentTimeMillis() + ".wav")
        val raf = RandomAccessFile(target, "rw")
        raf.setLength(0)
        raf.write(header(0))
        file = target
        out = raf
        samples = 0
        return target
    }

    @Synchronized
    fun writeFrame(pcm: ShortArray) {
        val raf = out ?: return
        val bytes = ByteArray(pcm.size * 2)
        var i = 0
        for (sample in pcm) {
            bytes[i++] = (sample.toInt() and 0xFF).toByte()
            bytes[i++] = ((sample.toInt() shr 8) and 0xFF).toByte()
        }
        try {
            raf.write(bytes)
            samples += pcm.size
        } catch (t: Throwable) {
            finish()
        }
    }

    /**
     * Finishes the recording and copies it somewhere Leo can find it: the phone's Music folder
     * (visible in Files and in any music player), falling back to the app's own folder.
     *
     * @return the published file, or `null` if nothing was being recorded.
     */
    @Synchronized
    fun stop(context: Context): File? {
        val finished = finish() ?: return null
        return publish(context, finished)
    }

    /** Closes the file without publishing it anywhere. */
    @Synchronized
    private fun finish(): File? {
        val raf = out ?: return null
        val target = file
        out = null
        file = null
        return try {
            raf.seek(0)
            raf.write(header(samples))
            raf.close()
            target
        } catch (t: Throwable) {
            null
        }
    }

    private fun publish(context: Context, source: File): File {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, source.name)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/x-wav")
                    put(MediaStore.Audio.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MUSIC + "/Sofi")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return source
                resolver.openOutputStream(uri)?.use { out ->
                    source.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                source.delete()
                File(Environment.DIRECTORY_MUSIC + "/Sofi", source.name)
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                    "Sofi",
                ).apply { mkdirs() }
                val dest = File(dir, source.name)
                source.copyTo(dest, overwrite = true)
                source.delete()
                MediaScannerConnection.scanFile(
                    context, arrayOf(dest.absolutePath), arrayOf("audio/x-wav"), null
                )
                dest
            }
        } catch (t: Throwable) {
            source
        }
    }

    private fun header(sampleCount: Long): ByteArray {
        val dataSize = (sampleCount * 2).toInt()
        val out = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray())
        out.putInt(36 + dataSize)
        out.put("WAVE".toByteArray())
        out.put("fmt ".toByteArray())
        out.putInt(16)
        out.putShort(1)
        out.putShort(1)
        out.putInt(SAMPLE_RATE)
        out.putInt(SAMPLE_RATE * 2)
        out.putShort(2)
        out.putShort(16)
        out.put("data".toByteArray())
        out.putInt(dataSize)
        return out.array()
    }
}
