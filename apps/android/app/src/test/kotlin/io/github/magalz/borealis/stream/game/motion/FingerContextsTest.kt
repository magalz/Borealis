package io.github.magalz.borealis.stream.game.motion

import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.binding.input.touch.TouchContext
import io.github.magalz.borealis.stream.TouchMode
import io.github.magalz.borealis.stream.game.session
import org.junit.Test

/**
 * What the two touch contexts are told, in order, by recorders that stand in their place in the
 * array of the activity.
 */
internal class FingerContextsTest : MotionTestBase() {
    /** A touch context that writes down what it is asked in [calls]. */
    private class Recorder(
        override val actionIndex: Int,
        private val calls: MutableList<String>,
    ) : TouchContext {
        override var isCancelled = false

        override fun setPointerCount(pointerCount: Int) {
            calls += "$actionIndex count $pointerCount"
        }

        override fun touchDownEvent(
            eventX: Int,
            eventY: Int,
            eventTime: Long,
            isNewFinger: Boolean,
        ): Boolean {
            val finger = if (isNewFinger) "new finger" else "same finger"
            calls += "$actionIndex down $eventX,$eventY at $eventTime, $finger"
            return true
        }

        override fun touchMoveEvent(eventX: Int, eventY: Int, eventTime: Long): Boolean {
            calls += "$actionIndex move $eventX,$eventY at $eventTime"
            return true
        }

        override fun touchUpEvent(eventX: Int, eventY: Int, eventTime: Long) {
            calls += "$actionIndex up $eventX,$eventY at $eventTime"
        }

        override fun cancelTouch() {
            calls += "$actionIndex cancel"
        }
    }

    private val calls = mutableListOf<String>()

    private val both = listOf(100f to 100f, 200f to 150f)

    // Direct touch, with a recorder for each of the two fingers. A change of mode builds the
    // contexts again, so the recorders go in after it.
    private fun recorded() {
        streaming()
        rig.session.setTouchMode(TouchMode.DIRECT)
        val contexts = rig.field<Array<TouchContext?>>("touchContextMap")
        for (i in contexts.indices) contexts[i] = Recorder(i, calls)
    }

    private fun twoFingers(action: Int, index: Int, at: Long) =
        fingerEvent(action, both, index) { eventTime = at }

    private fun twoDown() {
        touch(streamView, finger(MotionEvent.ACTION_DOWN, 100f, 100f, TIME))
        touch(streamView, twoFingers(MotionEvent.ACTION_POINTER_DOWN, 1, TIME + 10))
        calls.clear()
    }

    @Test
    fun `each context learns how many fingers are down before the finger starts its touch`() {
        recorded()

        touch(streamView, finger(MotionEvent.ACTION_DOWN, 100f, 100f, TIME))

        assertThat(calls)
            .containsExactly("0 count 1", "1 count 1", "0 down 100,100 at $TIME, new finger")
            .inOrder()
        calls.clear()

        touch(streamView, twoFingers(MotionEvent.ACTION_POINTER_DOWN, 1, TIME + 10))

        assertThat(calls)
            .containsExactly("0 count 2", "1 count 2", "1 down 200,150 at ${TIME + 10}, new finger")
            .inOrder()
    }

    @Test
    fun `after the lift of the second finger its touch ends and one finger is left`() {
        recorded()
        twoDown()

        touch(streamView, twoFingers(MotionEvent.ACTION_POINTER_UP, 1, TIME + 20))

        assertThat(calls)
            .containsExactly("1 up 200,150 at ${TIME + 20}", "0 count 1", "1 count 1")
            .inOrder()
    }

    @Test
    fun `after the lift of the first finger the second takes its place, and is no new finger`() {
        recorded()
        twoDown()

        touch(streamView, twoFingers(MotionEvent.ACTION_POINTER_UP, 0, TIME + 20))

        assertThat(calls)
            .containsExactly(
                "0 up 100,100 at ${TIME + 20}",
                "0 count 1",
                "1 count 1",
                "0 down 200,150 at ${TIME + 20}, same finger",
            )
            .inOrder()
    }

    @Test
    fun `a touch that is cancelled is not taken over by the second finger`() {
        recorded()
        twoDown()
        (rig.field<Array<TouchContext?>>("touchContextMap")[0] as Recorder).isCancelled = true

        touch(streamView, twoFingers(MotionEvent.ACTION_POINTER_UP, 0, TIME + 20))

        assertThat(calls)
            .containsExactly("0 up 100,100 at ${TIME + 20}", "0 count 1", "1 count 1")
            .inOrder()
    }

    @Test
    fun `a move gives the contexts the samples before the current one first, each with its time`() {
        recorded()
        twoDown()

        val move =
            fingerEvent(MotionEvent.ACTION_MOVE, listOf(120f to 110f, 220f to 160f)) {
                earlier(110f to 105f, 210f to 155f)
                eventTime = TIME + 20
            }
        touch(streamView, move)

        // The older sample is one millisecond before the event.
        assertThat(calls)
            .containsExactly(
                "0 move 110,105 at ${TIME + 19}",
                "1 move 210,155 at ${TIME + 19}",
                "0 move 120,110 at ${TIME + 20}",
                "1 move 220,160 at ${TIME + 20}",
            )
            .inOrder()
    }

    @Test
    fun `a cancel of the gesture ends each touch and leaves no finger down`() {
        recorded()
        twoDown()

        touch(streamView, twoFingers(MotionEvent.ACTION_CANCEL, 0, TIME + 20))

        assertThat(calls)
            .containsExactly("0 cancel", "0 count 0", "1 cancel", "1 count 0")
            .inOrder()
    }
}
