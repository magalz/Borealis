package io.github.magalz.borealis.stream.game.keys

import android.view.KeyEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.KeyboardPacket
import io.github.magalz.borealis.stream.game.GameTestBase
import org.junit.Test

/**
 * A chord that starts while the host has a key down eats the key up of that key: the host still
 * gets the release of it, once.
 */
internal class GameChordHeldKeyTest : GameTestBase() {
    private val up = KeyboardPacket.KEY_UP
    private val chordModifiers =
        KeyboardPacket.MODIFIER_CTRL.toInt() or
            KeyboardPacket.MODIFIER_ALT.toInt() or
            KeyboardPacket.MODIFIER_SHIFT.toInt()

    private fun release(code: Int, modifiers: Int = 0) =
        SentKey(code, up, modifiers.toByte(), NON_NORMALIZED)

    private fun releasesOf(code: Int) = sentKeys().filter { it.code == code && it.direction == up }

    // The key is down on the host, the modifiers of a chord follow it, and its repeat starts the
    // chord
    private fun chordFromARepeat(code: Int) {
        rig.streaming()
        rig.down(code)
        rig.holdCtrlAltShift()
        rig.game.dispatchKeyEvent(keyboardKey(KeyEvent.ACTION_DOWN, code, repeat = 1))
        forgetCalls()
    }

    @Test
    fun `a C that lifts while its chord waits is released at once, and the chord still shows the cursor`() {
        chordFromARepeat(KeyEvent.KEYCODE_C)

        val handled = rig.up(KeyEvent.KEYCODE_C)

        assertThat(handled).isTrue()
        assertThat(sentKeys()).containsExactly(release(0x8043, chordModifiers))
        assertThat(rig.cursorShown).isFalse()
        rig.releaseCtrlAltShift()
        assertThat(rig.cursorShown).isTrue()
        assertThat(releasesOf(0x8043)).hasSize(1)
    }

    @Test
    fun `a C that lifts after its chord showed the cursor is released`() {
        chordFromARepeat(KeyEvent.KEYCODE_C)
        rig.releaseCtrlAltShift()
        assertThat(rig.cursorShown).isTrue()
        forgetCalls()

        val handled = rig.up(KeyEvent.KEYCODE_C)

        assertThat(handled).isTrue()
        assertThat(sentKeys()).containsExactly(release(0x8043))
    }

    @Test
    fun `a Z that lifts while its chord waits is released at once, and the grab that goes adds no release`() {
        chordFromARepeat(KeyEvent.KEYCODE_Z)

        val handled = rig.up(KeyEvent.KEYCODE_Z)

        assertThat(handled).isTrue()
        assertThat(sentKeys()).containsExactly(release(0x805A, chordModifiers))
        rig.releaseCtrlAltShift()
        idle(250)
        assertThat(rig.pointerCaptured).isFalse()
        assertThat(releasesOf(0x805A)).hasSize(1)
    }

    @Test
    fun `a Z that lifts after its chord ran and before the grab goes is released at once, and once`() {
        chordFromARepeat(KeyEvent.KEYCODE_Z)
        rig.releaseCtrlAltShift()
        idle(100)
        assertThat(rig.pointerCaptured).isTrue()
        forgetCalls()

        val handled = rig.up(KeyEvent.KEYCODE_Z)

        assertThat(handled).isTrue()
        assertThat(sentKeys()).containsExactly(release(0x805A))
        idle(150)
        assertThat(rig.pointerCaptured).isFalse()
        assertThat(releasesOf(0x805A)).hasSize(1)
    }

    @Test
    fun `a Z still down when the grab goes is released once, and its later key up sends nothing`() {
        chordFromARepeat(KeyEvent.KEYCODE_Z)
        rig.releaseCtrlAltShift()
        idle(250)
        assertThat(rig.pointerCaptured).isFalse()

        val handled = rig.up(KeyEvent.KEYCODE_Z)

        assertThat(handled).isTrue()
        assertThat(releasesOf(0x805A)).hasSize(1)
    }

    @Test
    fun `an M that lifts while its chord waits is released once, and the menu adds no release`() {
        chordFromARepeat(KeyEvent.KEYCODE_M)

        rig.up(KeyEvent.KEYCODE_M)
        rig.releaseCtrlAltShift()
        idle()

        assertThat(rig.pointerCaptured).isFalse()
        assertThat(releasesOf(0x804D)).hasSize(1)
    }

    @Test
    fun `a Q that lifts while its chord waits is released once, and the disconnect adds no release`() {
        chordFromARepeat(KeyEvent.KEYCODE_Q)

        rig.up(KeyEvent.KEYCODE_Q)
        rig.releaseCtrlAltShift()
        idle(250)

        assertThat(releasesOf(0x8051)).hasSize(1)
    }

    @Test
    fun `a key pressed again while a chord waits, its earlier key up lost, is released`() {
        rig.streaming()
        rig.down(KeyEvent.KEYCODE_B)
        rig.holdCtrlAltShift()
        rig.down(KeyEvent.KEYCODE_C)
        // The key up of the B was lost, and the chord eats the new key down of it.
        rig.down(KeyEvent.KEYCODE_B)
        forgetCalls()

        val handled = rig.up(KeyEvent.KEYCODE_B)

        assertThat(handled).isTrue()
        assertThat(sentKeys()).containsExactly(release(0x8042, chordModifiers))
    }

    @Test
    fun `a C that was let go before is not released again by the chord that eats it`() {
        rig.streaming()
        rig.tap(KeyEvent.KEYCODE_C)
        forgetCalls()

        rig.chord(KeyEvent.KEYCODE_C)

        assertThat(rig.cursorShown).isTrue()
        assertThat(sentKeys().map { it.code }).doesNotContain(0x8043)
    }
}
