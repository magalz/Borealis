package io.github.magalz.borealis.stream.game.keys

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.google.common.truth.Truth.assertThat
import com.limelight.R
import com.limelight.nvstream.input.MouseButtonPacket
import com.samsung.android.view.SemWindowManager
import io.github.magalz.borealis.stream.game.GameTestBase
import io.github.magalz.borealis.stream.game.motion.mouseEvent
import io.github.magalz.borealis.stream.game.motion.press
import io.github.magalz.borealis.stream.game.motion.release
import io.github.magalz.borealis.stream.game.motion.sent
import org.junit.After
import org.junit.Test

/**
 * The order of what a grab and a release of the input do: the pointer capture, the side buttons of
 * the mouse, the meta keys and then the state that says who has the input. None of them is skipped
 * when the state does not change.
 */
internal class GameGrabOrderTest : GameTestBase() {
    @After
    fun forgetTheWindowManager() {
        SemWindowManager.reset()
    }

    private val grabbed: Boolean
        get() = rig.field("grabbedInput")

    private fun metaKeys() = SemWindowManager.requests.map { it.second }

    private fun buttonsSent() = sent().filter { it.name == "sendMouseButton" }

    /** What the activity had done when it asked the capture provider or the window manager. */
    private data class Seen(
        val grabbed: Boolean,
        val metaKeys: List<Boolean>,
        val buttons: List<Any>,
    )

    private fun seen() = Seen(grabbed, metaKeys(), buttonsSent())

    private fun letGo() {
        rig.chord(KeyEvent.KEYCODE_Z)
        idle(250)
    }

    @Test
    fun `a release lets the capture go, then the side buttons and the meta keys, then notes it`() {
        rig.preference("checkbox_mouse_nav_buttons", true)
        rig.streaming()
        rig.game.onGenericMotion(
            rig.game.findViewById<View>(R.id.surfaceView),
            mouseEvent(
                MotionEvent.ACTION_DOWN,
                10f,
                20f,
                MotionEvent.BUTTON_FORWARD,
                SystemClock.uptimeMillis(),
            ),
        )
        idle(100)
        val pressed = press(MouseButtonPacket.BUTTON_X2)
        assertThat(buttonsSent()).containsExactly(pressed)
        SemWindowManager.available = true
        val capture = rig.recordCapture(capturing = true)
        var atRelease: Seen? = null
        capture.onDisable = { atRelease = seen() }
        var atMetaKeys: Seen? = null
        SemWindowManager.onRequest = { atMetaKeys = seen() }

        letGo()

        assertThat(atRelease).isEqualTo(Seen(true, emptyList(), listOf(pressed)))
        val released = release(MouseButtonPacket.BUTTON_X2)
        assertThat(atMetaKeys).isEqualTo(Seen(true, listOf(false), listOf(pressed, released)))
        assertThat(buttonsSent()).containsExactly(pressed, released).inOrder()
        assertThat(metaKeys()).containsExactly(false)
        assertThat(grabbed).isFalse()
    }

    @Test
    fun `a grab asks for the capture before the meta keys, and notes its state last`() {
        rig.streaming()
        letGo()
        SemWindowManager.available = true
        val capture = rig.recordCapture()
        var atGrab: Seen? = null
        capture.onEnable = { atGrab = seen() }
        var atMetaKeys: Seen? = null
        SemWindowManager.onRequest = { atMetaKeys = seen() }

        letGo()

        assertThat(atGrab?.grabbed).isFalse()
        assertThat(atGrab?.metaKeys).isEmpty()
        assertThat(atMetaKeys?.grabbed).isFalse()
        assertThat(metaKeys()).containsExactly(true)
        assertThat(grabbed).isTrue()
    }

    @Test
    fun `a release of an input that is let go already asks for all of it again`() {
        rig.streaming()
        letGo()
        SemWindowManager.available = true
        val capture = rig.recordCapture()

        rig.openChrome()

        assertThat(capture.calls).containsExactly("disableCapture", "showCursor").inOrder()
        assertThat(metaKeys()).containsExactly(false)
    }

    @Test
    fun `the cursor chord grabs the input back without asking for the meta keys`() {
        rig.streaming()
        letGo()
        SemWindowManager.available = true

        rig.chord(KeyEvent.KEYCODE_C)

        assertThat(grabbed).isTrue()
        assertThat(metaKeys()).isEmpty()
    }
}
