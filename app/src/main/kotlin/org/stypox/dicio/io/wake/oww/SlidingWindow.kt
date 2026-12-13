package org.stypox.dicio.io.wake.oww

/**
 * A fixed-size window holding the most recent [size] frames of [frameLength] floats, oldest first.
 *
 * Every [push] appends [step] frames and drops the same number from the front, which is what
 * openWakeWord's reference streaming does: it appends the mel frames it just computed and feeds the
 * model "the last 76". The shifting is done one frame at a time on purpose: shifting by a whole
 * step leaves the window misaligned whenever [size] is not a multiple of [step] (76 is not a
 * multiple of 8) and silently drops the wrong frames. `SlidingWindowTest` pins this down.
 */
class SlidingWindow(val size: Int, val frameLength: Int, val step: Int) {
    private val frames: Array<FloatArray> = Array(size) { FloatArray(frameLength) }

    /** How many frames have been pushed, not how many times [push] was called. */
    var pushed: Int = 0
        private set

    /** Whether the window holds enough frames to run the next model. */
    val isFull: Boolean
        get() = pushed >= size

    fun push(newFrames: Array<FloatArray>) {
        require(newFrames.size == step) {
            "expected $step frames, got ${newFrames.size}"
        }
        require(step in 1..size) { "step $step does not fit in a window of $size" }
        for (frame in newFrames) {
            // Copy the values, not the array references: shifting references leaves the same
            // FloatArray reachable from several slots, and writing the new frame then changes
            // every slot that shares it.
            for (i in 0 until size - 1) {
                frames[i + 1].copyInto(frames[i])
            }
            frame.copyInto(frames[size - 1])
            pushed++
        }
    }

    /** The window contents, oldest frame first. Callers must not modify it. */
    fun contents(): Array<FloatArray> = frames
}
