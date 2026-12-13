package org.stypox.dicio.io.wake.oww

import android.content.Context
import java.io.File

/**
 * The openWakeWord model files ship inside the APK under `assets/oww/`. They are copied to the
 * app's private storage on first use, because the TFLite interpreter loads them from a [File].
 */
object OwwAssets {
    const val ASSET_MEL = "oww/melspectrogram.tflite"
    const val ASSET_EMB = "oww/embedding_model.tflite"
    const val ASSET_WAKE = "oww/hey_sofi.tflite"

    private const val ASSET_VERSION = "oww-2026-12-13"
    private const val STAMP = ".asset-version"

    @Synchronized
    fun files(context: Context): Triple<File, File, File> {
        val dir = File(context.filesDir, "openWakeWord")
        dir.mkdirs()
        val mel = File(dir, "melspectrogram.tflite")
        val emb = File(dir, "embedding_model.tflite")
        val wake = File(dir, "hey_sofi.tflite")
        val stamp = File(dir, STAMP)
        val upToDate = stamp.exists() && stamp.readText() == ASSET_VERSION &&
            mel.exists() && emb.exists() && wake.exists()
        if (!upToDate) {
            copy(context, ASSET_MEL, mel)
            copy(context, ASSET_EMB, emb)
            copy(context, ASSET_WAKE, wake)
            stamp.writeText(ASSET_VERSION)
        }
        return Triple(mel, emb, wake)
    }

    private fun copy(context: Context, assetName: String, target: File) {
        context.assets.open(assetName).use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
    }
}
