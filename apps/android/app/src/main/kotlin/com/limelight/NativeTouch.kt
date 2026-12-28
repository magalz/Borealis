package com.limelight

import android.view.MotionEvent
import android.view.View
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.stream.StreamNotice
import io.github.magalz.borealis.stream.StreamSession
import io.github.magalz.borealis.stream.TouchMode

internal class NativeTouch(
    private val conn: NvConnection,
    private val geometry: PointerGeometry,
    private val session: () -> StreamSession,
) {
    // BOREALIS: true once the host refused a touch event; its answer holds for the whole stream
    // (stream)
    private var nativeTouchRefused = false

    // BOREALIS: the down time of the gesture whose finger the host took and may still have down on
    // the PC (stream)
    private var touchDownTime = NO_GESTURE

    // BOREALIS: the down time of the gesture whose finger the app cancelled: a move of it would put
    // the finger down again on the PC, so the rest of that gesture is dropped (stream)
    private var cancelledDownTime = NO_GESTURE

    private fun sendTouchEventForPointer(
        view: View,
        event: MotionEvent,
        eventType: Byte,
        pointerIndex: Int,
    ): Boolean {
        // BOREALIS: before the first layout the stream view has no size to place the touch on
        if (!geometry.streamViewHasSize()) return true
        val normalizedCoords = geometry.getStreamViewRelativeNormalizedXY(view, event, pointerIndex)
        val normalizedContactArea = geometry.getStreamViewNormalizedContactArea(event, pointerIndex)
        return conn.sendTouchEvent(
            eventType,
            event.getPointerId(pointerIndex),
            normalizedCoords[0],
            normalizedCoords[1],
            geometry.getPressureOrDistance(event, pointerIndex),
            normalizedContactArea[0],
            normalizedContactArea[1],
            geometry.getRotationDegrees(event, pointerIndex),
        ) != MoonBridge.LI_ERR_UNSUPPORTED
    }

    // BOREALIS: sends the fingers to the host as touch events (the Native touch mode). False when
    // the touch contexts take the event: it is no touch of a finger, the host refused it before
    // (nativeTouchRefused) or refuses it now, which puts the session in Direct (stream)
    private fun trySendTouchEvent(view: View, event: MotionEvent): Boolean {
        val eventType = geometry.getLiTouchTypeFromEvent(event)
        if (nativeTouchRefused || eventType < 0) {
            return false
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) cancelledDownTime = NO_GESTURE
        // A hover and the cancel of the whole gesture put nothing down
        val putsNothingDown =
            eventType == MoonBridge.LI_TOUCH_EVENT_HOVER ||
                eventType == MoonBridge.LI_TOUCH_EVENT_HOVER_LEAVE ||
                eventType == MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL
        if (event.downTime == cancelledDownTime && !putsNothingDown) return true

        val taken = sendTouchEvents(view, event, eventType)
        if (taken) {
            noteNativeTouch(event)
        } else {
            fallBackToDirectTouch()
        }
        return taken
    }

    // BOREALIS: a finger that the host took is down until its up or cancel. A move puts it down
    // there too, when it was sent (stream)
    private fun noteNativeTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN -> touchDownTime = event.downTime

            MotionEvent.ACTION_MOVE ->
                if (geometry.streamViewHasSize()) touchDownTime = event.downTime

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> touchDownTime = NO_GESTURE
        }
    }

    // BOREALIS: the host takes no touch events (LI_ERR_UNSUPPORTED). What a host supports does not
    // change during a stream, so the session goes to Direct for the rest of it, where the pen
    // events ask the host again each time (stream)
    private fun fallBackToDirectTouch() {
        nativeTouchRefused = true
        // A host that refused took no finger: nothing to cancel when the mode changes
        touchDownTime = NO_GESTURE
        BorealisLog.i(LogTag.INPUT, "the host takes no touch events, the touch mode is direct")
        showDirectTouch()
    }

    // BOREALIS: Direct stands for the Native that the host refused, and the notice says so (stream)
    private fun showDirectTouch() {
        session().setTouchMode(TouchMode.DIRECT)
        session().notify(StreamNotice.NativeTouchRefused)
    }

    // BOREALIS: cancels the finger the host took, once, when its up can no longer come (stream)
    fun cancelNativeTouch() {
        if (touchDownTime == NO_GESTURE) return
        cancelledDownTime = touchDownTime
        touchDownTime = NO_GESTURE
        sendCancelAllTouches()
    }

    // BOREALIS: asked before the contexts change; false for a Native that was refused, which is
    // Direct again (stream)
    fun touchModeChanging(mode: TouchMode): Boolean {
        val refused = mode == TouchMode.NATIVE && nativeTouchRefused
        if (mode != TouchMode.NATIVE) cancelNativeTouch()
        if (refused) showDirectTouch()
        return !refused
    }

    private fun sendCancelAllTouches(): Int =
        conn.sendTouchEvent(
            MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL,
            0,
            0f,
            0f,
            0f,
            0f,
            0f,
            MoonBridge.LI_ROT_UNKNOWN,
        )

    // Sends each pointer of a move to the host, in index order, and stops at the first that the
    // host refuses (false).
    private fun sendTouchMove(view: View, event: MotionEvent, eventType: Byte): Boolean {
        for (i in 0 until event.pointerCount) {
            if (!sendTouchEventForPointer(view, event, eventType, i)) {
                return false
            }
        }
        return true
    }

    // True when the host took the event, false when it answered that touch is not supported.
    private fun sendTouchEvents(view: View, event: MotionEvent, eventType: Byte): Boolean =
        when (event.actionMasked) {
            // Move events may impact all active pointers
            MotionEvent.ACTION_MOVE -> sendTouchMove(view, event, eventType)
            // Cancel impacts all active pointers
            MotionEvent.ACTION_CANCEL -> sendCancelAllTouches() != MoonBridge.LI_ERR_UNSUPPORTED
            // Up, Down, and Hover events are specific to the action index
            else -> sendTouchEventForPointer(view, event, eventType, event.actionIndex)
        }

    // BOREALIS: whether the Native touch mode sends this finger to the host as a touch event and
    // the host takes it; a host that refuses puts the session in Direct (stream)
    fun hostTookTouch(touchMode: TouchMode, view: View?, event: MotionEvent): Boolean =
        touchMode == TouchMode.NATIVE && view != null && trySendTouchEvent(view, event)

    private companion object {
        const val NO_GESTURE = -1L
    }
}
