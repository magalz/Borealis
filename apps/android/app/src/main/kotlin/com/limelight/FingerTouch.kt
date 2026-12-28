package com.limelight

import android.os.Build
import android.view.MotionEvent
import android.view.View
import com.limelight.binding.input.touch.TouchContext
import com.limelight.binding.input.virtual_controller.VirtualController
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ui.StreamView
import io.github.magalz.borealis.stream.StreamSession
import io.github.magalz.borealis.stream.TouchContexts
import io.github.magalz.borealis.stream.TouchMode

internal class FingerTouch(
    private val streamView: StreamView,
    private val prefConfig: PreferenceConfiguration,
    private val session: () -> StreamSession,
    private val nativeTouch: NativeTouch,
    private val controllerMode: () -> VirtualController.ControllerMode?,
    private val toggleKeyboard: () -> Unit,
) {
    // Only 2 touches are supported
    val touchContextMap = arrayOfNulls<TouchContext>(2)
    private var threeFingerDownTime: Long? = null

    // Three fingers are down: notes when, and cancels the first and second touches to avoid
    // erroneous events
    private fun startThreeFingerGesture(event: MotionEvent) {
        threeFingerDownTime = event.eventTime
        for (aTouchContext in touchContextMap) {
            touchContextEntry(aTouchContext).cancelTouch()
        }
    }

    // A finger went down: every touch context learns how many fingers are down, then the context of
    // this finger starts its touch.
    private fun fingerDown(context: TouchContext, event: MotionEvent, eventX: Int, eventY: Int) {
        for (touchContext in touchContextMap) {
            touchContextEntry(touchContext).setPointerCount(event.pointerCount)
        }
        context.touchDownEvent(eventX, eventY, event.eventTime, true)
    }

    // The last finger lifts soon after the third went down, and the gesture is still on: a tap of
    // three fingers. Android 13 marks a lift that it cancelled; before that a lift is a lift.
    private fun endsThreeFingerTap(event: MotionEvent): Boolean {
        val downTime = threeFingerDownTime ?: return false
        return event.pointerCount == 1 &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                (event.flags and MotionEvent.FLAG_CANCELED) == 0) &&
            event.eventTime - downTime < THREE_FINGER_TAP_THRESHOLD
    }

    // A finger lifted: its touch ends (cancelled when Android cancelled it), then every touch
    // context learns how many fingers are left.
    private fun liftFinger(context: TouchContext, event: MotionEvent, eventX: Int, eventY: Int) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                (event.flags and MotionEvent.FLAG_CANCELED) != 0
        ) {
            context.cancelTouch()
        } else {
            context.touchUpEvent(eventX, eventY, event.eventTime)
        }

        for (touchContext in touchContextMap) {
            touchContextEntry(touchContext).setPointerCount(event.pointerCount - 1)
        }
    }

    // The first finger lifted and a second one is left: the original secondary touch now becomes
    // primary.
    private fun promoteSecondFinger(
        context: TouchContext,
        event: MotionEvent,
        xOffset: Float,
        yOffset: Float,
    ) {
        if (event.actionIndex == 0 && event.pointerCount > 1 && !context.isCancelled) {
            context.touchDownEvent(
                (event.getX(1) + xOffset).toInt(),
                (event.getY(1) + yOffset).toInt(),
                event.eventTime,
                false,
            )
        }
    }

    // ACTION_MOVE is special because it always has actionIndex == 0, so the move handlers of all
    // indexes are called here: the historical samples first, oldest first, then the current values.
    private fun moveFingers(event: MotionEvent, xOffset: Float, yOffset: Float) {
        for (i in 0 until event.historySize) {
            for (aTouchContextMap in touchContextMap) {
                val touch = touchContextEntry(aTouchContextMap)
                if (touch.actionIndex < event.pointerCount) {
                    touch.touchMoveEvent(
                        (event.getHistoricalX(touch.actionIndex, i) + xOffset).toInt(),
                        (event.getHistoricalY(touch.actionIndex, i) + yOffset).toInt(),
                        event.getHistoricalEventTime(i),
                    )
                }
            }
        }

        for (aTouchContextMap in touchContextMap) {
            val touch = touchContextEntry(aTouchContextMap)
            if (touch.actionIndex < event.pointerCount) {
                touch.touchMoveEvent(
                    (event.getX(touch.actionIndex) + xOffset).toInt(),
                    (event.getY(touch.actionIndex) + yOffset).toInt(),
                    event.eventTime,
                )
            }
        }
    }

    // The gesture was cancelled or a tap of three fingers ended: every touch ends, no finger is
    // down and no gesture of three fingers is on.
    private fun cancelFingers() {
        threeFingerDownTime = null
        for (aTouchContext in touchContextMap) {
            touchContextEntry(aTouchContext).cancelTouch()
            touchContextEntry(aTouchContext).setPointerCount(0)
        }
    }

    // BOREALIS: the input is let go, or the pad is being configured: no finger keeps anything down
    // on the PC (stream)
    fun releaseFingers() {
        nativeTouch.cancelNativeTouch()
        touchContextMap.forEach { it?.cancelTouch() }
    }

    // BOREALIS: a finger of the touch screen (the other sources of the pointer class are the mouse
    // and its kin). True when the event was consumed.
    fun handleFingerEvent(view: View?, event: MotionEvent): Boolean {
        val controllerMode = controllerMode()
        if (
            controllerMode == VirtualController.ControllerMode.MoveButtons ||
                controllerMode == VirtualController.ControllerMode.ResizeButtons
        ) {
            // Ignore presses when the virtual controller is being configured
            return true
        }

        // BOREALIS: the touch mode of the stream session; Off ignores the touch screen
        val touchMode = TouchContexts.mode(session(), prefConfig)

        // BOREALIS: the Native touch mode sends every finger to the host as a touch event, the
        // third one too, and the code below takes what the host refuses. A tap of three fingers
        // that opens the keyboard is theirs: a finger that went to the host does not reach it
        // (stream)
        return when {
            touchMode == TouchMode.OFF || nativeTouch.hostTookTouch(touchMode, view, event) -> true

            // Special handling for 3 finger gesture
            event.actionMasked == MotionEvent.ACTION_POINTER_DOWN &&
                event.pointerCount == THREE_FINGER_COUNT -> {
                startThreeFingerGesture(event)
                true
            }

            else -> sendToTouchContexts(view, event, touchMode)
        }
    }

    // Sends the finger to the touch contexts, which are fetched now: the attempt to send it to
    // the host can have rebuilt them. False when there is no context for the pointer, or the
    // action is no touch.
    private fun sendToTouchContexts(
        view: View?,
        event: MotionEvent,
        touchMode: TouchMode,
    ): Boolean {
        // If this is the parent view, we'll offset our coordinates to appear as if they
        // are relative to the StreamView like our StreamView touch events are.
        val xOffset: Float
        val yOffset: Float
        if (view != streamView && touchMode != TouchMode.TRACKPAD) {
            xOffset = -streamView.x
            yOffset = -streamView.y
        } else {
            xOffset = 0f
            yOffset = 0f
        }

        val actionIndex = event.actionIndex

        val eventX = (event.getX(actionIndex) + xOffset).toInt()
        val eventY = (event.getY(actionIndex) + yOffset).toInt()

        val context = touchContextMap.getOrNull(actionIndex) ?: return false

        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> fingerDown(context, event, eventX, eventY)

            MotionEvent.ACTION_DOWN -> {
                // A new touch is no part of an earlier gesture of three fingers
                threeFingerDownTime = null
                fingerDown(context, event, eventX, eventY)
            }

            MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP -> {
                if (endsThreeFingerTap(event)) {
                    // This is a 3 finger tap to bring up the keyboard
                    cancelFingers()
                    toggleKeyboard()
                } else {
                    liftFinger(context, event, eventX, eventY)
                    promoteSecondFinger(context, event, xOffset, yOffset)
                }
            }

            MotionEvent.ACTION_MOVE -> moveFingers(event, xOffset, yOffset)

            MotionEvent.ACTION_CANCEL -> cancelFingers()

            else -> return false
        }
        return true
    }

    // The Java dereferenced the entries of the touch context array without a check: an entry that
    // was never filled is a NullPointerException at the call.
    private fun touchContextEntry(entry: TouchContext?): TouchContext {
        return entry ?: throw NullPointerException("The touch contexts have not been built")
    }

    private companion object {
        const val THREE_FINGER_TAP_THRESHOLD = 300
        const val THREE_FINGER_COUNT = 3
    }
}
