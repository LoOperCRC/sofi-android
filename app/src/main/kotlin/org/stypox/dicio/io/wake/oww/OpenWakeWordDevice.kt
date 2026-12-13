package org.stypox.dicio.io.wake.oww

import android.content.Context
import android.net.Uri
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.stypox.dicio.io.wake.WakeDevice
import org.stypox.dicio.io.wake.WakeDiagnostics
import org.stypox.dicio.io.wake.WakeState
import java.io.File
import java.io.IOException

/**
 * OpenWakeWord wake word device for Sofi.
 *
 * The three model files (mel spectrogram, embedding, hey sofi) ship inside the APK under
 * `assets/oww/`, so the wake word never depends on a download or on the network. The previous
 * version downloaded them from a GitHub release on first run, which was one more way for the
 * detector to end up "not ready" on a fresh install.
 *
 * A custom model picked by the user (`userwake.tflite`) still takes precedence.
 */
class OpenWakeWordDevice(
    @param:ApplicationContext private val appContext: Context,
) : WakeDevice {
    private val _state: MutableStateFlow<WakeState>
    override val state: StateFlow<WakeState>

    private val userWakeFile = userWakeFile(appContext)
    private val userWakeFileExists = userWakeFile.exists()

    private var model: OwwModel? = null
    private var modelFiles: Array<File>? = null

    private val scope = CoroutineScope(Dispatchers.IO)

    init {
        _state = MutableStateFlow(WakeState.NotLoaded)
        state = _state
    }

    /** Kept for interface compatibility: the models are bundled, there is nothing to download. */
    override fun download() {
        _state.value = WakeState.NotLoaded
    }

    private fun modelFiles(): Array<File> {
        modelFiles?.let { return it }
        val (mel, emb, wake) = OwwAssets.files(appContext)
        return arrayOf(mel, emb, wake).also { modelFiles = it }
    }

    override fun processFrame(audio16bitPcm: ShortArray): Boolean {
        if (audio16bitPcm.size != OwwModel.SAMPLES_PER_FRAME) {
            throw IllegalArgumentException(
                "OwwModel can only process audio frames of ${OwwModel.SAMPLES_PER_FRAME} samples"
            )
        }

        if (model == null) {
            if (_state.value !is WakeState.NotLoaded && _state.value !is WakeState.ErrorLoading) {
                throw IOException("Model is not available")
            }
            try {
                _state.value = WakeState.Loading
                val (mel, emb, wake) = modelFiles()
                model = OwwModel(
                    mel,
                    emb,
                    if (userWakeFileExists) userWakeFile else wake,
                )
                _state.value = WakeState.Loaded
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to load model", t)
                _state.value = WakeState.ErrorLoading(t)
                throw t
            }
        }

        val audio = FloatArray(OwwModel.SAMPLES_PER_FRAME)
        for (i in audio.indices) {
            // raw int16 scale, the one the mel model was trained with
            audio[i] = audio16bitPcm[i].toFloat()
        }

        val score = model!!.processFrame(audio)
        WakeDiagnostics.noteScore(appContext, score)
        return score > WakeDiagnostics.threshold(appContext)
    }

    override fun frameSize(): Int = OwwModel.SAMPLES_PER_FRAME

    override fun isOccupyingResources(): Boolean = model != null

    override fun destroy() {
        model?.close()
        model = null
        scope.cancel()
    }

    override fun isHeyDicio(): Boolean = !userWakeFileExists

    companion object {
        val TAG = OpenWakeWordDevice::class.simpleName

        private fun userWakeFile(context: Context) =
            File(context.filesDir, "openWakeWord/userwake.tflite")

        suspend fun addUserWakeFile(context: Context, source: Uri) {
            // Use a partial file to ensure atomicity
            val userWakeFile = userWakeFile(context)
            withContext(Dispatchers.IO) {
                val partialFile = File.createTempFile(userWakeFile.name, ".part", context.cacheDir)
                val inputStream = context.contentResolver.openInputStream(source)
                if (inputStream != null) {
                    inputStream.use { source ->
                        partialFile.outputStream().use {
                            source.copyTo(it)
                        }
                    }

                    // Remove the previous file if it already exists
                    userWakeFile.delete()
                    userWakeFile.parentFile?.mkdirs()
                    val renameOk = partialFile.renameTo(userWakeFile)
                    if (!renameOk) {
                        throw IOException("Cannot rename partial file $partialFile to actual file $userWakeFile")
                    }
                }
            }
        }

        suspend fun removeUserWakeFile(context: Context) {
            withContext(Dispatchers.IO) {
                userWakeFile(context).delete()
            }
        }
    }
}
