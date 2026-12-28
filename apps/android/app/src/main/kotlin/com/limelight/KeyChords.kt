package com.limelight

import android.view.KeyEvent
import com.limelight.nvstream.input.KeyboardPacket
import io.github.magalz.borealis.stream.StreamSession

internal class KeyChords(
    private val session: () -> StreamSession,
    private val grab: InputGrab,
) {
    private var modifierFlags = 0
    private var waitingForAllModifiersUp = false
    private var specialKeyCode = KeyEvent.KEYCODE_UNKNOWN
    // BOREALIS: keys whose key down a chord ate; their key up is eaten, released if the PC has it
    private val keysEatenByChord = mutableSetOf<Int>()

    // Returns true if the key stroke was consumed
    fun handleSpecialKeys(androidKeyCode: Int, down: Boolean, repeat: Boolean): Boolean {
        val modifierMask = modifierMaskOf(androidKeyCode)

        if (down) {
            this.modifierFlags = this.modifierFlags or modifierMask
        } else {
            this.modifierFlags = this.modifierFlags and modifierMask.inv()
        }

        // BOREALIS: the key up of a key whose key down a waiting chord ate is eaten too; if the
        // PC has it down from an earlier key down, KeyboardInput releases it
        val eatenKeyUp = !down && keysEatenByChord.remove(androidKeyCode)

        // A key that goes down again while no chord waits came up without this code seeing it (the
        // chrome or another window had the keys): its earlier key up is lost, and this key down is
        // the host's, so its key up is too
        val chordWaits = waitingForAllModifiersUp || specialKeyCode != KeyEvent.KEYCODE_UNKNOWN
        if (down && !repeat && !chordWaits) {
            keysEatenByChord.remove(androidKeyCode)
        }

        // Handle the special combos on the key up
        if (chordWaits) {
            return keyWhileChordWaits(androidKeyCode, down, repeat, eatenKeyUp)
        }

        // Not a special combo
        if (!isChordStart(androidKeyCode, down, modifierMask)) {
            return eatenKeyUp
        }

        // Ctrl+Alt+Shift is down when a non-modifier key is pressed
        return when (androidKeyCode) {
            KeyEvent.KEYCODE_Z,
            KeyEvent.KEYCODE_Q,
            KeyEvent.KEYCODE_C,
            KeyEvent.KEYCODE_M -> {
                armChord(androidKeyCode)
                true
            }

            // This isn't a special combo that we consume on the client side
            else -> false
        }
    }

    // A key event while a chord waits for its modifiers to come up; returns what
    // handleSpecialKeys returns
    private fun keyWhileChordWaits(
        androidKeyCode: Int,
        down: Boolean,
        repeat: Boolean,
        eatenKeyUp: Boolean,
    ): Boolean {
        if (specialKeyCode == androidKeyCode) {
            // If this is a key up for the special key itself, eat that: the chord ate its down
            // (BOREALIS: a key down of it eats its key up too, which may come after the
            // modifiers; KeyboardInput releases the key if the PC has it down)
            if (down) {
                keysEatenByChord.add(androidKeyCode)
            }
            return true
        }
        if (modifierFlags != 0) {
            // While we're waiting for modifiers to come up, eat all key downs and allow all key
            // ups to pass (BOREALIS: except those of the keys whose key down was eaten here; a
            // repeat is of a key whose first key down the host saw)
            if (down && !repeat) {
                keysEatenByChord.add(androidKeyCode)
            }
            return down || eatenKeyUp
        }

        // When all modifiers are up, perform the special action
        runChord()

        // Reset special key state
        specialKeyCode = KeyEvent.KEYCODE_UNKNOWN
        waitingForAllModifiersUp = false
        return eatenKeyUp
    }

    private fun runChord() {
        when (specialKeyCode) {
            // Toggle input grab
            KeyEvent.KEYCODE_Z -> grab.toggleLater()

            // Disconnect (BOREALIS: the flow of the menu's Disconnect, with its screen and its
            // notice, not a finish)
            KeyEvent.KEYCODE_Q -> session().disconnect()

            // BOREALIS: open the in-game menu
            KeyEvent.KEYCODE_M -> session().openMenu()

            // Toggle cursor visibility
            KeyEvent.KEYCODE_C -> grab.toggleCursor()

            else -> {}
        }
    }

    // The bit of the modifier that a key code is a key of, or 0 for any other key
    private fun modifierMaskOf(keyCode: Int): Int =
        when (keyCode) {
            KeyEvent.KEYCODE_CTRL_LEFT,
            KeyEvent.KEYCODE_CTRL_RIGHT -> KeyboardPacket.MODIFIER_CTRL.toInt()
            KeyEvent.KEYCODE_SHIFT_LEFT,
            KeyEvent.KEYCODE_SHIFT_RIGHT -> KeyboardPacket.MODIFIER_SHIFT.toInt()
            KeyEvent.KEYCODE_ALT_LEFT,
            KeyEvent.KEYCODE_ALT_RIGHT -> KeyboardPacket.MODIFIER_ALT.toInt()
            KeyEvent.KEYCODE_META_LEFT,
            KeyEvent.KEYCODE_META_RIGHT -> KeyboardPacket.MODIFIER_META.toInt()
            else -> 0
        }

    // A key down of a non-modifier key while Ctrl, Alt and Shift are held starts a chord
    private fun isChordStart(androidKeyCode: Int, down: Boolean, modifierMask: Int): Boolean =
        (modifierFlags and CHORD_MODIFIERS) == CHORD_MODIFIERS &&
            (down && modifierMask == 0 && androidKeyCode != KeyEvent.KEYCODE_UNKNOWN)

    private fun armChord(code: Int) {
        // Remember that a special key combo was activated, so we can consume all key events until
        // the modifiers come up
        specialKeyCode = code
        waitingForAllModifiersUp = true
        // BOREALIS: this key down is eaten, so its key up is too, even after the modifiers end the
        // chord; KeyboardInput releases the key if the PC has it down from before
        keysEatenByChord.add(code)
    }

    // We cannot simply use modifierFlags for all key event processing, because
    // some IMEs will not generate real key events for pressing Shift. Instead
    // they will simply send key events with isShiftPressed() returning true,
    // and we will need to send the modifier flag ourselves.
    fun getModifierState(event: KeyEvent): Byte {
        // Start with the global modifier state to ensure we cover the case
        // detailed in https://github.com/moonlight-stream/moonlight-android/issues/840
        var modifier = getModifierState()
        if (event.isShiftPressed) {
            modifier = (modifier.toInt() or KeyboardPacket.MODIFIER_SHIFT.toInt()).toByte()
        }
        if (event.isCtrlPressed) {
            modifier = (modifier.toInt() or KeyboardPacket.MODIFIER_CTRL.toInt()).toByte()
        }
        if (event.isAltPressed) {
            modifier = (modifier.toInt() or KeyboardPacket.MODIFIER_ALT.toInt()).toByte()
        }
        if (event.isMetaPressed) {
            modifier = (modifier.toInt() or KeyboardPacket.MODIFIER_META.toInt()).toByte()
        }
        return applyKeySpecificModifiers(event.keyCode, modifier)
    }

    private fun applyKeySpecificModifiers(keyCode: Int, modifier: Byte): Byte {
        var result = modifier
        if (keyCode == KeyEvent.KEYCODE_PLUS) {
            // The host protocol has a single US =/+ virtual key, so Android's semantic plus key
            // needs Shift.
            result = (result.toInt() or KeyboardPacket.MODIFIER_SHIFT.toInt()).toByte()
        }
        return result
    }

    private fun getModifierState(): Byte {
        return modifierFlags.toByte()
    }

    fun reset() {
        modifierFlags = 0
        specialKeyCode = KeyEvent.KEYCODE_UNKNOWN
        waitingForAllModifiersUp = false
        keysEatenByChord.clear()
    }

    private companion object {
        // The modifiers that start the chords of the client: Ctrl, Alt and Shift
        const val CHORD_MODIFIERS =
            KeyboardPacket.MODIFIER_CTRL.toInt() or
                KeyboardPacket.MODIFIER_ALT.toInt() or
                KeyboardPacket.MODIFIER_SHIFT.toInt()
    }
}
