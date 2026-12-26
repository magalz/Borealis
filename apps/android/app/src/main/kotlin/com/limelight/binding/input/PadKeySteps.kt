package com.limelight.binding.input

import android.view.KeyEvent
import com.limelight.binding.input.ControllerHandler.InputDeviceContext
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.preferences.PreferenceConfiguration

private const val START_DOWN_TIME_MOUSE_MODE_MS = 750

// What a key event did to the pad, for handleButtonDown and handleButtonUp: it changed the
// buttons, it is a duplicate of an axis that the pad reports (the hat, an analog trigger), or
// it
// is none of the buttons the handler knows
internal enum class KeyStep {
    APPLIED,
    SUPPRESSED,
    UNHANDLED,
}

internal class PadKeySteps(
    private val prefConfig: PreferenceConfiguration,
    private val isCaptured: () -> Boolean,
) {
    fun pressKey(context: InputDeviceContext, event: KeyEvent, keyCode: Int): KeyStep =
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2 -> setDigitalTrigger(context, keyCode, 0xFF.toByte())
            KeyEvent.KEYCODE_UNKNOWN -> setPaddle(context, event.scanCode, down = true)
            else -> pressButton(context, event, keyCode)
        }

    fun releaseKey(context: InputDeviceContext, event: KeyEvent, keyCode: Int): KeyStep =
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2 -> setDigitalTrigger(context, keyCode, 0)
            KeyEvent.KEYCODE_UNKNOWN -> setPaddle(context, event.scanCode, down = false)
            else -> releaseButton(context, event, keyCode)
        }

    private fun pressButton(context: InputDeviceContext, event: KeyEvent, keyCode: Int): KeyStep {
        val flag = buttonFlag(keyCode)
        if (flag == 0) {
            return KeyStep.UNHANDLED
        }
        if (hatReports(context, keyCode)) {
            // Suppress this duplicate event if we have a hat
            return KeyStep.SUPPRESSED
        }

        notePress(context, event, keyCode)
        setButtons(context, flag, down = true)
        return KeyStep.APPLIED
    }

    private fun releaseButton(context: InputDeviceContext, event: KeyEvent, keyCode: Int): KeyStep {
        val flag = buttonFlag(keyCode)
        if (flag == 0) {
            return KeyStep.UNHANDLED
        }
        if (hatReports(context, keyCode)) {
            // Suppress this duplicate event if we have a hat
            return KeyStep.SUPPRESSED
        }

        if (startUpTogglesMouse(context, event, keyCode)) {
            context.toggleMouseEmulation()
        }
        setButtons(context, flag, down = false)
        noteBumperUp(context, event, keyCode)
        return KeyStep.APPLIED
    }

    // Paddles aren't mapped in any of the Android key layout files, so we need to handle the evdev
    // key codes directly. Another scan code is no paddle: it is ignored and the event goes on.
    private fun setPaddle(context: InputDeviceContext, scanCode: Int, down: Boolean): KeyStep {
        if (!context.hasPaddles) {
            return KeyStep.UNHANDLED
        }

        setButtons(context, paddleFlag(scanCode), down)
        return KeyStep.APPLIED
    }

    private fun setDigitalTrigger(context: InputDeviceContext, keyCode: Int, value: Byte): KeyStep {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L2) {
            if (context.leftTriggerAxisUsed) {
                // Suppress this digital event if an analog trigger is active
                return KeyStep.SUPPRESSED
            }
            context.leftTrigger = value
        } else {
            if (context.rightTriggerAxisUsed) {
                // Suppress this digital event if an analog trigger is active
                return KeyStep.SUPPRESSED
            }
            context.rightTrigger = value
        }
        return KeyStep.APPLIED
    }

    // What a key down tells the context about the pad: it has a Mode or a Select button, and when
    // Start went down
    private fun notePress(context: InputDeviceContext, event: KeyEvent, keyCode: Int) {
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_MODE -> context.hasMode = true
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_MENU -> {
                if (event.repeatCount == 0) {
                    context.startDownTime = event.eventTime
                }
            }
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_BUTTON_SELECT -> context.hasSelect = true
        }
    }

    private fun noteBumperUp(context: InputDeviceContext, event: KeyEvent, keyCode: Int) {
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_L1 -> context.lastLbUpTime = event.eventTime
            KeyEvent.KEYCODE_BUTTON_R1 -> context.lastRbUpTime = event.eventTime
        }
    }

    // A Start let go after a long hold turns the gamepad mouse on or off, when the setting is on,
    // unless the chrome has the input, the quit combo is armed or the menu chord holds that Start
    private fun startUpTogglesMouse(
        context: InputDeviceContext,
        event: KeyEvent,
        keyCode: Int,
    ): Boolean =
        (keyCode == KeyEvent.KEYCODE_BUTTON_START || keyCode == KeyEvent.KEYCODE_MENU) &&
            startHeldLongEnough(context, event) &&
            mouseEmulationMayToggle(context)

    // Sometimes we'll get a spurious key up event on controller disconnect. Make sure it's real by
    // checking that the key is actually down before taking any action.
    private fun startHeldLongEnough(context: InputDeviceContext, event: KeyEvent): Boolean =
        (context.inputMap and ControllerPacket.PLAY_FLAG) != 0 &&
            event.eventTime - context.startDownTime > START_DOWN_TIME_MOUSE_MODE_MS

    private fun mouseEmulationMayToggle(context: InputDeviceContext): Boolean =
        prefConfig.mouseEmulation &&
            !isCaptured() &&
            !context.pendingExit &&
            !context.menuChord.claims(ControllerPacket.PLAY_FLAG)
}
