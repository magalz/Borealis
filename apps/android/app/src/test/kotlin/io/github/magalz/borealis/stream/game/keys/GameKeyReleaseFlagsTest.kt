package io.github.magalz.borealis.stream.game.keys

import android.view.KeyEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.KeyboardPacket
import io.github.magalz.borealis.stream.ChromeMode
import io.github.magalz.borealis.stream.game.GameRig
import io.github.magalz.borealis.stream.game.GameTestBase
import io.github.magalz.borealis.stream.game.session
import io.github.magalz.borealis.stream.keys.KeyChord
import org.junit.Test

/**
 * The host knows a key that it has down by its code and its flags, so the release of a key carries
 * the flags of its press.
 */
internal class GameKeyReleaseFlagsTest : GameTestBase() {
    private val down = KeyboardPacket.KEY_DOWN
    private val up = KeyboardPacket.KEY_UP

    // The A goes to the host with no flag from a keyboard with a layout, and with the flag from
    // one without.
    private val withFlag = SentKey(0x8041, up, 0, NON_NORMALIZED)
    private val withoutFlag = SentKey(0x8041, up, 0, 0)

    private fun GameRig.twoKeyboards() {
        streaming()
        keyboardLayout(LAYOUT_ID, KeyEvent.KEYCODE_A to KeyEvent.KEYCODE_A)
    }

    private fun GameRig.key(action: Int, deviceId: Int) =
        game.dispatchKeyEvent(keyboardKey(KeySpec(action, KeyEvent.KEYCODE_A, deviceId = deviceId)))

    private fun GameRig.pressBoth() {
        key(KeyEvent.ACTION_DOWN, KEYBOARD_ID)
        key(KeyEvent.ACTION_DOWN, LAYOUT_ID)
    }

    @Test
    fun `the menu over a key sent with the flag releases it with the flag, once`() {
        rig.streaming()
        rig.down(KeyEvent.KEYCODE_A)
        forgetCalls()

        rig.openChrome()

        assertThat(sentKeys()).containsExactly(withFlag)
    }

    @Test
    fun `the input let go over a key sent with the flag releases it with the flag, once`() {
        rig.streaming()
        rig.down(KeyEvent.KEYCODE_A)
        rig.chord(KeyEvent.KEYCODE_Z)
        forgetCalls()

        idle(TOGGLE_GRAB_MS)

        assertThat(sentKeys()).containsExactly(withFlag)
    }

    @Test
    fun `a key sent without the flag is released without it`() {
        rig.twoKeyboards()
        rig.key(KeyEvent.ACTION_DOWN, LAYOUT_ID)
        forgetCalls()

        rig.openChrome()

        assertThat(sentKeys()).containsExactly(withoutFlag)
    }

    @Test
    fun `a chord that eats the up of a key sent without the flag releases it without the flag`() {
        rig.streaming()
        rig.keyboardLayout(KEYBOARD_ID, KeyEvent.KEYCODE_C to KeyEvent.KEYCODE_C)
        rig.down(KeyEvent.KEYCODE_C)
        rig.holdCtrlAltShift()
        rig.game.dispatchKeyEvent(keyboardKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, repeat = 1))
        forgetCalls()

        rig.up(KeyEvent.KEYCODE_C)

        val modifiers =
            KeyboardPacket.MODIFIER_CTRL.toInt() or
                KeyboardPacket.MODIFIER_ALT.toInt() or
                KeyboardPacket.MODIFIER_SHIFT.toInt()
        assertThat(sentKeys()).containsExactly(SentKey(0x8043, up, modifiers.toByte(), 0))
    }

    @Test
    fun `the same key down with and without the flag is released once each, the last pressed first`() {
        rig.twoKeyboards()
        rig.pressBoth()
        forgetCalls()

        rig.openChrome()

        assertThat(sentKeys()).containsExactly(withoutFlag, withFlag).inOrder()
    }

    @Test
    fun `the up of the key sent without the flag leaves the one sent with it to be released`() {
        rig.twoKeyboards()
        rig.pressBoth()
        rig.key(KeyEvent.ACTION_UP, LAYOUT_ID)
        forgetCalls()

        rig.openChrome()

        assertThat(sentKeys()).containsExactly(withFlag)
    }

    @Test
    fun `the up of the key sent with the flag leaves the one sent without it to be released`() {
        rig.twoKeyboards()
        rig.pressBoth()
        rig.key(KeyEvent.ACTION_UP, KEYBOARD_ID)
        forgetCalls()

        rig.openChrome()

        assertThat(sentKeys()).containsExactly(withoutFlag)
    }

    @Test
    fun `a shortcut of the app leaves a key that the user holds with the flag to be released`() {
        rig.streaming()
        rig.session.openKeyboard()
        idle()
        assertThat(rig.session.chromeMode).isEqualTo(ChromeMode.DOCKED)
        rig.down(KeyEvent.KEYCODE_A)
        forgetCalls()

        rig.session.send(KeyChord(VK_A))

        assertThat(sentKeys())
            .containsExactly(SentKey(0x8041, down, 0, 0), SentKey(0x8041, up, 0, 0))
            .inOrder()
        forgetCalls()

        rig.openChrome()

        assertThat(sentKeys()).containsExactly(withFlag)
    }

    private companion object {
        const val LAYOUT_ID = 12
        const val VK_A = 0x41
        const val TOGGLE_GRAB_MS = 250L
    }
}
