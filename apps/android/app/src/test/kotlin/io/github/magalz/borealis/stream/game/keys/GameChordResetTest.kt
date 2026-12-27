package io.github.magalz.borealis.stream.game.keys

import android.view.KeyEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.KeyboardPacket
import io.github.magalz.borealis.stream.game.GameTestBase
import io.github.magalz.borealis.stream.game.recordSession
import org.junit.Test

/**
 * When a chord of Ctrl, Alt and Shift runs and what is left of it once it is dropped: it waits for
 * every modifier, and the loss of the window focus and the chrome that takes the input forget all
 * of it.
 */
internal class GameChordResetTest : GameTestBase() {
    private val down = KeyboardPacket.KEY_DOWN
    private val up = KeyboardPacket.KEY_UP

    private fun sent(code: Int, direction: Byte, modifiers: Int = 0) =
        SentKey(code, direction, modifiers.toByte(), NON_NORMALIZED)

    @Test
    fun `a chord waits for the Meta too, which is no modifier of its own`() {
        rig.streaming()
        val actions = rig.recordSession()
        rig.holdCtrlAltShift()
        rig.down(KeyEvent.KEYCODE_Q)
        rig.up(KeyEvent.KEYCODE_Q)
        rig.down(KeyEvent.KEYCODE_META_LEFT)

        rig.releaseCtrlAltShift()

        assertThat(actions.calls).isEmpty()
        rig.up(KeyEvent.KEYCODE_META_LEFT)
        assertThat(actions.calls).containsExactly("disconnect Desktop")
    }

    @Test
    fun `focus that changes ends the wait of a chord, so a modifier that goes down next is the host's`() {
        rig.streaming()
        rig.holdCtrlAltShift()
        rig.down(KeyEvent.KEYCODE_Z)
        rig.game.onWindowFocusChanged(false)
        forgetCalls()

        rig.tap(KeyEvent.KEYCODE_SHIFT_LEFT)

        assertThat(sentKeys())
            .containsExactly(
                sent(0x80A0, down, KeyboardPacket.MODIFIER_SHIFT.toInt()),
                sent(0x80A0, up),
            )
            .inOrder()
    }

    @Test
    fun `focus that changes forgets the keys that a chord ate, so a later key up of one is the host's`() {
        rig.streaming()
        rig.holdCtrlAltShift()
        rig.down(KeyEvent.KEYCODE_Z)
        rig.game.onWindowFocusChanged(false)
        forgetCalls()

        rig.up(KeyEvent.KEYCODE_Z)

        assertThat(sentKeys()).containsExactly(sent(0x805A, up))
    }

    @Test
    fun `the chrome that takes the input forgets the keys that a chord ate, so a later key up of one is the host's`() {
        rig.streaming()
        rig.holdCtrlAltShift()
        rig.down(KeyEvent.KEYCODE_M)
        rig.down(KeyEvent.KEYCODE_B)
        rig.releaseCtrlAltShift()
        idle()
        rig.closeChrome()
        forgetCalls()

        rig.up(KeyEvent.KEYCODE_B)

        assertThat(sentKeys()).containsExactly(sent(0x8042, up))
    }
}
