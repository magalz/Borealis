package com.limelight.binding.input

import android.view.KeyEvent
import com.limelight.binding.input.ControllerHandler.InputDeviceContext
import com.limelight.nvstream.input.ControllerPacket

// The buttons of a key code that is one button or two D-pad directions, 0 for the other keys:
// the face buttons, the bumpers and the stick clicks here, the buttons in the middle of the pad
// and the D-pad in the next two
internal fun buttonFlag(keyCode: Int): Int =
    when (keyCode) {
        KeyEvent.KEYCODE_BUTTON_B -> ControllerPacket.B_FLAG
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_BUTTON_A -> ControllerPacket.A_FLAG
        KeyEvent.KEYCODE_BUTTON_X -> ControllerPacket.X_FLAG
        KeyEvent.KEYCODE_BUTTON_Y -> ControllerPacket.Y_FLAG
        KeyEvent.KEYCODE_BUTTON_L1 -> ControllerPacket.LB_FLAG
        KeyEvent.KEYCODE_BUTTON_R1 -> ControllerPacket.RB_FLAG
        KeyEvent.KEYCODE_BUTTON_THUMBL -> ControllerPacket.LS_CLK_FLAG
        KeyEvent.KEYCODE_BUTTON_THUMBR -> ControllerPacket.RS_CLK_FLAG
        else -> centerButtonFlag(keyCode)
    }

private fun centerButtonFlag(keyCode: Int): Int =
    when (keyCode) {
        KeyEvent.KEYCODE_BUTTON_MODE -> ControllerPacket.SPECIAL_BUTTON_FLAG
        KeyEvent.KEYCODE_BUTTON_START,
        KeyEvent.KEYCODE_MENU -> ControllerPacket.PLAY_FLAG
        KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_BUTTON_SELECT -> ControllerPacket.BACK_FLAG
        // Xbox Series X Share button
        KeyEvent.KEYCODE_MEDIA_RECORD -> ControllerPacket.MISC_FLAG
        // PS4/PS5 touchpad button (prior to 4.10)
        KeyEvent.KEYCODE_BUTTON_1 -> ControllerPacket.TOUCHPAD_FLAG
        else -> dpadFlag(keyCode)
    }

private fun dpadFlag(keyCode: Int): Int =
    when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> ControllerPacket.LEFT_FLAG
        KeyEvent.KEYCODE_DPAD_RIGHT -> ControllerPacket.RIGHT_FLAG
        KeyEvent.KEYCODE_DPAD_UP -> ControllerPacket.UP_FLAG
        KeyEvent.KEYCODE_DPAD_DOWN -> ControllerPacket.DOWN_FLAG
        KeyEvent.KEYCODE_DPAD_UP_LEFT -> ControllerPacket.UP_FLAG or ControllerPacket.LEFT_FLAG
        KeyEvent.KEYCODE_DPAD_UP_RIGHT -> ControllerPacket.UP_FLAG or ControllerPacket.RIGHT_FLAG
        KeyEvent.KEYCODE_DPAD_DOWN_LEFT -> ControllerPacket.DOWN_FLAG or ControllerPacket.LEFT_FLAG
        KeyEvent.KEYCODE_DPAD_DOWN_RIGHT ->
            ControllerPacket.DOWN_FLAG or ControllerPacket.RIGHT_FLAG
        else -> 0
    }

internal fun paddleFlag(scanCode: Int): Int =
    when (scanCode) {
        BTN_TRIGGER_HAPPY5 -> ControllerPacket.PADDLE1_FLAG
        BTN_TRIGGER_HAPPY6 -> ControllerPacket.PADDLE2_FLAG
        BTN_TRIGGER_HAPPY7 -> ControllerPacket.PADDLE3_FLAG
        BTN_TRIGGER_HAPPY8 -> ControllerPacket.PADDLE4_FLAG
        else -> 0
    }

internal fun setButtons(context: InputDeviceContext, flags: Int, down: Boolean) {
    context.inputMap = if (down) context.inputMap or flags else context.inputMap and flags.inv()
}

// Whether the hat of the pad already reports the direction of a D-pad key: the key is a
// duplicate of it
internal fun hatReports(context: InputDeviceContext, keyCode: Int): Boolean =
    when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT -> context.hatXAxisUsed
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN -> context.hatYAxisUsed
        KeyEvent.KEYCODE_DPAD_UP_LEFT,
        KeyEvent.KEYCODE_DPAD_UP_RIGHT,
        KeyEvent.KEYCODE_DPAD_DOWN_LEFT,
        KeyEvent.KEYCODE_DPAD_DOWN_RIGHT -> context.hatXAxisUsed && context.hatYAxisUsed
        else -> false
    }
