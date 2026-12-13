package org.stypox.dicio.io.wake.oww

/**
 * A fixed-size window holding the most recent [size] frames of [frameLength] floats, where every
 * [push] adds [step] new frames at the end and drops [step] from the front.
 *
 * This mirrors how openWakeWord's reference streaming keeps its mel-spectrogram and embedding
 * buffers: frames are appended and the model is fed "the last N", so shifting by whole steps is
 * equivalent to appending and slicing.
 */
class SlidingWindow(val size: Int, val frameLength: Int, val step: Int) {
    private val frames: Array<FloatArray> = Array(size) { FloatArray(frameLength) }

    /** How many times [push] was called. */
    var pushes: Int = 0
        private set

    /** Whether the window holds enough audio to run the next model. */
    val isFull: Boolean
        get() = pushes * step >= size

    fun push(newFrames: Array<FloatArray>) {
        require(newFrames.size == step) {
            "expected $step frames, got ${newFrames.size}"
        }
        require(step in 1..size) { "step $step does not fit in a window of $size" }
        System.arraycopy(frames, step, frames, 0, size - step)
        for (i in 0 until step) {
            newFrames[i].copyInto(frames[size - step + i])
        }
        pushes++
    }

    /** The window contents, oldest frame first. Callers must not modify it. */
    fun contents(): Array<FloatArray> = frames
}
