package com.limelight

import android.view.KeyCharacterMap
import android.view.KeyEvent
import com.limelight.binding.input.KeyboardTranslator
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.input.KeyboardPacket
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.stream.host.HeldKeys

internal class KeyboardInput(
    private val conn: NvConnection,
    private val keyboardTranslator: KeyboardTranslator,
    private val heldKeys: HeldKeys,
    private val chords: KeyChords,
    private val grab: InputGrab,
) {
    // Make sure it has a valid Unicode representation and it's not a dead character (which we
    // don't support): then it can be sent as UTF-8 text.
    private fun isTextChar(unicodeChar: Int): Boolean =
        (unicodeChar and KeyCharacterMap.COMBINING_ACCENT) == 0 &&
            (unicodeChar and KeyCharacterMap.COMBINING_ACCENT_MASK) != 0 &&
            Character.isValidCodePoint(unicodeChar)

    // A key down that no pad took: the special keys, then the host as a key or as text. Returns
    // whether the key was handled.
    fun keyDownForHost(event: KeyEvent): Boolean {
        // Let this method take duplicate key down events
        if (chords.handleSpecialKeys(event.keyCode, true, event.repeatCount > 0)) {
            return true
        }

        // Pass through keyboard input if we're not grabbing
        if (!grab.grabbedInput) {
            return false
        }

        // We'll send it as a raw key event if we have a key mapping, otherwise we'll send it
        // as UTF-8 text (if it's a printable character).
        val translated = keyboardTranslator.translate(event.keyCode, event.deviceId)
        return if (translated.toInt() == 0) {
            keyDownAsText(event)
        } else {
            sendKeyDown(event, translated)
            true
        }
    }

    // NB: We need to be sure this happens before the repeatCount check because UTF-8 events
    // don't auto-repeat on the host side.
    private fun keyDownAsText(event: KeyEvent): Boolean {
        val unicodeChar = event.unicodeChar
        if (!isTextChar(unicodeChar)) return false
        // BOREALIS: the whole code point, as a surrogate pair outside the basic plane
        conn.sendUtf8Text(String(Character.toChars(unicodeChar)))
        return true
    }

    private fun sendKeyDown(event: KeyEvent, translated: Short) {
        // Eat repeat down events
        if (event.repeatCount > 0) return

        val flags = keyFlags(event)
        conn.sendKeyboardInput(
            translated,
            KeyboardPacket.KEY_DOWN,
            chords.getModifierState(event),
            flags,
        )
        // BOREALIS: released on chrome capture, on input let go and when a chord eats the key up
        heldKeys.down(translated.toInt() and VIRTUAL_KEY_MASK, flags)
    }

    // A key up that no pad took: the special keys, then the host as a key. Returns whether the key
    // was handled.
    fun keyUpForHost(event: KeyEvent): Boolean {
        if (chords.handleSpecialKeys(event.keyCode, false, false)) {
            releaseEatenKey(event)
            return true
        }

        // Pass through keyboard input if we're not grabbing
        if (!grab.grabbedInput) {
            return false
        }

        val translated = keyboardTranslator.translate(event.keyCode, event.deviceId)
        return if (translated.toInt() == 0) {
            // If we sent this event as UTF-8 on key down, also report that it was handled
            // when we get the key up event for it.
            isTextChar(event.unicodeChar)
        } else {
            sendKeyUp(event, translated)
            true
        }
    }

    // BOREALIS: a chord can eat the key up of a key that the PC has down, which still needs it
    private fun releaseEatenKey(event: KeyEvent) {
        val translated = keyboardTranslator.translate(event.keyCode, event.deviceId)
        if (heldKeys.isDown(translated.toInt() and VIRTUAL_KEY_MASK, keyFlags(event))) {
            sendKeyUp(event, translated)
        }
    }

    private fun sendKeyUp(event: KeyEvent, translated: Short) {
        val flags = keyFlags(event)
        conn.sendKeyboardInput(
            translated,
            KeyboardPacket.KEY_UP,
            chords.getModifierState(event),
            flags,
        )
        // BOREALIS: released on chrome capture, on input let go and when a chord eats the key up
        heldKeys.up(translated.toInt() and VIRTUAL_KEY_MASK, flags)
    }

    // BOREALIS: the flags of a key, the same down and up: the PC knows a key by its code and them
    private fun keyFlags(event: KeyEvent): Byte =
        if (keyboardTranslator.hasNormalizedMapping(event.keyCode, event.deviceId)) 0
        else MoonBridge.SS_KBE_FLAG_NON_NORMALIZED

    fun textForHost(event: KeyEvent): Boolean {
        // We can receive keys from a software keyboard that don't correspond to any existing
        // KEYCODE value. Android will give those to us as an ACTION_MULTIPLE KeyEvent.
        //
        // Despite the fact that the Android docs say this is unused since API level 29, these
        // events are still sent as of Android 13 for the above case.
        //
        // For other cases of ACTION_MULTIPLE, we will not report those as handled so hopefully
        // they will be passed to us again as regular singular key events.
        // Kept (BORE-183): no other call gives the text of an event that has no key code.
        @Suppress("DEPRECATION") val characters = event.characters
        if (event.keyCode != KeyEvent.KEYCODE_UNKNOWN || characters == null) {
            return false
        }

        conn.sendUtf8Text(characters)
        return true
    }

    private companion object {
        const val VIRTUAL_KEY_MASK = 0xFF
    }
}
