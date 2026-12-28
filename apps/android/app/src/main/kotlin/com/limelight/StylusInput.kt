package com.limelight

import android.view.MotionEvent
import android.view.View
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.jni.MoonBridge

internal class StylusInput(
    private val conn: () -> NvConnection,
    private val geometry: PointerGeometry,
) {
    // BOREALIS: the down time of the gesture whose pen the host has down, and of the one whose pen
    // the app cancelled: a move of that contact would put it down again on the host (stream)
    private var penDownTime = NO_GESTURE
    private var cancelledPenDownTime = NO_GESTURE

    private fun sendPenEventForPointer(
        view: View,
        event: MotionEvent,
        eventType: Byte,
        toolType: Byte,
        pointerIndex: Int,
    ): Boolean {
        // BOREALIS: before the first layout the stream view has no size to place the pen on
        if (!geometry.streamViewHasSize()) return true
        // BOREALIS: a new press ends the cancel; until then the contact is taken and not sent
        if (eventType == MoonBridge.LI_TOUCH_EVENT_DOWN) cancelledPenDownTime = NO_GESTURE
        val ofTheContact =
            eventType == MoonBridge.LI_TOUCH_EVENT_MOVE ||
                eventType == MoonBridge.LI_TOUCH_EVENT_UP ||
                eventType == MoonBridge.LI_TOUCH_EVENT_CANCEL
        if (event.downTime == cancelledPenDownTime && ofTheContact) return true
        var penButtons: Byte = 0
        if ((event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) {
            penButtons = (penButtons.toInt() or MoonBridge.LI_PEN_BUTTON_PRIMARY.toInt()).toByte()
        }
        if ((event.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY) != 0) {
            penButtons = (penButtons.toInt() or MoonBridge.LI_PEN_BUTTON_SECONDARY.toInt()).toByte()
        }

        var tiltDegrees = MoonBridge.LI_TILT_UNKNOWN
        val dev = event.device
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_TILT, event.source) != null) {
                tiltDegrees =
                    Math.toDegrees(
                            event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex).toDouble()
                        )
                        .toInt()
                        .toByte()
            }
        }

        val normalizedCoords = geometry.getStreamViewRelativeNormalizedXY(view, event, pointerIndex)
        val normalizedContactArea = geometry.getStreamViewNormalizedContactArea(event, pointerIndex)
        val taken =
            conn()
                .sendPenEvent(
                    eventType,
                    toolType,
                    penButtons,
                    normalizedCoords[0],
                    normalizedCoords[1],
                    geometry.getPressureOrDistance(event, pointerIndex),
                    normalizedContactArea[0],
                    normalizedContactArea[1],
                    geometry.getRotationDegrees(event, pointerIndex),
                    tiltDegrees,
                ) != MoonBridge.LI_ERR_UNSUPPORTED
        if (taken) notePen(eventType, event.downTime)
        return taken
    }

    // BOREALIS: what the host was told about the contact of the pen
    private fun notePen(eventType: Byte, downTime: Long) {
        when (eventType) {
            MoonBridge.LI_TOUCH_EVENT_DOWN,
            MoonBridge.LI_TOUCH_EVENT_MOVE -> penDownTime = downTime
            MoonBridge.LI_TOUCH_EVENT_UP,
            MoonBridge.LI_TOUCH_EVENT_CANCEL -> penDownTime = NO_GESTURE
        }
    }

    // BOREALIS: cancels the pen that the host has down, once: the input is let go (stream)
    fun cancelPen() {
        if (penDownTime == NO_GESTURE) return
        cancelledPenDownTime = penDownTime
        sendCancelAllPens()
    }

    private fun sendCancelAllPens(): Int {
        penDownTime = NO_GESTURE
        return conn()
            .sendPenEvent(
                MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL,
                MoonBridge.LI_TOOL_TYPE_UNKNOWN,
                0,
                0f,
                0f,
                0f,
                0f,
                0f,
                MoonBridge.LI_ROT_UNKNOWN,
                MoonBridge.LI_TILT_UNKNOWN,
            )
    }

    private fun convertToolTypeToStylusToolType(event: MotionEvent, pointerIndex: Int): Byte {
        return when (event.getToolType(pointerIndex)) {
            MotionEvent.TOOL_TYPE_ERASER -> MoonBridge.LI_TOOL_TYPE_ERASER
            MotionEvent.TOOL_TYPE_STYLUS -> MoonBridge.LI_TOOL_TYPE_PEN
            else -> MoonBridge.LI_TOOL_TYPE_UNKNOWN
        }
    }

    // Sends each stylus pointer of a move to the host, in index order, and stops at the first
    // that the host refuses (false). True when the event had a stylus pointer, false when it had
    // none.
    private fun sendPenMove(view: View, event: MotionEvent, eventType: Byte): Boolean {
        var handledStylusEvent = false
        for (i in 0 until event.pointerCount) {
            val toolType = convertToolTypeToStylusToolType(event, i)
            if (toolType == MoonBridge.LI_TOOL_TYPE_UNKNOWN) {
                // Not a stylus pointer, so skip it
                continue
            }
            // This pointer is a stylus, so we'll report that we handled this event
            handledStylusEvent = true

            if (!sendPenEventForPointer(view, event, eventType, toolType, i)) {
                // Pen events aren't supported by the host
                return false
            }
        }
        return handledStylusEvent
    }

    fun trySendPenEvent(view: View, event: MotionEvent): Boolean {
        val eventType = geometry.getLiTouchTypeFromEvent(event)
        if (eventType < 0) {
            return false
        }

        return when (event.actionMasked) {
            // Move events may impact all active pointers
            MotionEvent.ACTION_MOVE -> sendPenMove(view, event, eventType)
            // Cancel impacts all active pointers
            MotionEvent.ACTION_CANCEL -> sendCancelAllPens() != MoonBridge.LI_ERR_UNSUPPORTED
            // Up, Down, and Hover events are specific to the action index
            else -> {
                val toolType = convertToolTypeToStylusToolType(event, event.actionIndex)
                // A pointer that is no stylus is no pen event
                toolType != MoonBridge.LI_TOOL_TYPE_UNKNOWN &&
                    sendPenEventForPointer(view, event, eventType, toolType, event.actionIndex)
            }
        }
    }

    private companion object {
        const val NO_GESTURE = -1L
    }
}
