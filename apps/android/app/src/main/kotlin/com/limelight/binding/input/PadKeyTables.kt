package com.limelight.binding.input

import android.view.KeyEvent

internal const val REMAP_IGNORE = -1
internal const val REMAP_CONSUME = -2

// Not a key code: a step of handleRemapping that has no answer for the key
internal const val REMAP_NONE = -3

// Linux evdev codes (linux/input-event-codes.h): the scan codes of the key events
internal const val KEY_RECORD = 167
private const val KEY_MENU = 139
private const val BTN_SOUTH = 0x130
private const val BTN_EAST = 0x131
internal const val BTN_C = 0x132
private const val BTN_NORTH = 0x133
private const val BTN_WEST = 0x134
private const val BTN_Z = 0x135
private const val BTN_TL = 0x136
private const val BTN_TR = 0x137
private const val BTN_TL2 = 0x138
private const val BTN_TR2 = 0x139
private const val BTN_SELECT = 0x13A
private const val BTN_START = 0x13B
private const val BTN_MODE = 0x13C
internal const val BTN_THUMBL = 0x13D
internal const val BTN_TRIGGER_HAPPY1 = 0x2C0
internal const val BTN_TRIGGER_HAPPY2 = 0x2C1
internal const val BTN_TRIGGER_HAPPY3 = 0x2C2
internal const val BTN_TRIGGER_HAPPY4 = 0x2C3
internal const val BTN_TRIGGER_HAPPY5 = 0x2C4
internal const val BTN_TRIGGER_HAPPY6 = 0x2C5
internal const val BTN_TRIGGER_HAPPY7 = 0x2C6
internal const val BTN_TRIGGER_HAPPY8 = 0x2C7

// The special buttons of the ASUS ROG Kunai that map to Start and Select
private const val KUNAI_START_1 = 264
private const val KUNAI_SELECT_1 = 265
private const val KUNAI_START_2 = 266
private const val KUNAI_SELECT_2 = 267

// The face buttons, the bumpers and the triggers, then the buttons in the middle
internal fun switchButton(scanCode: Int): Int =
    when (scanCode) {
        BTN_SOUTH -> KeyEvent.KEYCODE_BUTTON_A
        BTN_EAST -> KeyEvent.KEYCODE_BUTTON_B
        BTN_C -> KeyEvent.KEYCODE_BUTTON_X
        BTN_NORTH -> KeyEvent.KEYCODE_BUTTON_Y
        BTN_WEST -> KeyEvent.KEYCODE_BUTTON_L1
        BTN_Z -> KeyEvent.KEYCODE_BUTTON_R1
        BTN_TL -> KeyEvent.KEYCODE_BUTTON_L2
        BTN_TR -> KeyEvent.KEYCODE_BUTTON_R2
        else -> switchCenterButton(scanCode)
    }

private fun switchCenterButton(scanCode: Int): Int =
    when (scanCode) {
        BTN_TL2 -> KeyEvent.KEYCODE_BUTTON_SELECT
        BTN_TR2 -> KeyEvent.KEYCODE_BUTTON_START
        BTN_SELECT -> KeyEvent.KEYCODE_BUTTON_THUMBL
        BTN_START -> KeyEvent.KEYCODE_BUTTON_THUMBR
        BTN_THUMBL -> KeyEvent.KEYCODE_BUTTON_MODE
        else -> REMAP_NONE
    }

// Android's Generic.kl swaps BTN_NORTH and BTN_WEST
internal fun linuxFaceButton(scanCode: Int): Int =
    when (scanCode) {
        BTN_SOUTH -> KeyEvent.KEYCODE_BUTTON_A
        BTN_EAST -> KeyEvent.KEYCODE_BUTTON_B
        BTN_NORTH -> KeyEvent.KEYCODE_BUTTON_Y
        BTN_WEST -> KeyEvent.KEYCODE_BUTTON_X
        else -> REMAP_NONE
    }

internal fun dualShock4Button(scanCode: Int): Int =
    when (scanCode) {
        BTN_SOUTH -> KeyEvent.KEYCODE_BUTTON_X
        BTN_EAST -> KeyEvent.KEYCODE_BUTTON_A
        BTN_C -> KeyEvent.KEYCODE_BUTTON_B
        BTN_NORTH -> KeyEvent.KEYCODE_BUTTON_Y
        BTN_WEST -> KeyEvent.KEYCODE_BUTTON_L1
        BTN_Z -> KeyEvent.KEYCODE_BUTTON_R1
        /*
        **** Using analog triggers instead ****
        case 310:
            return KeyEvent.KEYCODE_BUTTON_L2;
        case 311:
            return KeyEvent.KEYCODE_BUTTON_R2;
        */
        BTN_TL2 -> KeyEvent.KEYCODE_BUTTON_SELECT
        BTN_TR2 -> KeyEvent.KEYCODE_BUTTON_START
        BTN_SELECT -> KeyEvent.KEYCODE_BUTTON_THUMBL
        BTN_START -> KeyEvent.KEYCODE_BUTTON_THUMBR
        BTN_MODE -> KeyEvent.KEYCODE_BUTTON_MODE
        else -> REMAP_CONSUME
    }

internal fun servalButton(scanCode: Int): Int =
    when (scanCode) {
        BTN_SELECT -> KeyEvent.KEYCODE_BUTTON_SELECT
        BTN_START -> KeyEvent.KEYCODE_BUTTON_START
        else -> REMAP_NONE
    }

internal fun xboxBluetoothButton(event: KeyEvent): Int {
    // The buttons that are not here are mapped correctly
    val keyCode =
        when (event.scanCode) {
            BTN_C -> KeyEvent.KEYCODE_BUTTON_X
            BTN_NORTH -> KeyEvent.KEYCODE_BUTTON_Y
            BTN_WEST -> KeyEvent.KEYCODE_BUTTON_L1
            BTN_Z -> KeyEvent.KEYCODE_BUTTON_R1
            BTN_TL -> KeyEvent.KEYCODE_BUTTON_SELECT
            BTN_TR -> KeyEvent.KEYCODE_BUTTON_START
            BTN_TL2 -> KeyEvent.KEYCODE_BUTTON_THUMBL
            BTN_TR2 -> KeyEvent.KEYCODE_BUTTON_THUMBR
            KEY_MENU -> KeyEvent.KEYCODE_BUTTON_MODE
            else -> REMAP_NONE
        }

    // The Xbox button is sent as MENU
    if (keyCode == REMAP_NONE && event.keyCode == KeyEvent.KEYCODE_MENU) {
        return KeyEvent.KEYCODE_BUTTON_MODE
    }
    return keyCode
}

// ROG Kunai has special M1-M4 buttons that are accessible via the
// joycon-style detachable controllers that we should map to Start
// and Select.
internal fun kunaiButton(scanCode: Int): Int =
    when (scanCode) {
        KUNAI_START_1,
        KUNAI_START_2 -> KeyEvent.KEYCODE_BUTTON_START
        KUNAI_SELECT_1,
        KUNAI_SELECT_2 -> KeyEvent.KEYCODE_BUTTON_SELECT
        else -> REMAP_NONE
    }

internal fun handleFlipFaceButtons(keyCode: Int): Int {
    return when (keyCode) {
        KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_BUTTON_B
        KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BUTTON_A
        KeyEvent.KEYCODE_BUTTON_X -> KeyEvent.KEYCODE_BUTTON_Y
        KeyEvent.KEYCODE_BUTTON_Y -> KeyEvent.KEYCODE_BUTTON_X
        else -> keyCode
    }
}
