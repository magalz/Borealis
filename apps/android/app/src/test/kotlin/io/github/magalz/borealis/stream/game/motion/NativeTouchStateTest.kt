package io.github.magalz.borealis.stream.game.motion

import android.view.MotionEvent
import android.view.View
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import io.github.magalz.borealis.stream.StreamPhase
import io.github.magalz.borealis.stream.TouchMode
import io.github.magalz.borealis.stream.game.phase
import io.github.magalz.borealis.stream.game.session
import org.junit.Test
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * When a finger of the Native touch mode counts as down on the host, and the touches that are not
 * sent to the host at all.
 */
internal class NativeTouchStateTest : MotionTestBase() {
    private fun native() = rig.session.setTouchMode(TouchMode.NATIVE)

    private fun types() =
        ShadowRecordingBridge.named("sendTouchEvent").map { (it.args[0] as Byte).toInt() }

    private fun down(gesture: Long = 1) =
        finger(MotionEvent.ACTION_DOWN, 160f, 90f) { downTime = gesture }

    private fun menuOpensAndCloses() {
        rig.session.openMenu()
        rig.session.closePanel()
        idle(1)
    }

    @Test
    fun `after the menu closed a second finger is not sent until all lift, then a new one works`() {
        streaming()
        native()
        touch(streamView, down())
        menuOpensAndCloses()
        forgetSent()

        val second =
            fingerEvent(
                MotionEvent.ACTION_POINTER_DOWN,
                listOf(160f to 90f, 240f to 135f),
                index = 1,
            ) {
                eventTime = TIME + 100
                downTime = 1
            }
        val both = listOf(160f to 90f, 240f to 135f)
        touch(streamView, second)
        touch(streamView, fingerEvent(MotionEvent.ACTION_MOVE, both) { downTime = 1 })
        touch(streamView, fingerEvent(MotionEvent.ACTION_POINTER_UP, both) { downTime = 1 })
        touch(
            streamView,
            finger(MotionEvent.ACTION_UP, 240f, 135f, TIME + 200) { downTime = 1 },
        )
        rig.session.openMenu()
        assertThat(types()).isEmpty()
        rig.session.closePanel()
        idle(1)
        touch(streamView, down(gesture = 2))

        assertThat(types()).containsExactly(MoonBridge.LI_TOUCH_EVENT_DOWN.toInt())
    }

    @Test
    fun `a second finger alone, after a first one that went down in Direct, is cancelled`() {
        streaming()
        rig.session.setTouchMode(TouchMode.DIRECT)
        touch(streamView, down())
        native()
        forgetSent()

        val second =
            fingerEvent(
                MotionEvent.ACTION_POINTER_DOWN,
                listOf(160f to 90f, 240f to 135f),
                index = 1,
            ) {
                eventTime = TIME + 100
                downTime = 1
            }
        touch(streamView, second)
        rig.session.openMenu()

        assertThat(types())
            .containsExactly(
                MoonBridge.LI_TOUCH_EVENT_DOWN.toInt(),
                MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL.toInt(),
            )
            .inOrder()
    }

    @Test
    fun `a finger that went up is not cancelled when the chrome takes the input`() {
        streaming()
        native()
        touch(streamView, down())
        touch(streamView, finger(MotionEvent.ACTION_UP, 160f, 90f, TIME + 50))
        forgetSent()

        rig.session.openMenu()

        assertThat(types()).isEmpty()
    }

    @Test
    fun `a touch on a stream view with no size is taken and sent nowhere, and Native stays`() {
        streaming(width = 0)
        native()

        assertThat(touch(streamView, down())).isTrue()

        assertThat(sent()).isEmpty()
        assertThat((rig.phase as StreamPhase.Streaming).touchMode).isEqualTo(TouchMode.NATIVE)
    }

    @Test
    fun `a finger event that comes with no view is not sent to the host as a touch`() {
        streaming()
        native()

        assertThat(rig.game.onGenericMotionEvent(down())).isTrue()

        assertThat(types()).isEmpty()
        assertThat((rig.phase as StreamPhase.Streaming).touchMode).isEqualTo(TouchMode.NATIVE)
    }

    // ----- The host's refusal holds for the stream -----

    private fun hostTookAFinger(): Boolean =
        rig.call(
            "hostTookTouch",
            ClassParameter.from(TouchMode::class.java, TouchMode.NATIVE),
            ClassParameter.from(View::class.java, streamView),
            ClassParameter.from(MotionEvent::class.java, down()),
        )

    private fun nativeMayBePicked(): Boolean =
        rig.call("touchModeChanging", ClassParameter.from(TouchMode::class.java, TouchMode.NATIVE))

    @Test
    fun `after a refusal a finger in Native is not sent to the host again`() {
        streaming()
        native()
        ShadowRecordingBridge.intResult = MoonBridge.LI_ERR_UNSUPPORTED
        assertThat(hostTookAFinger()).isFalse()
        forgetSent()

        assertThat(hostTookAFinger()).isFalse()

        assertThat(types()).isEmpty()
    }

    @Test
    fun `Native may be picked until the host refuses a touch, and not after`() {
        streaming()
        native()
        assertThat(nativeMayBePicked()).isTrue()

        ShadowRecordingBridge.intResult = MoonBridge.LI_ERR_UNSUPPORTED
        touch(streamView, down())

        assertThat(nativeMayBePicked()).isFalse()
    }
}
