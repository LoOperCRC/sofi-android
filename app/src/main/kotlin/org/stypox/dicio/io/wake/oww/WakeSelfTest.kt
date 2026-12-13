package org.stypox.dicio.io.wake.oww

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.stypox.dicio.io.wake.WakeDiagnostics
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runs a phrase that is bundled with the app ("hey Sofi", spoken by the Argentine voice) through
 * the real on-device pipeline and reports the highest score.
 *
 * This is the check that answers "does the engine work on this phone?" without depending on the
 * user's voice or on a desktop: if the bundled phrase does not score above the threshold, the
 * problem is the engine or the model; if it does and live speech does not, the problem is the
 * microphone.
 */
object WakeSelfTest {
    private const val ASSET_PCM = "selftest/hey_sofi.pcm"

    data class Result(
        val maxScore: Float,
        val frames: Int,
        val millisPerFrame: Double,
        val threshold: Float,
    ) {
        val passed: Boolean get() = maxScore > threshold
    }

    suspend fun run(context: Context): Result = withContext(Dispatchers.Default) {
        val threshold = WakeDiagnostics.threshold(context)
        val pcm = readPcm(context)
        val (mel, emb, wake) = OwwAssets.files(context)
        val model = OwwModel(mel, emb, wake)
        try {
            val frame = FloatArray(OwwModel.SAMPLES_PER_FRAME)
            var offset = 0
            var maxScore = 0f
            var frames = 0
            val started = System.nanoTime()
            while (offset + OwwModel.SAMPLES_PER_FRAME <= pcm.size) {
                for (i in frame.indices) {
                    frame[i] = pcm[offset + i].toFloat()
                }
                val score = model.processFrame(frame)
                if (score > maxScore) maxScore = score
                offset += OwwModel.SAMPLES_PER_FRAME
                frames++
            }
            val millisPerFrame = if (frames == 0) 0.0 else
                (System.nanoTime() - started) / 1_000_000.0 / frames
            Result(maxScore, frames, millisPerFrame, threshold)
        } finally {
            model.close()
        }
    }

    private fun readPcm(context: Context): ShortArray {
        val bytes = context.assets.open(ASSET_PCM).use { it.readBytes() }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val out = ShortArray(buffer.remaining())
        buffer.get(out)
        return out
    }
}
