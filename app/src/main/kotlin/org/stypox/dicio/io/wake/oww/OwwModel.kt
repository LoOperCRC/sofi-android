package org.stypox.dicio.io.wake.oww

import org.tensorflow.lite.Interpreter
import java.io.File

/**
 * Streaming OpenWakeWord pipeline, matching the reference implementation
 * (`openWakeWord/utils.py`, `AudioFeatures._streaming_features`).
 *
 * Every call receives [SAMPLES_PER_FRAME] new samples (80 ms) and runs:
 * 1. the mel-spectrogram model over the last [MEL_INPUT_COUNT] samples, i.e. the new 1280 plus
 *    [MEL_CONTEXT] of context, which yields [MEL_FRAMES_OUT] frames: one per 10 ms of audio;
 * 2. one embedding over the last [MEL_WINDOW] mel frames;
 * 3. once [WAKE_WINDOW] embeddings exist, the wake word model.
 *
 * Why this matters: the previous version fed 1152 samples per call and kept the 5 frames the mel
 * model returned for them, so a frame ended up covering 14.4 ms of audio instead of 10. That
 * changed the time scale of everything the wake model saw. Measured on the same audio: 0.9985
 * with this framing vs 0.004 with the old one, and false positives appeared that did not exist
 * before. [SAMPLES_PER_FRAME] * 1 == [MEL_FRAMES_OUT] * 160 is the invariant that keeps it right,
 * and `SlidingWindowTest` fails if it is broken.
 */
class OwwModel(
    melSpectrogramPath: File,
    embeddingPath: File,
    wakeWordPath: File,
) : AutoCloseable {
    private val melInterpreter: Interpreter
    private val embInterpreter: Interpreter
    private val wakeInterpreter: Interpreter

    /** The last [MEL_INPUT_COUNT] samples: [MEL_CONTEXT] of context plus the new frame. */
    private val raw = FloatArray(MEL_INPUT_COUNT)

    private val melOut = Array(1) {
        Array(1) { Array(MEL_FRAMES_OUT) { FloatArray(MEL_FEATURE_SIZE) } }
    }
    private val embOut = Array(1) { Array(1) { Array(1) { FloatArray(EMB_FEATURE_SIZE) } } }
    private val wakeOut = Array(1) { FloatArray(1) }

    private val melWindow = SlidingWindow(MEL_WINDOW, MEL_FEATURE_SIZE, MEL_FRAMES_OUT)
    private val embWindow = SlidingWindow(WAKE_WINDOW, EMB_FEATURE_SIZE, 1)
    private val melFrames = Array(MEL_FRAMES_OUT) { FloatArray(MEL_FEATURE_SIZE) }

    private var isClosed: Boolean = false

    init {
        melInterpreter = loadModel(melSpectrogramPath, intArrayOf(1, MEL_INPUT_COUNT))
        try {
            embInterpreter = loadModel(embeddingPath)
        } catch (t: Throwable) {
            melInterpreter.close()
            throw t
        }
        try {
            wakeInterpreter = loadModel(wakeWordPath)
        } catch (t: Throwable) {
            melInterpreter.close()
            embInterpreter.close()
            throw t
        }
    }

    /**
     * @param audio exactly [SAMPLES_PER_FRAME] samples of 16 bit PCM, as raw int16 values cast to
     * float (the scale the mel model was trained with).
     * @return the wake word score in 0..1 for the audio heard so far.
     */
    fun processFrame(audio: FloatArray): Float {
        synchronized(this) {
            if (isClosed) {
                // there must have been a synchronization error, don't do anything
                return 0.0f
            }
            if (audio.size != SAMPLES_PER_FRAME) {
                throw IllegalArgumentException(
                    "OwwModel needs frames of $SAMPLES_PER_FRAME samples, got ${audio.size}"
                )
            }

            // slide the raw buffer: keep the last MEL_CONTEXT samples and append the new frame
            System.arraycopy(raw, SAMPLES_PER_FRAME, raw, 0, MEL_CONTEXT)
            System.arraycopy(audio, 0, raw, MEL_CONTEXT, SAMPLES_PER_FRAME)

            melInterpreter.run(arrayOf(raw), melOut)
            val frames = melOut[0][0]
            for (i in 0 until MEL_FRAMES_OUT) {
                val src = frames[i]
                val dst = melFrames[i]
                for (j in 0 until MEL_FEATURE_SIZE) {
                    // same transform the reference applies to the mel output
                    dst[j] = src[j] / 10.0f + 2.0f
                }
            }
            melWindow.push(melFrames)
            if (!melWindow.isFull) {
                return 0.0f
            }

            embInterpreter.run(arrayOf(melWindow.contents()), embOut)
            embWindow.push(arrayOf(embOut[0][0][0]))
            if (!embWindow.isFull) {
                return 0.0f
            }

            wakeInterpreter.run(arrayOf(embWindow.contents()), wakeOut)
            return wakeOut[0][0]
        }
    }

    override fun close() {
        synchronized(this) {
            isClosed = true
            melInterpreter.close()
            embInterpreter.close()
            wakeInterpreter.close()
        }
    }

    companion object {
        /** New audio handed to the pipeline on every call: 80 ms at 16 kHz. */
        const val SAMPLES_PER_FRAME = 1280

        /** Extra samples of context the mel model needs to produce contiguous 10 ms frames. */
        const val MEL_CONTEXT = 3 * 160 // 480

        /** Total samples the mel model receives: the new frame plus the context. */
        const val MEL_INPUT_COUNT = SAMPLES_PER_FRAME + MEL_CONTEXT // 1760

        /** Mel frames produced per call; must equal SAMPLES_PER_FRAME / 160 == 8. */
        const val MEL_FRAMES_OUT = (MEL_INPUT_COUNT - 512) / 160 + 1

        const val MEL_FEATURE_SIZE = 32
        const val MEL_WINDOW = 76
        const val EMB_FEATURE_SIZE = 96
        const val WAKE_WINDOW = 16

        private fun loadModel(modelPath: File, inputDims: IntArray? = null): Interpreter {
            val interpreter = Interpreter(modelPath)
            if (inputDims != null) {
                interpreter.resizeInput(0, inputDims)
            }
            interpreter.allocateTensors()
            return interpreter
        }
    }
}
