package com.limelight.binding.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.limelight.LimeLog
import com.limelight.binding.input.ControllerHandler.InputDeviceContext
import kotlin.math.abs
import kotlin.math.max

internal const val DEFAULT_TRIGGER_DEADZONE = 0.13f
internal const val MAX_TRIGGER_DEADZONE = 0.30f

internal fun readTouchpadRanges(context: InputDeviceContext, dev: InputDevice) {
    context.touchpadXRange = dev.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_TOUCHPAD)
    context.touchpadYRange = dev.getMotionRange(MotionEvent.AXIS_Y, InputDevice.SOURCE_TOUCHPAD)
    context.touchpadPressureRange =
        dev.getMotionRange(MotionEvent.AXIS_PRESSURE, InputDevice.SOURCE_TOUCHPAD)
}

internal fun chooseLeftStick(context: InputDeviceContext, dev: InputDevice) {
    context.leftStickXAxis = MotionEvent.AXIS_X
    context.leftStickYAxis = MotionEvent.AXIS_Y
    if (
        getMotionRangeForJoystickAxis(dev, context.leftStickXAxis) != null &&
            getMotionRangeForJoystickAxis(dev, context.leftStickYAxis) != null
    ) {
        // This is a gamepad
        context.hasJoystickAxes = true
    }
}

internal fun chooseTriggerAxes(context: InputDeviceContext, dev: InputDevice) {
    val leftTriggerRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_LTRIGGER)
    val rightTriggerRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RTRIGGER)
    val brakeRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_BRAKE)
    val gasRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_GAS)
    val throttleRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_THROTTLE)
    if (leftTriggerRange != null && rightTriggerRange != null) {
        // Some controllers use LTRIGGER and RTRIGGER (like Ouya)
        context.leftTriggerAxis = MotionEvent.AXIS_LTRIGGER
        context.rightTriggerAxis = MotionEvent.AXIS_RTRIGGER
    } else if (brakeRange != null && gasRange != null) {
        // Others use GAS and BRAKE (like Moga)
        context.leftTriggerAxis = MotionEvent.AXIS_BRAKE
        context.rightTriggerAxis = MotionEvent.AXIS_GAS
    } else if (brakeRange != null && throttleRange != null) {
        // Others use THROTTLE and BRAKE (like Xiaomi)
        context.leftTriggerAxis = MotionEvent.AXIS_BRAKE
        context.rightTriggerAxis = MotionEvent.AXIS_THROTTLE
    } else {
        chooseTriggersOnRxRy(context, dev)
    }
}

private fun chooseTriggersOnRxRy(context: InputDeviceContext, dev: InputDevice) {
    val rxRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RX)
    val ryRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RY)
    if (rxRange != null && ryRange != null && dev.name != null) {
        if (dev.vendorId == VENDOR_SONY) { // Sony
            detectDualShock4Mapping(context, dev)
        }

        if (context.isNonStandardDualShock4) {
            // The old DS4 driver uses RX and RY for triggers
            context.leftTriggerAxis = MotionEvent.AXIS_RX
            context.rightTriggerAxis = MotionEvent.AXIS_RY

            // DS4 has Select and Mode buttons (possibly mapped non-standard)
            context.hasSelect = true
            context.hasMode = true
        } else {
            // If it's not a non-standard DS4 controller, it's probably an Xbox controller
            // or other sane controller that uses RX and RY for right stick and Z and RZ for
            // triggers.
            context.rightStickXAxis = MotionEvent.AXIS_RX
            context.rightStickYAxis = MotionEvent.AXIS_RY

            // While it's likely that Z and RZ are triggers, we may have digital trigger
            // buttons instead. We must check that we actually have Z and RZ axes before
            // assigning them.
            if (
                getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_Z) != null &&
                    getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RZ) != null
            ) {
                context.leftTriggerAxis = MotionEvent.AXIS_Z
                context.rightTriggerAxis = MotionEvent.AXIS_RZ
            }
        }

        // Triggers always idle negative on axes that are centered at zero
        context.triggersIdleNegative = true
    }
}

private fun detectDualShock4Mapping(context: InputDeviceContext, dev: InputDevice) {
    if (dev.hasKeys(KeyEvent.KEYCODE_BUTTON_C)[0]) {
        LimeLog.info("Detected non-standard DualShock 4 mapping")
        context.isNonStandardDualShock4 = true
    } else {
        LimeLog.info("Detected DualShock 4 (Linux standard mapping)")
        context.usesLinuxGamepadStandardFaceButtons = true
    }
}

internal fun chooseRightStick(context: InputDeviceContext, dev: InputDevice) {
    if (context.rightStickXAxis == -1 && context.rightStickYAxis == -1) {
        val zRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_Z)
        val rzRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RZ)

        // Most other controllers use Z and RZ for the right stick
        if (zRange != null && rzRange != null) {
            context.rightStickXAxis = MotionEvent.AXIS_Z
            context.rightStickYAxis = MotionEvent.AXIS_RZ
        } else {
            val rxRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RX)
            val ryRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RY)

            // Try RX and RY now
            if (rxRange != null && ryRange != null) {
                context.rightStickXAxis = MotionEvent.AXIS_RX
                context.rightStickYAxis = MotionEvent.AXIS_RY
            }
        }
    }
}

// Some devices have "hats" for d-pads
internal fun chooseHat(context: InputDeviceContext, dev: InputDevice) {
    val hatXRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_HAT_X)
    val hatYRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_HAT_Y)
    if (hatXRange != null && hatYRange != null) {
        context.hatXAxis = MotionEvent.AXIS_HAT_X
        context.hatYAxis = MotionEvent.AXIS_HAT_Y
    }
}

internal fun chooseStickDeadzones(context: InputDeviceContext, stickDeadzone: Float) {
    if (context.leftStickXAxis != -1 && context.leftStickYAxis != -1) {
        context.leftStickDeadzoneRadius = stickDeadzone
    }

    if (context.rightStickXAxis != -1 && context.rightStickYAxis != -1) {
        context.rightStickDeadzoneRadius = stickDeadzone
    }
}

internal fun chooseTriggerDeadzone(context: InputDeviceContext, dev: InputDevice) {
    if (context.leftTriggerAxis != -1 && context.rightTriggerAxis != -1) {
        val ltRange = getMotionRangeForJoystickAxis(dev, context.leftTriggerAxis)
        val rtRange = getMotionRangeForJoystickAxis(dev, context.rightTriggerAxis)

        // It's important to have a valid deadzone so controller packet batching works properly
        context.triggerDeadzone =
            max(abs(checkNotNull(ltRange).flat), abs(checkNotNull(rtRange).flat))

        // For triggers without (valid) deadzones, we'll use 13% (around XInput's default)
        if (
            context.triggerDeadzone < DEFAULT_TRIGGER_DEADZONE ||
                context.triggerDeadzone > MAX_TRIGGER_DEADZONE
        ) {
            context.triggerDeadzone = DEFAULT_TRIGGER_DEADZONE
        }
    }
}
