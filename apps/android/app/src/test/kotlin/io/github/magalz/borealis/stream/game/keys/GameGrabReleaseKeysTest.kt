package io.github.magalz.borealis.stream.game.keys

import android.view.KeyEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.KeyboardPacket
import io.github.magalz.borealis.stream.game.GameTestBase
import org.junit.Test

/** The keys that the host has down go up when the input is let go. */
internal class GameGrabReleaseKeysTest : GameTestBase() {
    private val a = SentKey(0x8041, KeyboardPacket.KEY_UP, 0, NON_NORMALIZED)
    private val leftShift = SentKey(0x80A0, KeyboardPacket.KEY_UP, 0, NON_NORMALIZED)

    private fun toggleGrab() {
        rig.chord(KeyEvent.KEYCODE_Z)
    }

    private fun afterTheChord() = idle(TOGGLE_GRAB_MS)

    @Test
    fun `the input let go releases a held key once`() {
        rig.streaming()
        rig.down(KeyEvent.KEYCODE_A)
        toggleGrab()
        forgetCalls()

        afterTheChord()

        assertThat(sentKeys()).containsExactly(a)
    }

    @Test
    fun `a modifier pressed after the chord is released too`() {
        rig.streaming()
        toggleGrab()
        rig.down(KeyEvent.KEYCODE_SHIFT_LEFT)
        forgetCalls()

        afterTheChord()

        assertThat(sentKeys()).containsExactly(leftShift)
    }

    @Test
    fun `the input let go with no key held releases nothing`() {
        rig.streaming()
        rig.tap(KeyEvent.KEYCODE_A)
        toggleGrab()
        forgetCalls()

        afterTheChord()

        assertThat(sentKeys()).isEmpty()
    }

    @Test
    fun `the menu over a held key releases it once`() {
        rig.streaming()
        rig.down(KeyEvent.KEYCODE_A)
        forgetCalls()

        rig.openChrome()

        assertThat(sentKeys()).containsExactly(a)
    }

    @Test
    fun `a released key that still repeats presses nothing when the input is back`() {
        rig.streaming()
        rig.down(KeyEvent.KEYCODE_A)
        toggleGrab()
        afterTheChord()
        toggleGrab()
        afterTheChord()
        forgetCalls()

        rig.game.dispatchKeyEvent(keyboardKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A, repeat = 1))

        assertThat(sentKeys()).isEmpty()
    }

    @Test
    fun `a new press of a released key works as before`() {
        rig.streaming()
        rig.down(KeyEvent.KEYCODE_A)
        toggleGrab()
        afterTheChord()
        toggleGrab()
        afterTheChord()
        forgetCalls()

        rig.tap(KeyEvent.KEYCODE_A)

        assertThat(sentKeys())
            .containsExactly(
                SentKey(0x8041, KeyboardPacket.KEY_DOWN, 0, NON_NORMALIZED),
                SentKey(0x8041, KeyboardPacket.KEY_UP, 0, NON_NORMALIZED),
            )
            .inOrder()
    }

    private companion object {
        const val TOGGLE_GRAB_MS = 250L
    }
}
