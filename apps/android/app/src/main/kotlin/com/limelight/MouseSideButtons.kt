package com.limelight

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.preferences.PreferenceConfiguration
import io.github.magalz.borealis.stream.StreamSession

internal class MouseSideButtons(
    conn: () -> NvConnection,
    private val decorView: View,
    private val prefConfig: PreferenceConfiguration,
    private val session: () -> StreamSession,
) {
    // BOREALIS: the Back button of the mouse, held for BACK_HOLD_MS, opens the in-game menu and
    // sends nothing to the PC; a shorter press is X1, sent when the button comes up (stream)
    private val openMenuFromBackHold = Runnable {
        sideBack.eat()
        session().openMenu()
    }

    // BOREALIS: the side buttons of the mouse. Back is X1 with "Mouse back and forward buttons"
    // on and the right button with it off; Forward is X2 with it on and nothing with it off
    // (stream)
    private val sideBack =
        SideButton(
            conn,
            decorView,
            navHost = MouseButtonPacket.BUTTON_X1,
            plainHost = MouseButtonPacket.BUTTON_RIGHT,
            navSentOnRelease = true,
        )
    private val sideForward =
        SideButton(
            conn,
            decorView,
            navHost = MouseButtonPacket.BUTTON_X2,
            plainHost = null,
            navSentOnRelease = false,
        )

    fun cancel() {
        decorView.removeCallbacks(openMenuFromBackHold)
        sideBack.cancel()
        sideForward.cancel()
    }

    // BOREALIS: Back or Forward of the mouse went down, at [eventTime]. The result is true when it
    // is the second of the two within SIDE_CHORD_MS: the chord opens the menu, and the caller opens
    // it when it has noted the state of the buttons (stream)
    private fun sideButtonDown(button: SideButton, eventTime: Long): Boolean {
        // The repeats of a key that stays down are the press that is down already
        if (button.isDown) return false
        val other = if (button === sideBack) sideForward else sideBack
        if (other.armed) {
            decorView.removeCallbacks(openMenuFromBackHold)
            other.eat()
            button.joinChord()
            return true
        }
        button.down(eventTime, prefConfig.mouseNavButtons)
        if (button === sideBack && prefConfig.mouseNavButtons) {
            decorView.postDelayed(openMenuFromBackHold, BACK_HOLD_MS)
        }
        return false
    }

    // BOREALIS: Back or Forward of the mouse came up after [heldMs] (stream)
    private fun sideButtonUp(button: SideButton, heldMs: Long) {
        if (button === sideBack) decorView.removeCallbacks(openMenuFromBackHold)
        button.up(heldMs)
    }

    // Returns true if the key is the Back that Android makes of a right click or of the side
    // button of a mouse, or the Forward of a mouse with the setting off, and was taken here.
    // BOREALIS: with the setting off those keys are the side buttons of the chord that opens the
    // menu (Back is the right button of the mouse). The key up says how long the key was down.
    // If the setting is on, handleMotionEvent() takes care of the buttons, and the Forward key
    // goes on as any key (stream)
    fun handleMouseSideKey(event: KeyEvent, down: Boolean): Boolean {
        val fromMouse =
            event.source == InputDevice.SOURCE_MOUSE ||
                event.source == InputDevice.SOURCE_MOUSE_RELATIVE
        val button =
            when {
                !fromMouse -> null
                event.keyCode == KeyEvent.KEYCODE_BACK -> sideBack
                event.keyCode == KeyEvent.KEYCODE_FORWARD -> sideForward
                else -> null
            }
        val navButtons = prefConfig.mouseNavButtons
        if (button != null && !navButtons) {
            if (!down) {
                sideButtonUp(button, event.eventTime - event.downTime)
            } else if (sideButtonDown(button, event.eventTime)) {
                session().openMenu()
            }
        }
        // Always take the Back key, otherwise the back press will be propagated up to the parent
        // and finish the activity.
        return button === sideBack || (button != null && !navButtons)
    }

    // BOREALIS: Back or Forward of the mouse changed in a motion event; true when it opens the
    // menu, as sideButtonDown says (stream)
    private fun sideButtonMoved(button: SideButton, down: Boolean, eventTime: Long): Boolean {
        if (down) return sideButtonDown(button, eventTime)
        sideButtonUp(button, eventTime - button.pressedAt)
        return false
    }

    // BOREALIS: Back waits to see whether it is held, and Back and Forward wait to see whether the
    // other joins them. True when the chord of the two was completed: the caller opens the menu
    // once it has noted the buttons (stream)
    fun sideButtonsChanged(
        buttonState: Int,
        changedButtons: Int,
        eventTime: Long,
    ): Boolean {
        if (!prefConfig.mouseNavButtons) return false
        var sideChord = false
        if ((changedButtons and MotionEvent.BUTTON_BACK) != 0) {
            sideChord =
                sideButtonMoved(
                    sideBack,
                    (buttonState and MotionEvent.BUTTON_BACK) != 0,
                    eventTime,
                )
        }

        if ((changedButtons and MotionEvent.BUTTON_FORWARD) != 0) {
            sideChord =
                sideButtonMoved(
                    sideForward,
                    (buttonState and MotionEvent.BUTTON_FORWARD) != 0,
                    eventTime,
                ) || sideChord
        }
        return sideChord
    }

    private companion object {
        const val BACK_HOLD_MS = 1000L
    }
}
