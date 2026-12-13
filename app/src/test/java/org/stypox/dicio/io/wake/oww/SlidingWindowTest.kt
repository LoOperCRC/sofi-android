package org.stypox.dicio.io.wake.oww

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

/**
 * Locks down the mel framing that makes the wake word work.
 *
 * The wake word failed on Leo's phone for weeks because the mel model was fed 1152 samples per
 * call and only the 5 frames it returned were kept, so each frame ended up covering 14.4 ms of
 * audio instead of 10 ms. With the reference framing the same audio scores 0.9985; with that one,
 * 0.004. These tests fail if the framing is ever changed back.
 */
class SlidingWindowTest : StringSpec({
    "the frame cadence matches the mel model's 10 ms hop" {
        // 1280 samples of new audio must produce 8 mel frames of 160 samples each
        (OwwModel.MEL_FRAMES_OUT * 160) shouldBe OwwModel.SAMPLES_PER_FRAME
        OwwModel.SAMPLES_PER_FRAME shouldBe 1280
        OwwModel.MEL_CONTEXT shouldBe 480
        OwwModel.MEL_INPUT_COUNT shouldBe 1760
        OwwModel.MEL_FRAMES_OUT shouldBe 8
        OwwModel.MEL_WINDOW shouldBe 76
        OwwModel.WAKE_WINDOW shouldBe 16
    }

    "the mel window is only full once 76 frames exist" {
        val window = SlidingWindow(OwwModel.MEL_WINDOW, 32, OwwModel.MEL_FRAMES_OUT)
        repeat(9) { window.push(Array(OwwModel.MEL_FRAMES_OUT) { FloatArray(32) }) }
        window.isFull shouldBe false // 9 * 8 = 72 frames, still short of 76
        window.push(Array(OwwModel.MEL_FRAMES_OUT) { FloatArray(32) })
        window.isFull shouldBe true // 80 frames, the last 76 are kept
    }

    "the window keeps the most recent frames in order" {
        val window = SlidingWindow(OwwModel.MEL_WINDOW, 1, OwwModel.MEL_FRAMES_OUT)
        var next = 0f
        repeat(12) {
            window.push(Array(OwwModel.MEL_FRAMES_OUT) {
                floatArrayOf(next).also { next += 1f }
            })
        }
        // 12 * 8 = 96 frames pushed, so the window holds frames 20..95
        window.contents().first()[0] shouldBe 20f
        window.contents().last()[0] shouldBe 95f
    }

    "pushing the wrong number of frames is rejected" {
        val window = SlidingWindow(16, 96, 1)
        val threw = try {
            window.push(Array(2) { FloatArray(96) })
            false
        } catch (e: IllegalArgumentException) {
            true
        }
        threw shouldBe true
        window.pushes shouldBe 0
        window.isFull shouldNotBe true
    }
})
