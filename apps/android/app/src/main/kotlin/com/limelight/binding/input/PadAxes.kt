package com.limelight.binding.input

import android.view.MotionEvent
import com.limelight.binding.input.ControllerHandler.GenericControllerContext
import com.limelight.binding.input.ControllerHandler.InputDeviceContext
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.utils.Vector2d

private const val STICK_MAX = 0x7FFE
private const val TRIGGER_MAX = 0xFF
private const val HAT_THRESHOLD = 0.5

internal fun populateCachedVector(
    context: GenericControllerContext,
    x: Float,
    y: Float,
): Vector2d {
    context.stickVector.initialize(x, y)
    return context.stickVector
}

// A value past 1 would wrap in the short and flip the stick to the other side
internal fun stickShort(value: Float): Short =
    (value.coerceIn(-1f, 1f) * STICK_MAX).toInt().toShort()

// The same for a trigger, whose byte would wrap to a small value
internal fun triggerByte(value: Float): Byte =
    (value.coerceIn(0f, 1f) * TRIGGER_MAX).toInt().toByte()

internal fun handleDeadZone(stickVector: Vector2d, deadzoneRadius: Float) {
    if (stickVector.magnitude <= deadzoneRadius) {
        // Deadzone
        stickVector.initialize(0f, 0f)
    }

    // We're not normalizing here because we let the computer handle the deadzones.
    // Normalizing can make the deadzones larger than they should be after the computer also
    // evaluates the deadzone.
}

internal fun applyAxes(context: InputDeviceContext, event: MotionEvent) {
    // We purposefully ignore the historical values in the motion event as it makes
    // the controller feel sluggish for some users.

    if (context.leftStickXAxis != -1 && context.leftStickYAxis != -1) {
        val leftStickVector =
            populateCachedVector(
                context,
                event.getAxisValue(context.leftStickXAxis),
                event.getAxisValue(context.leftStickYAxis),
            )

        handleDeadZone(leftStickVector, context.leftStickDeadzoneRadius)

        context.leftStickX = stickShort(leftStickVector.x)
        context.leftStickY = stickShort(-leftStickVector.y)
    }

    if (context.rightStickXAxis != -1 && context.rightStickYAxis != -1) {
        val rightStickVector =
            populateCachedVector(
                context,
                event.getAxisValue(context.rightStickXAxis),
                event.getAxisValue(context.rightStickYAxis),
            )

        handleDeadZone(rightStickVector, context.rightStickDeadzoneRadius)

        context.rightStickX = stickShort(rightStickVector.x)
        context.rightStickY = stickShort(-rightStickVector.y)
    }

    if (context.leftTriggerAxis != -1 && context.rightTriggerAxis != -1) {
        setTriggerValues(
            context,
            event.getAxisValue(context.leftTriggerAxis),
            event.getAxisValue(context.rightTriggerAxis),
        )
    }

    if (context.hatXAxis != -1 && context.hatYAxis != -1) {
        setHatButtons(
            context,
            event.getAxisValue(MotionEvent.AXIS_HAT_X),
            event.getAxisValue(MotionEvent.AXIS_HAT_Y),
        )
    }
}

private fun setTriggerValues(context: InputDeviceContext, lt: Float, rt: Float) {
    var leftTriggerValue = lt
    var rightTriggerValue = rt

    // Android sends an initial 0 value for trigger axes even if the trigger
    // should be negative when idle. After the first touch, the axes will go back
    // to normal behavior, so ignore triggersIdleNegative for each trigger until
    // first touch.
    if (leftTriggerValue != 0f) {
        context.leftTriggerAxisUsed = true
    }
    if (rightTriggerValue != 0f) {
        context.rightTriggerAxisUsed = true
    }
    if (context.triggersIdleNegative) {
        if (context.leftTriggerAxisUsed) {
            leftTriggerValue = (leftTriggerValue + 1) / 2
        }
        if (context.rightTriggerAxisUsed) {
            rightTriggerValue = (rightTriggerValue + 1) / 2
        }
    }

    if (leftTriggerValue <= context.triggerDeadzone) {
        leftTriggerValue = 0f
    }
    if (rightTriggerValue <= context.triggerDeadzone) {
        rightTriggerValue = 0f
    }

    context.leftTrigger = triggerByte(leftTriggerValue)
    context.rightTrigger = triggerByte(rightTriggerValue)
}

private fun setHatButtons(context: InputDeviceContext, hatX: Float, hatY: Float) {
    context.inputMap =
        context.inputMap and (ControllerPacket.LEFT_FLAG or ControllerPacket.RIGHT_FLAG).inv()
    if (hatX < -HAT_THRESHOLD) {
        context.inputMap = context.inputMap or ControllerPacket.LEFT_FLAG
        context.hatXAxisUsed = true
    } else if (hatX > HAT_THRESHOLD) {
        context.inputMap = context.inputMap or ControllerPacket.RIGHT_FLAG
        context.hatXAxisUsed = true
    }

    context.inputMap =
        context.inputMap and (ControllerPacket.UP_FLAG or ControllerPacket.DOWN_FLAG).inv()
    if (hatY < -HAT_THRESHOLD) {
        context.inputMap = context.inputMap or ControllerPacket.UP_FLAG
        context.hatYAxisUsed = true
    } else if (hatY > HAT_THRESHOLD) {
        context.inputMap = context.inputMap or ControllerPacket.DOWN_FLAG
        context.hatYAxisUsed = true
    }
}
