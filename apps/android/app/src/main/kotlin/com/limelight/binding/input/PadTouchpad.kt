package com.limelight.binding.input

import android.view.InputDevice
import android.view.MotionEvent
import com.limelight.binding.input.ControllerHandler.InputDeviceContext
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import kotlin.math.max
import kotlin.math.min

internal class PadTouchpad(
    private val conn: NvConnection,
    private val prefConfig: PreferenceConfiguration,
    private val sender: PadInputSender,
) {
    // Normalize the given raw float value into a 0.0-1.0f range; a range with no width puts every
    // value at 0, where the division would make it not a number
    private fun normalizeRawValueWithRange(value: Float, range: InputDevice.MotionRange): Float {
        var normalized = max(value, range.min)
        normalized = min(normalized, range.max)

        normalized -= range.min

        return if (range.range == 0f) 0f else normalized / range.range
    }

    private fun sendTouchpadEventForPointer(
        context: InputDeviceContext,
        event: MotionEvent,
        touchType: Byte,
        pointerIndex: Int,
    ): Boolean {
        val normalizedX =
            normalizeRawValueWithRange(
                event.getX(pointerIndex),
                checkNotNull(context.touchpadXRange),
            )
        val normalizedY =
            normalizeRawValueWithRange(
                event.getY(pointerIndex),
                checkNotNull(context.touchpadYRange),
            )
        val pressureRange = context.touchpadPressureRange
        val normalizedPressure =
            if (pressureRange != null) {
                normalizeRawValueWithRange(event.getPressure(pointerIndex), pressureRange)
            } else {
                0f
            }

        return conn.sendControllerTouchEvent(
            context.controllerNumber.toByte(),
            touchType,
            event.getPointerId(pointerIndex),
            normalizedX,
            normalizedY,
            normalizedPressure,
        ) != MoonBridge.LI_ERR_UNSUPPORTED
    }

    // When we're working with a mouse source instead of a touchpad, we're quite limited in
    // what useful input we can provide via the controller API. The ABS_X/ABS_Y values are
    // screen coordinates rather than touchpad coordinates. For now, we will just support
    // the clickpad button and nothing else.
    fun handleMouseSourceEvent(context: InputDeviceContext, event: MotionEvent): Boolean {
        // Unlike the touchpad where down and up refer to individual touches on the touchpad,
        // down and up on a mouse indicates the state of the left mouse button.
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> setTouchpadButton(context, down = true)
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> setTouchpadButton(context, down = false)
            else -> {}
        }

        return !prefConfig.gamepadTouchpadAsMouse
    }

    fun handleTouchpadSourceEvent(context: InputDeviceContext, event: MotionEvent) =
        when (event.actionMasked) {
            MotionEvent.ACTION_BUTTON_PRESS -> handleClickpadButton(context, event, down = true)
            MotionEvent.ACTION_BUTTON_RELEASE -> handleClickpadButton(context, event, down = false)
            else -> sendTouchpadTouch(context, event)
        }

    // The primary button of a touchpad is the touchpad button of the pad
    private fun handleClickpadButton(
        context: InputDeviceContext,
        event: MotionEvent,
        down: Boolean,
    ): Boolean {
        if (event.actionButton != MotionEvent.BUTTON_PRIMARY) {
            return false
        }

        setTouchpadButton(context, down)
        // Report as unhandled event to trigger mouse handling
        return !prefConfig.gamepadTouchpadAsMouse
    }

    private fun setTouchpadButton(context: InputDeviceContext, down: Boolean) {
        setButtons(context, ControllerPacket.TOUCHPAD_FLAG, down)
        sender.send(context)
    }

    private fun sendTouchpadTouch(context: InputDeviceContext, event: MotionEvent): Boolean {
        // Bail if the user wants gamepad touchpads to control the mouse
        //
        // NB: We do this after processing ACTION_BUTTON_PRESS and ACTION_BUTTON_RELEASE
        // because we want to still send the touchpad button via the gamepad even when
        // configured to use the touchpad for mouse control.
        //
        // If we don't have X and Y ranges, we can't process this event either
        if (
            prefConfig.gamepadTouchpadAsMouse ||
                context.touchpadXRange == null ||
                context.touchpadYRange == null
        ) {
            return false
        }

        // Down and Up events impact the action index pointer
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN ->
                sendTouchpadEventForPointer(
                    context,
                    event,
                    MoonBridge.LI_TOUCH_EVENT_DOWN,
                    event.actionIndex,
                )
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP ->
                sendTouchpadEventForPointer(context, event, touchUpType(event), event.actionIndex)
            MotionEvent.ACTION_MOVE -> sendTouchpadMoves(context, event)
            MotionEvent.ACTION_CANCEL -> sendTouchpadCancelAll(context)
            // Another action is no touch: it is left to the system
            else -> false
        }
    }

    private fun touchUpType(event: MotionEvent): Byte =
        if ((event.flags and MotionEvent.FLAG_CANCELED) != 0) {
            MoonBridge.LI_TOUCH_EVENT_CANCEL
        } else {
            MoonBridge.LI_TOUCH_EVENT_UP
        }

    // Move events may impact all active pointers
    private fun sendTouchpadMoves(context: InputDeviceContext, event: MotionEvent): Boolean {
        for (i in 0 until event.pointerCount) {
            if (!sendTouchpadEventForPointer(context, event, MoonBridge.LI_TOUCH_EVENT_MOVE, i)) {
                // Controller touch events are not supported by the host
                return false
            }
        }
        return true
    }

    // ACTION_CANCEL applies to *all* pointers in the gesture, so it is CANCEL_ALL rather than
    // CANCEL. For a single pointer cancellation, that's indicated via FLAG_CANCELED on a
    // ACTION_POINTER_UP.
    // https://developer.android.com/develop/ui/views/touch-and-input/gestures/multi
    private fun sendTouchpadCancelAll(context: InputDeviceContext): Boolean =
        conn.sendControllerTouchEvent(
            context.controllerNumber.toByte(),
            MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL,
            0,
            0f,
            0f,
            0f,
        ) != MoonBridge.LI_ERR_UNSUPPORTED
}
